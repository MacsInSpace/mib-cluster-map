#!/usr/bin/env python3
"""Check a release zip the way the head unit will, before and after upload.

    python3 -I tools/verify_release.py dist/mib-cluster-map_vX.Y.Z.zip
    python3 -I tools/verify_release.py --github vX.Y.Z [dist/mib-cluster-map_vX.Y.Z.zip]

--github downloads the published asset again (gh release download) and checks
that GitHub's own sha256 digest, the downloaded bytes and the local build are
the same file, then checks that file's contents. A mismatch means the upload
is not what was built and tested: delete the asset and upload again.

Contents checked against metainfo2.txt (written by tools/make_metainfo.py):
  * the signed header is byte-identical to thirdparty/mib2-toolbox's
  * FinalScriptChecksum = SHA-1 of ClusterMap/final/finalScript.sh
  * [ClusterMap\\final\\Dir]: CheckSum = SHA-1 of hashes.txt, FileSize = the
    .sh files plus hashes.txt; every hashes.txt entry matches its file and
    every .sh in final/ is listed
  * [ClusterMap\\GEM\\0\\default\\File]: CheckSum (first CheckSumSize bytes) and
    FileSize of the green-menu screen; Version is the release's digits
  * CRLF lines and ASCII after the header; final script and screen are LF/ASCII
  * every line of ClusterMap/SHA256SUMS.txt (hook, player, jars) matches
With a local zip, its dist/<zip>.sha256 (if present) must match too.
Exit 0 only when every check passes.
"""
import hashlib, json, os, re, subprocess, sys, tempfile, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
HEADER = os.path.join(HERE, "..", "thirdparty", "mib2-toolbox", "metainfo2_signed_header.bin")
REPO = "MacsInSpace/mib2h-cluster-map"
fails = []


def check(ok, what):
    print(("ok   " if ok else "FAIL ") + what)
    if not ok:
        fails.append(what)


def sha1(b):
    return hashlib.sha1(b).hexdigest()


def sections(text):
    out, name = {}, None
    for line in text.split("\r\n"):
        m = re.match(r"^\[(.*)\]$", line)
        if m:
            name = m.group(1)
            out.setdefault(name, []).append({})
            continue
        m = re.match(r'^(\w+) = "(.*)"$', line)
        if m and name:
            out[name][-1][m.group(1)] = m.group(2)
    return out


def contents(zpath):
    z = zipfile.ZipFile(zpath)
    names = set(z.namelist())
    read = lambda n: z.read(n) if n in names else None
    meta = read("metainfo2.txt")
    check(meta is not None, "metainfo2.txt present")
    if meta is None:
        return
    header = open(HEADER, "rb").read()
    check(meta.startswith(header), "signed header unchanged (%d bytes)" % len(header))
    body = meta[len(header):]
    check(all(c < 128 for c in body) and b"\n" not in body.replace(b"\r\n", b""), "body ASCII with CRLF lines")
    s = sections(body.decode("ascii", "replace"))
    common = s.get("common", [{}])[-1]
    version = re.sub(r"^MIB Cluster Map ", "", common.get("release", ""))
    print("     release %r" % common.get("release"))

    # The licensed third-party jars every release ships (thirdparty/ in the
    # repository). PR #253 once removed them from git and the build went on
    # without them; a package without them has no Android Auto interface.
    for jar in ("VCAndroidAuto.jar", "VCAndroidAutoMusic.jar", "VCAndroidAutoMusic_K3342.jar",
                "VCAndroidAutoTurns.jar", "VCAndroidAutoTurns_K3342.jar",
                "NavActiveIgnore.jar", "NavActiveIgnore_Audi.jar"):
        check("ClusterMap/thirdparty/" + jar in names, "third-party %s present" % jar)

    script = read("ClusterMap/final/finalScript.sh")
    check(script is not None and common.get("FinalScript") == "./ClusterMap/final/finalScript.sh",
          "final script present and named")
    if script is not None:
        check(common.get("FinalScriptChecksum") == sha1(script), "FinalScriptChecksum = sha1(finalScript.sh)")
        check(b"\r" not in script and all(c < 128 for c in script), "final script LF/ASCII")

    hashes = read("ClusterMap/final/hashes.txt")
    d = s.get("ClusterMap\\final\\Dir", [{}])[-1]
    check(hashes is not None, "final/hashes.txt present")
    if hashes is not None:
        check(d.get("CheckSum") == sha1(hashes).upper(), "final Dir CheckSum = SHA1(hashes.txt)")
        shs = sorted(n for n in names if n.startswith("ClusterMap/final/") and n.endswith(".sh")
                     and n.count("/") == 2)
        size = sum(len(z.read(n)) for n in shs) + len(hashes)
        check(d.get("FileSize") == str(size), "final Dir FileSize = %d" % size)
        listed = re.findall(r'FileName = "(.*)"\nFileSize = "(\d+)"\nCheckSum = "([0-9a-f]+)"', hashes.decode())
        check(sorted("ClusterMap/final/" + n for n, _, _ in listed) == shs, "hashes.txt lists exactly final/*.sh")
        for n, sz, cs in listed:
            data = read("ClusterMap/final/" + n)
            check(data is not None and len(data) == int(sz) and sha1(data) == cs, "hashes.txt entry %s" % n)

    g = s.get("ClusterMap\\GEM\\0\\default\\File", [{}])[-1]
    esd = read("ClusterMap/GEM/cluster-map.esd")
    check(esd is not None, "green-menu screen present")
    if esd is not None:
        n = int(g.get("CheckSumSize", "0") or 0) or len(esd)
        check(g.get("CheckSum") == sha1(esd[:n]), "screen CheckSum = sha1(first %d bytes)" % n)
        check(g.get("FileSize") == str(len(esd)), "screen FileSize = %d" % len(esd))
        check(b"\r" not in esd and all(c < 128 for c in esd), "screen LF/ASCII")
    digits = "".join(c for c in version if c.isdigit()) or "1"
    check(g.get("Version") == digits, "screen Version = %s" % digits)

    sums = read("ClusterMap/SHA256SUMS.txt")
    check(sums is not None, "ClusterMap/SHA256SUMS.txt present")
    if sums is not None:
        lines = [l.split(None, 1) for l in sums.decode("ascii", "replace").splitlines() if l.strip()]
        bad = [n for h, n in lines if hashlib.sha256(read("ClusterMap/" + n.strip()) or b"").hexdigest() != h]
        check(lines and not bad, "SHA256SUMS.txt: %d files match%s" % (len(lines), (", wrong: " + ", ".join(bad)) if bad else ""))


def github(tag, local):
    out = tempfile.mkdtemp(prefix="verify_release_")
    info = json.loads(subprocess.run(["gh", "release", "view", tag, "-R", REPO, "--json", "assets"],
                                     capture_output=True, text=True, check=True).stdout)
    zips = [a for a in info["assets"] if a["name"].endswith(".zip")]
    check(len(zips) == 1, "one zip asset on %s" % tag)
    if not zips:
        return None
    a = zips[0]
    subprocess.run(["gh", "release", "download", tag, "-R", REPO, "-p", a["name"], "-D", out, "--clobber"],
                   check=True)
    path = os.path.join(out, a["name"])
    got = hashlib.sha256(open(path, "rb").read()).hexdigest()
    print("     %s %d bytes sha256 %s" % (a["name"], os.path.getsize(path), got))
    digest = (a.get("digest") or "").replace("sha256:", "")
    check(digest == got, "GitHub digest = downloaded bytes" if digest else "GitHub digest present")
    check(a.get("size") == os.path.getsize(path), "GitHub size = downloaded size")
    if local:
        mine = hashlib.sha256(open(local, "rb").read()).hexdigest()
        check(mine == got, "downloaded = local build %s" % os.path.basename(local))
        sidecar(local)
    return path


def sidecar(local):
    side = local + ".sha256"
    if os.path.exists(side):
        want = open(side).read().split()[0]
        check(want == hashlib.sha256(open(local, "rb").read()).hexdigest(), "%s matches" % os.path.basename(side))


def main():
    args = sys.argv[1:]
    if not args:
        print(__doc__)
        return 2
    if args[0] == "--github":
        path = github(args[1], args[2] if len(args) > 2 else None)
    else:
        path = args[0]
        sidecar(path)
    if path:
        contents(path)
    print("verify_release: %s" % ("PASS" if not fails else "%d FAILED" % len(fails)))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
