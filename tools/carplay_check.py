#!/usr/bin/env python3
"""Check offline whether a unit's libairplay.so fits the CarPlay map's hook.

    python3 tools/carplay_check.py LIBAIRPLAY [REFERENCE_LIBAIRPLAY]

The CarPlay counterpart of find_profile.py. Needs capstone (pip install capstone).
It checks what the hook (thirdparty/mhi2_altscreen_carplay) assumes about the
library, the same things it checks on the unit plus one it relies on without
checking:

  * every symbol it looks up (init_api and the five direct hooks)
  * the first two instruction words of the five functions it patches
    (Setup, Start, TearDown: e92d4ff0 ed2d8b02; PlatformControl: e92d4ff0
    ed2d8b04; Control: e92d4ff0 e1a06002)
  * SetSecurityInfo calls AES_CBCFrame_Init within its first 0x100 bytes: the
    hook recognises the screen stream's key setup by that return address

With a REFERENCE (a car-tested build, e.g. the 703688-byte MU1440 one) it also
lists the AirPlay functions the hook calls or patches whose size differs from
the reference's: a passing build with many changes still needs a car (857735
passes every check above, runs on K3342, and left an A4 K3346's CarPlay black).

FIT: everything checked holds; a trial (CLUSTERMAP_CARPLAY_TRIAL=<size>) on a
car decides. NOT A FIT: a symbol, prologue or the key-setup call differs; the
hook would stand down on the unit (or, for the call, miss the screen stream).
"""
import hashlib, os, struct, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from armre import Elf  # noqa: E402
from capstone import Cs, CS_ARCH_ARM, CS_MODE_ARM  # noqa: E402

LOOKUPS = ["AirPlayCopyServerInfo", "AirPlayReceiverSessionSendCommand", "AES_CBCFrame_Init", "AES_CTR_Init",
           "AES_CTR_Update", "AES_CTR_Final", "AirPlay_DeriveAESKeySHA512ForScreen",
           "AirPlayReceiverSessionSetSecurityInfo", "AirPlayReceiverSessionMakeModeStateFromDictionary",
           "AirPlayReceiverSessionSetNightMode"]
CFLITE = ["CFStringCreateWithCString", "CFStringGetCStringPtr", "CFStringGetCString", "CFGetTypeID",
          "CFStringGetTypeID", "CFDictionaryGetTypeID", "CFArrayGetTypeID", "CFNumberGetTypeID",
          "CFBooleanGetTypeID", "CFDataGetTypeID", "CFGetInt64", "CFBooleanGetValue", "CFDataGetLength",
          "CFDataGetBytePtr", "CFDictionaryGetCount", "CFDictionaryGetKeysAndValues", "CFDictionaryGetValue",
          "CFDictionarySetValue", "CFDictionaryRemoveValue", "CFDictionaryGetInt64", "CFDictionarySetInt64",
          "CFDictionaryCreateMutable", "CFArrayGetCount", "CFArrayGetValueAtIndex", "CFArrayAppendValue",
          "CFArrayCreateMutable", "CFArrayCreateMutableCopy", "CFRetain", "CFRelease",
          "kCFLDictionaryKeyCallBacksCFLTypes", "kCFLDictionaryValueCallBacksCFLTypes",
          "kCFLArrayCallBacksCFLTypes", "kCFLBooleanFalse"]
PATCHED = [("AirPlayReceiverSessionSetup", 0xe92d4ff0, 0xed2d8b02),
           ("AirPlayReceiverSessionStart", 0xe92d4ff0, 0xed2d8b02),
           ("AirPlayReceiverSessionTearDown", 0xe92d4ff0, 0xed2d8b02),
           ("AirPlayReceiverSessionPlatformControl", 0xe92d4ff0, 0xed2d8b04),
           ("AirPlayReceiverSessionControl", 0xe92d4ff0, 0xe1a06002)]


def defined(e):
    """name -> (address, size) for symbols defined in this library."""
    return {n: (v, sz) for n, v, sz, t, sh in e.syms if sh and v}


def imported(e):
    return {n for n, v, sz, t, sh in e.syms if not sh}


def plt_target(e, addr, md):
    """The symbol a PLT stub at addr jumps through, or None."""
    code = e.d[e.off(addr):e.off(addr) + 12] if e.off(addr) is not None else b""
    ins = list(md.disasm(code, addr))
    if len(ins) != 3 or ins[0].mnemonic != "add" or ins[2].mnemonic != "ldr":
        return None
    ip = addr + 8
    for i in ins[:2]:
        ip += i.operands[2].imm if len(i.operands) > 2 else 0
    ip += ins[2].operands[1].mem.disp if len(ins[2].operands) > 1 else 0
    r = e.rel.get(ip)
    return r[2] if r and r[0] == "sym" else None


def calls_in(e, start, length, md, names):
    out = []
    code = e.d[e.off(start):e.off(start) + length]
    for i in md.disasm(code, start):
        if i.mnemonic == "bl" and i.operands:
            t = i.operands[0].imm
            out.append((i.address - start, names.get(t) or plt_target(e, t, md) or hex(t)))
    return out


def check(path, ref=None):
    data = open(path, "rb").read()
    e = Elf(path)
    md = Cs(CS_ARCH_ARM, CS_MODE_ARM)
    md.detail = True
    d = defined(e)
    imp = imported(e)
    by_addr = {v & ~1: n for n, (v, sz) in d.items()}
    fails = []
    print("libairplay.so %d bytes sha256 %s" % (len(data), hashlib.sha256(data).hexdigest()))
    missing = [n for n in LOOKUPS + [p[0] for p in PATCHED] if n not in d]
    cf_missing = [n for n in CFLITE if n not in d and n not in imp]
    print("symbols: %d looked up, missing here: %s; CFLite (here or imported) missing: %s" % (
        len(LOOKUPS) + len(PATCHED) + len(CFLITE), ", ".join(missing) or "none", ", ".join(cf_missing) or "none"))
    fails += ["missing " + n for n in missing + cf_missing]
    for n, w0, w1 in PATCHED:
        if n in d:
            a = d[n][0] & ~1
            got = (e.u32(a), e.u32(a + 4))
            ok = got == (w0, w1)
            print("prologue %-40s %08x %08x %s" % (n, got[0] or 0, got[1] or 0, "ok" if ok else "MISMATCH"))
            if not ok:
                fails.append("prologue " + n)
    if "AirPlayReceiverSessionSetSecurityInfo" in d:
        a = d["AirPlayReceiverSessionSetSecurityInfo"][0] & ~1
        calls = calls_in(e, a, 0x100, md, by_addr)
        hit = [o for o, n in calls if n == "AES_CBCFrame_Init"]
        print("SetSecurityInfo calls in its first 0x100 bytes: %s" % ", ".join("+%#x %s" % c for c in calls))
        if not hit:
            fails.append("SetSecurityInfo does not call AES_CBCFrame_Init within 0x100 bytes")
    if ref:
        r = defined(Elf(ref))
        used = [n for n in d if n.startswith(("AirPlay", "AES_"))]
        changed = sorted(n for n in used if n in r and r[n][1] != d[n][1])
        watched = [n for n in changed if n in LOOKUPS or n in [p[0] for p in PATCHED]]
        print("against %s: %d of %d AirPlay/AES functions differ in size; of the hook's own: %s" % (
            os.path.basename(ref), len(changed), len(used), ", ".join(watched) or "none"))
    print("RESULT: %s" % ("FIT (a car trial decides)" if not fails else "NOT A FIT: " + "; ".join(fails)))
    return 0 if not fails else 1


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    sys.exit(check(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None))
