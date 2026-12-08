#!/usr/bin/env python3
"""List and copy files out of a QNX IFS image ("imagefs"), read only.

    python3 -I tools/qnx_ifs.py IMAGE ls               every entry: mode, size, path
    python3 -I tools/qnx_ifs.py IMAGE get PATH OUTFILE

IMAGE may also be an LZOZ-packed image (mifs-stage2.img): it is unpacked in
memory first (tools/lzoz.py). Layout per QNX's <sys/image.h>: an image_header
("imagefs", flags, image_size, hdr_dir_size, dir_offset, ...) and, from
dir_offset, image_dirent records: a 24-byte attr (size, extattr_offset, ino,
mode, gid, uid, mtime) then, for files, offset and size (from the header) and
the path. A record of size 0 ends the list. Little-endian unless flag 1.
"""
import os, struct, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lzoz  # noqa: E402


class Ifs:
    def __init__(self, data):
        if data[:4] == b"LZOZ":
            data = lzoz.unpack(data)
        h = data.find(b"imagefs")
        if h < 0 or h > 0x10000:
            raise ValueError("no imagefs header")
        self.d = data
        self.h = h
        flags = data[h + 7]
        self.e = ">" if flags & 1 else "<"
        self.image_size, self.dir_size, self.dir_off = struct.unpack_from(self.e + "III", data, h + 8)
        self.entries = list(self._dirents())

    def _dirents(self):
        o = self.h + self.dir_off
        end = self.h + self.dir_size if self.dir_size else len(self.d)
        while o + 24 <= len(self.d) and o < end + 4:
            size, _ext, ino, mode = struct.unpack_from(self.e + "HHII", self.d, o)
            if size == 0:
                return
            kind = mode & 0o170000
            body = o + 24
            if kind == 0o100000:
                foff, fsize = struct.unpack_from(self.e + "II", self.d, body)
                name = self.d[body + 8:o + size].split(b"\0", 1)[0]
                yield name.decode("latin-1"), mode, fsize, self.h + foff
            elif kind == 0o120000:
                soff, ssize = struct.unpack_from(self.e + "HH", self.d, body)
                name = self.d[body + 4:o + size].split(b"\0", 1)[0]
                target = self.d[body + soff:body + soff + ssize].decode("latin-1")
                yield name.decode("latin-1"), mode, ssize, "->" + target
            else:
                skip = 8 if kind in (0o020000, 0o060000) else 0
                name = self.d[body + skip:o + size].split(b"\0", 1)[0]
                yield name.decode("latin-1"), mode, 0, None
            o += size

    def read(self, path):
        path = path.lstrip("/")
        for name, mode, size, where in self.entries:
            if name == path and isinstance(where, int):
                return self.d[where:where + size]
        return None


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    fs = Ifs(open(sys.argv[1], "rb").read())
    if sys.argv[2] == "ls":
        for name, mode, size, where in fs.entries:
            extra = " " + where if isinstance(where, str) else ""
            print("%06o %10d /%s%s" % (mode, size, name, extra))
    elif sys.argv[2] == "get":
        data = fs.read(sys.argv[3])
        if data is None:
            print("not found: " + sys.argv[3])
            return 1
        open(sys.argv[4], "wb").write(data)
    return 0


if __name__ == "__main__":
    sys.exit(main())
