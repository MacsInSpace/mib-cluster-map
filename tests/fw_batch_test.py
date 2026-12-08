#!/usr/bin/env python3
"""Self-test for tools/fw_batch.py with small fake gal files (no firmware needed).

    python3 -I tests/fw_batch_test.py
"""
import io, os, shutil, struct, subprocess, sys, tempfile, zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOOL = os.path.join(ROOT, "tools", "fw_batch.py")
SYMS = ["_ZN3gal14CGALController10s_instanceE", "_ZTVN3gal14CVideoSinkImplE",
        "_ZTVN3gal25CVideoSinkCallbackHandlerE"]
TEXT = 0x10000                                    # .text address in the fakes
FP = (0x237f70, 0x231e08, 0x231d18)               # fingerprint the fake profile uses
CTOR, WORD = TEXT + 0x10, 0xe92d4ff0


def fake_elf(syms, word=WORD, etype=2):
    """A minimal 32-bit ARM ELF: .text (holding `word` at CTOR), .symtab, .strtab, .shstrtab."""
    text = bytearray(0x40)
    struct.pack_into("<I", text, CTOR - TEXT, word)
    strtab = b"\0" + b"\0".join(n.encode() for n in syms) + b"\0"
    symtab = bytearray(16)
    pos = 1
    for n, v in zip(syms, FP):
        symtab += struct.pack("<IIIBBH", pos, v, 4, 0x11, 0, 1)
        pos += len(n) + 1
    shstr = b"\0.text\0.symtab\0.strtab\0.shstrtab\0"
    body = bytearray(0x34)
    offs = []
    for part in (bytes(text), bytes(symtab), strtab, shstr):
        offs.append(len(body))
        body += part
    shoff = len(body)
    sh = [bytes(40),
          struct.pack("<IIIIIIIIII", 1, 1, 6, TEXT, offs[0], len(text), 0, 0, 4, 0),
          struct.pack("<IIIIIIIIII", 7, 2, 0, 0, offs[1], len(symtab), 3, 1, 4, 16),
          struct.pack("<IIIIIIIIII", 15, 3, 0, 0, offs[2], len(strtab), 0, 0, 1, 0),
          struct.pack("<IIIIIIIIII", 23, 3, 0, 0, offs[3], len(shstr), 0, 0, 1, 0)]
    for h in sh:
        body += h
    hdr = b"\x7fELF\x01\x01\x01" + bytes(9) + struct.pack("<HHIIIIIHHHHHH", etype, 40, 1, TEXT, 0, shoff, 0,
                                                            0x34, 0, 0, 40, len(sh), 4)
    body[:0x34] = hdr
    return bytes(body) + bytes(8192)              # the batch skips files under 4 KiB


def main():
    t = tempfile.mkdtemp()
    fails = []

    def check(cond, what):
        print(("ok   " if cond else "FAIL ") + what)
        if not cond:
            fails.append(what)

    try:
        prof = os.path.join(t, "profiles.conf")
        open(prof, "w").write("profile MHI2_ER_TEST1_P1111 1 %x %x %x %x %x 94 c4 80 84 28 34 58 59\n"
                              "train MHI2_ER_TEST1_P1111 map\n" % (FP + (CTOR, WORD)))
        inp = os.path.join(t, "in")
        for name, data in (("porting_MHI2_ER_TEST1_P1111", fake_elf(SYMS)),          # exact build
                           ("porting_MHI2_JP_TEST2_P2222", fake_elf(SYMS)),          # same build, no line
                           ("porting_MHI2_ER_TEST3_P3333", fake_elf(SYMS, 0xe1a00000)),  # other ctor word
                           ("porting_MHI2_ER_TEST4_P4444", fake_elf(SYMS[:2]))):     # symbol missing
            os.makedirs(os.path.join(inp, name))
            open(os.path.join(inp, name, "gal"), "wb").write(data)
        os.makedirs(os.path.join(inp, "dump"))
        open(os.path.join(inp, "dump", "gal.core"), "wb").write(fake_elf(SYMS, etype=4))   # crash dump
        with zipfile.ZipFile(os.path.join(inp, "pkg.zip"), "w") as z:
            z.writestr("MHI2_US_TEST5_K5555/eso/bin/apps/gal", fake_elf(SYMS))
        with zipfile.ZipFile(os.path.join(inp, "evil.zip"), "w") as z:
            z.writestr("../escaped_gal", fake_elf(SYMS))
        out = os.path.join(t, "out")
        env = dict(os.environ, FW_BATCH_PROFILES=prof)
        r = subprocess.run([sys.executable, "-I", TOOL, out, inp], env=env, capture_output=True, text=True)
        check(r.returncode == 0, "runs (%s)" % r.stderr.strip()[-200:])
        rows = {}
        for line in open(os.path.join(out, "report.tsv")).read().splitlines()[1:]:
            c = line.split("\t")
            for train in c[0].split(","):
                rows[train] = c
        check(rows.get("MHI2_ER_TEST1_P1111", [""] * 7)[4] == "SUPPORTED", "exact build: SUPPORTED")
        r2 = rows.get("MHI2_JP_TEST2_P2222", [""] * 7)
        check(r2[4] == "SUPPORTED" and "MHI2_JP_TEST2_P2222" in r2[6], "same build, other train: SUPPORTED, line missing")
        r3 = rows.get("MHI2_ER_TEST3_P3333", [""] * 7)
        check(r3[4] == "NEW BUILD" and "constructor word differs" in r3[5], "fingerprint only: NEW BUILD")
        check(rows.get("MHI2_ER_TEST4_P4444", [""] * 7)[4] == "NOT A FIT", "symbol missing: NOT A FIT")
        check("MHI2_US_TEST5_K5555" in rows and "pkg.zip!" in rows["MHI2_US_TEST5_K5555"][7],
              "inside a zip, train from its path")
        check(not os.path.exists(os.path.join(t, "escaped_gal")) and "evil.zip" in open(
            os.path.join(out, "report.md")).read(), "zip path escape refused and reported")
        check(not any("gal.core" in c[7] for c in rows.values()), "crash dump ignored")
        check("MHI2_JP_TEST2_P2222" in open(os.path.join(out, "trains_with_gal.txt")).read(), "trains_with_gal.txt")
    finally:
        shutil.rmtree(t)
    print("fw_batch: %d failed" % len(fails))
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
