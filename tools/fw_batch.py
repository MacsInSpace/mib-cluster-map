#!/usr/bin/env python3
"""Sort many firmwares at once: which are already supported, which need a profile.

    python3 -I tools/fw_batch.py OUT_DIR INPUT...

INPUT: any mix of folders and archives (.zip, .tar, .tgz, .tar.gz): unpacked
update packages, porting folders from the green menu, unit dumps. Everything is
read, nothing is run. Firmware files never belong in git: keep OUT_DIR outside.

For every gal found (by name, or any ELF carrying gal's fingerprint symbols,
also inside uncompressed images and .gz files) it reads the three fingerprint
addresses the hook matches on and compares them with config/profiles.conf:

  SUPPORTED   same gal build as a profile: the train works as that profile
              (TESTED as that profile's flag). Only a `train` line is missing.
  NEW BUILD   no profile matches: tools/find_profile.py runs on it (needs
              capstone) and its proposal goes to OUT_DIR/proposals/.
  NOT A FIT   a fingerprint symbol is missing, or gal is not ET_EXEC: the hook
              cannot use this design at all.

Images it cannot read inside (QNX EFS, compressed IFS) are listed under
"needs unpacking" with their type; unpack them with dumpefs/dumpifs and run
again on the output.

OUT_DIR gets report.md (for people), report.tsv (one row per gal found),
trains_with_gal.txt (for research/firmwares/wanted.py) and proposals/.
The train name comes from the path (porting_MHI2_..., MHI2_..._P1234) or a
metainfo2.txt above the file; otherwise it is UNKNOWN.
"""
import gzip, hashlib, io, mmap, os, re, shutil, struct, subprocess, sys, tarfile, tempfile, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
FIND_PROFILE = os.path.join(HERE, "find_profile.py")
PROFILES = os.environ.get("FW_BATCH_PROFILES") or os.path.join(REPO, "config", "profiles.conf")  # tests override
FINGERPRINT = (b"_ZN3gal14CGALController10s_instanceE",
               b"_ZTVN3gal14CVideoSinkImplE",
               b"_ZTVN3gal25CVideoSinkCallbackHandlerE")
RECEIVER_SONAME = b"libautoreceiver"
TRAIN = re.compile(r"MHI2Q?_[A-Z]{2}_[A-Za-z0-9]+_[PKSR][0-9]{4}(?:_[0-9])?")
P4521_RECEIVER_SHA1 = "0e89c2f43a"        # first hex digits, enough to name it in the report
MAX_ARCHIVE = 8 << 30                      # refuse archives that unpack bigger than this
ELF = b"\x7fELF\x01\x01\x01"               # 32-bit little-endian ELF, as on the unit


# ---- ELF, read only what is needed (no capstone) ----

def elf_info(d, base=0):
    """(etype, size, {fingerprint symbol: value}, soname_has_receiver, word(va)) for the ELF at d[base:]."""
    try:
        if d[base:base + 7] != ELF:
            return None
        etype, = struct.unpack_from("<H", d, base + 0x10)
        shoff, = struct.unpack_from("<I", d, base + 0x20)
        es, n, shstrndx = struct.unpack_from("<HHH", d, base + 0x2e)
        if es != 40 or not 0 < n < 200:
            return None
        size = shoff + n * es
        if base + size > len(d):
            return None
        secs = [struct.unpack_from("<IIIIIIIIII", d, base + shoff + i * es) for i in range(n)]
        for s in secs:
            if s[1] != 8 and s[4] + s[5] > size:
                size = max(size, s[4] + s[5])
        if base + size > len(d):
            return None
        found = {}
        for s in secs:
            if s[1] not in (2, 11) or s[6] >= n:       # SYMTAB, DYNSYM
                continue
            st = secs[s[6]]
            for i in range(s[5] // 16):
                nm, v, _sz, _info, _o, shndx = struct.unpack_from("<IIIBBH", d, base + s[4] + i * 16)
                a = base + st[4] + nm
                e = d.find(b"\0", a, a + 256)
                name = bytes(d[a:e])
                if name in FINGERPRINT and shndx and v:
                    found[name] = v
        recv = False
        for s in secs:
            if s[1] == 6:                              # DYNAMIC: look for DT_SONAME
                strtab = secs[s[6]] if s[6] < n else None
                for i in range(s[5] // 8):
                    tag, val = struct.unpack_from("<II", d, base + s[4] + i * 8)
                    if tag == 14 and strtab:
                        a = base + strtab[4] + val
                        recv = d[a:a + 15] == RECEIVER_SONAME
        def word(va):
            for sec in secs:
                if sec[3] and sec[1] != 8 and sec[3] <= va < sec[3] + sec[5] and va + 4 <= sec[3] + sec[5]:
                    return struct.unpack_from("<I", d, base + sec[4] + va - sec[3])[0]
            return None
        return etype, size, found, recv, word
    except (struct.error, IndexError, ValueError):
        return None


def sha(b):
    return hashlib.sha256(b).hexdigest()


# ---- the inputs ----

def train_of(path, roots):
    m = TRAIN.findall(path)
    if m:
        return m[-1].upper().rstrip("_")
    d = os.path.dirname(path)
    while d and any(d.startswith(r) for r in roots):
        meta = os.path.join(d, "metainfo2.txt")
        if os.path.isfile(meta):
            m = TRAIN.findall(open(meta, "r", errors="replace").read())
            if m:
                return m[0].upper()
        if d == os.path.dirname(d):
            break
        d = os.path.dirname(d)
    return "UNKNOWN"


def safe_extract(archive, dest):
    """Unpack without leaving dest (no absolute paths, no .., no links), with a size cap."""
    total = 0
    if zipfile.is_zipfile(archive):
        with zipfile.ZipFile(archive) as z:
            for i in z.infolist():
                total += i.file_size
                target = os.path.realpath(os.path.join(dest, i.filename))
                if total > MAX_ARCHIVE or not target.startswith(os.path.realpath(dest) + os.sep):
                    raise ValueError("unsafe or too large: " + i.filename)
                if i.is_dir():
                    continue
                os.makedirs(os.path.dirname(target), exist_ok=True)
                with z.open(i) as src, open(target, "wb") as out:
                    shutil.copyfileobj(src, out)
        return
    with tarfile.open(archive) as t:
        for m in t.getmembers():
            total += m.size
            target = os.path.realpath(os.path.join(dest, m.name))
            if total > MAX_ARCHIVE or not target.startswith(os.path.realpath(dest) + os.sep):
                raise ValueError("unsafe or too large: " + m.name)
            if not m.isfile():
                continue
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with t.extractfile(m) as src, open(target, "wb") as out:
                shutil.copyfileobj(src, out)


def image_kind(head):
    if b"QSSL_F3S" in head:
        return "QNX EFS (flash) image"
    if b"imagefs" in head:
        return "QNX IFS image"
    return None


class Scan:
    def __init__(self, work):
        self.work = work
        self.gals = []          # (train, path_label, bytes)
        self.receivers = {}     # directory -> bytes
        self.unpack = []        # (path, kind)
        self.errors = []
        self.archives = {}      # temporary folder -> archive it came from

    def show(self, label):
        for dest, archive in self.archives.items():
            if label.startswith(dest + os.sep):
                return self.show(archive) + "!" + label[len(dest) + 1:]
        return label

    def blob(self, label, d, train, folder):
        if d[:4] == b"\x7fELF":
            info = elf_info(d)
            if info and info[0] != 4:                  # ET_CORE: a crash dump, not firmware
                self.elf(label, d, info, train, folder)
            return
        if d[:2] == b"\x1f\x8b":
            try:
                self.blob(label + " (gunzip)", gzip.decompress(bytes(d)), train, folder)
            except (OSError, EOFError) as e:
                self.errors.append((label, "gzip: %s" % e))
            return
        kind = image_kind(bytes(d[:4096]))
        hits = 0
        if len(d) > 1 << 20:                      # carve ELFs out of images and other big blobs
            pos = d.find(ELF)
            while pos >= 0:
                info = elf_info(d, pos)
                if info and (len(info[2]) or info[3]):
                    hits += 1
                    self.elf("%s @%#x" % (label, pos), d[pos:pos + info[1]], info, train, folder)
                pos = d.find(ELF, pos + 1)
        if kind and not hits:
            self.unpack.append((label, kind))

    def elf(self, label, d, info, train, folder):
        etype, size, found, recv, _word = info
        if recv:
            self.receivers.setdefault(folder, bytes(d[:size]))
        elif found or os.path.basename(label.split(" ")[0]) == "gal":
            data = bytes(d[:size])                     # a copy: the file's mapping closes after the scan
            self.gals.append((train, label, data, elf_info(data)))

    def path(self, p, roots):
        if os.path.isdir(p):
            for dp, dn, fn in os.walk(p):
                dn.sort()
                for f in sorted(fn):
                    self.file(os.path.join(dp, f), roots)
        else:
            self.file(p, roots)

    def file(self, p, roots):
        try:
            if os.path.islink(p) or os.path.getsize(p) < 4096:
                return
            low = p.lower()
            if low.endswith((".zip", ".tar", ".tgz", ".tar.gz")):
                dest = tempfile.mkdtemp(dir=self.work)
                self.archives[dest] = p
                safe_extract(p, dest)
                self.path(dest, roots + [dest])
                return
            with open(p, "rb") as f:
                d = mmap.mmap(f.fileno(), 0, access=mmap.ACCESS_READ)
                try:
                    self.blob(p, d, train_of(p, roots), os.path.dirname(p))
                finally:
                    d.close()
        except (OSError, ValueError, tarfile.TarError, zipfile.BadZipFile) as e:
            self.errors.append((p, str(e).splitlines()[0] if str(e) else type(e).__name__))


# ---- profiles and the report ----

def profiles():
    out = []
    for line in open(PROFILES):
        p = line.split()
        if len(p) > 5 and p[0] == "profile":
            out.append((p[1], p[2], tuple(int(x, 16) for x in p[3:6]), int(p[6], 16), int(p[7], 16)))
    return out


def trains_listed():
    s = set()
    for line in open(PROFILES):
        p = line.split()
        if len(p) > 1 and p[0] in ("train", "profile"):
            s.add(re.sub(r"_\d$", "", p[1].upper()))
    return s


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    out, inputs = sys.argv[1], sys.argv[2:]
    os.makedirs(os.path.join(out, "proposals"), exist_ok=True)
    work = tempfile.mkdtemp(prefix="fw_batch_")
    try:
        scan = Scan(work)
        roots = [os.path.realpath(i) for i in inputs]
        for i in inputs:
            scan.path(os.path.realpath(i), roots)
        return report(scan, out, work)
    finally:
        shutil.rmtree(work, ignore_errors=True)


def report(scan, out, work):
    profs = profiles()
    listed = trains_listed()
    try:
        import capstone  # noqa: F401
        have_capstone = True
    except ImportError:
        have_capstone = False
    builds = {}             # gal sha -> dict
    for train, label, d, info in scan.gals:
        h = sha(d)
        b = builds.setdefault(h, {"trains": set(), "labels": [], "data": d, "info": info})
        b["trains"].add(train)
        b["labels"].append(label)
    rows = []
    for h, b in sorted(builds.items(), key=lambda kv: sorted(kv[1]["trains"])):
        etype, size, found, _, word = b["info"]
        fp = tuple(found.get(s) for s in FINGERPRINT)
        if etype != 2 or None in fp:
            status, detail = "NOT A FIT", "not ET_EXEC" if etype != 2 else "fingerprint symbol missing"
        else:
            match = [p for p in profs if p[2] == fp]
            full = [p for p in match if word(p[3]) == p[4]]
            if full:
                status = "SUPPORTED"
                detail = "as profile %s (%s)" % (full[0][0], "car-tested" if full[0][1] == "1" else "not run yet")
            elif match:
                status = "NEW BUILD"
                detail = "fingerprint of %s but its constructor word differs; %s" % (
                    match[0][0], propose(b, h, out, work, scan, have_capstone))
            else:
                status = "NEW BUILD"
                detail = propose(b, h, out, work, scan, have_capstone)
        missing = sorted(t for t in b["trains"] if re.sub(r"_\d$", "", t) not in listed)
        rows.append((sorted(b["trains"]), h[:12], size, ":".join("%x" % (x or 0) for x in fp), status, detail,
                     missing, b["labels"]))
    write(out, rows, scan)
    print(open(os.path.join(out, "report.md")).read())
    return 0


def propose(b, h, out, work, scan, have_capstone):
    if not have_capstone:
        return "proposal needs capstone (pip install capstone), then run again"
    gal = os.path.join(work, "gal_" + h[:12])
    open(gal, "wb").write(b["data"])
    recv_bytes = None
    for label in b["labels"]:
        recv_bytes = scan.receivers.get(os.path.dirname(label.split(" ")[0]))
        if recv_bytes:
            break
    if recv_bytes is None and scan.receivers:
        recv_bytes = next(iter(scan.receivers.values()))
    if recv_bytes is None:
        return "no libautoreceiver.so in the inputs: add one and run again"
    recv = os.path.join(work, "recv_" + h[:12])
    open(recv, "wb").write(recv_bytes)
    name = sorted(b["trains"])[0]
    r = subprocess.run([sys.executable, "-I", FIND_PROFILE, gal, recv, name], capture_output=True, text=True,
                       timeout=600)
    path = os.path.join(out, "proposals", "%s_%s.txt" % (name, h[:12]))
    open(path, "w").write(r.stdout + r.stderr)
    verdict = "proposal written" if r.returncode == 0 else "find_profile stopped (see file)"
    return "%s: proposals/%s" % (verdict, os.path.basename(path))


def write(out, rows, scan):
    with open(os.path.join(out, "report.tsv"), "w") as f:
        f.write("trains\tgal_sha256\tsize\tfingerprint\tstatus\tdetail\ttrains_without_line\tfound_in\n")
        for t, h, size, fp, st, det, miss, where in rows:
            f.write("\t".join([",".join(t), h, str(size), fp, st, det, ",".join(miss),
                               " | ".join(scan.show(w) for w in where)]) + "\n")
    with open(os.path.join(out, "trains_with_gal.txt"), "w") as f:
        for t in sorted({x for r in rows for x in r[0] if x != "UNKNOWN"}):
            f.write(t + "\n")
    with open(os.path.join(out, "report.md"), "w") as f:
        count = {}
        for r in rows:
            count[r[4]] = count.get(r[4], 0) + 1
        f.write("# Firmware batch: %d gal builds (%s)\n\n" % (len(rows), ", ".join(
            "%d %s" % (v, k) for k, v in sorted(count.items()))))
        f.write("| Trains | gal sha256 | Size | Status | Detail | No train line yet |\n|---|---|---|---|---|---|\n")
        for t, h, size, fp, st, det, miss, _ in rows:
            f.write("| %s | %s | %d | %s | %s | %s |\n" % (", ".join(t), h, size, st, det, ", ".join(miss)))
        recv = sorted({sha(d)[:12] for d in scan.receivers.values()})
        f.write("\nlibautoreceiver.so builds seen: %s\n" % (", ".join(recv) or "none"))
        if scan.unpack:
            f.write("\n## Needs unpacking (run again on the unpacked files)\n\n")
            for p, k in scan.unpack:
                f.write("- %s: %s\n" % (scan.show(p), k))
        if scan.errors:
            f.write("\n## Could not read\n\n")
            for p, e in scan.errors:
                f.write("- %s: %s\n" % (scan.show(p), e))
        f.write("\nSUPPORTED rows need only a `train` line (copy the words from a train on the same "
                "profile, then a car run confirms). NEW BUILD rows go through docs/Development.md, "
                "'Adding a firmware'.\n")


if __name__ == "__main__":
    sys.exit(main())
