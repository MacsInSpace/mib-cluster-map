#!/usr/bin/env python3
"""Read files out of a QNX6 file-system image (the MHI2 app.img), read only.

    python3 -I tools/qnx6.py IMAGE ls [PATH]          list a directory
    python3 -I tools/qnx6.py IMAGE get PATH OUTFILE   copy one file out
    python3 -I tools/qnx6.py IMAGE find NAME...       paths whose last part is NAME

The format follows the Linux kernel's read-only qnx6 driver (fs/qnx6): a
superblock at 0x2000 after the boot block (or at 0 without one) and a copy
at the end, the newer by serial being the live one; inodes, a long-name file
and file data reached through trees of block pointers (16 at the top,
blocksize/4 per indirect block). Little-endian, as on the unit.
"""
import mmap, struct, sys

MAGIC = 0x68191122
NONE = 0xffffffff


class Qnx6:
    def __init__(self, path):
        self.f = open(path, "rb")
        self.d = mmap.mmap(self.f.fileno(), 0, access=mmap.ACCESS_READ)
        sb = None
        for boot in (0x2000, 0):
            if len(self.d) > boot + 4 and struct.unpack_from("<I", self.d, boot)[0] == MAGIC:
                sb = boot
                break
        if sb is None:
            raise ValueError("not a QNX6 image")
        self.bs = struct.unpack_from("<I", self.d, sb + 48)[0]
        if self.bs not in (512, 1024, 2048, 4096):
            raise ValueError("odd block size %d" % self.bs)
        self.base = sb + 0x1000                      # blocks count from the end of the superblock area
        nblocks = struct.unpack_from("<I", self.d, sb + 60)[0]
        best = sb
        other = self.base + nblocks * self.bs        # the second superblock
        if other + 0x1000 <= len(self.d) and struct.unpack_from("<I", self.d, other)[0] == MAGIC:
            if struct.unpack_from("<Q", self.d, other + 8)[0] > struct.unpack_from("<Q", self.d, sb + 8)[0]:
                best = other
        self.inodes = self.root_node(best + 72)
        self.longfile = self.root_node(best + 232)

    def close(self):
        self.d.close()
        self.f.close()

    def root_node(self, off):
        size, = struct.unpack_from("<Q", self.d, off)
        ptrs = struct.unpack_from("<16I", self.d, off + 8)
        levels = self.d[off + 72]
        return size, ptrs, levels

    def block(self, n):
        o = self.base + n * self.bs
        return self.d[o:o + self.bs]

    def blocks(self, ptrs, levels, count):
        """The first `count` data block numbers of a tree."""
        out = []
        per = self.bs // 4

        def walk(p, level):
            if len(out) >= count:
                return
            if p == NONE:
                return
            if level == 0:
                out.append(p)
                return
            for q in struct.unpack_from("<%dI" % per, self.block(p)):
                if len(out) >= count:
                    return
                walk(q, level - 1)

        for p in ptrs:
            walk(p, levels)
            if len(out) >= count:
                break
        return out

    def data(self, ptrs, levels, size):
        n = (size + self.bs - 1) // self.bs
        bl = self.blocks(ptrs, levels, n)
        if len(bl) < n:
            raise ValueError("short block tree")
        return b"".join(self.block(b) for b in bl)[:size]

    def inode(self, ino):
        size, ptrs, levels = self.inodes
        per_block = self.bs // 128
        idx = ino - 1
        bl = self.blocks(ptrs, levels, idx // per_block + 1)
        raw = self.block(bl[idx // per_block])[(idx % per_block) * 128:(idx % per_block + 1) * 128]
        fsize, = struct.unpack_from("<Q", raw, 0)
        mode, = struct.unpack_from("<H", raw, 32)
        bptrs = struct.unpack_from("<16I", raw, 36)
        return fsize, mode, bptrs, raw[100]

    def longname(self, idx):
        size, ptrs, levels = self.longfile
        bl = self.blocks(ptrs, levels, idx + 1)
        b = self.block(bl[idx])
        n, = struct.unpack_from("<H", b, 0)
        return bytes(b[2:2 + n]).decode("latin-1")

    def listdir(self, ino):
        fsize, mode, ptrs, levels = self.inode(ino)
        raw = self.data(ptrs, levels, fsize)
        out = []
        for i in range(0, len(raw), 32):
            de_ino, de_size = struct.unpack_from("<IB", raw, i)
            if not de_ino:
                continue
            if de_size <= 27:
                name = bytes(raw[i + 5:i + 5 + de_size]).decode("latin-1")
            else:
                name = self.longname(struct.unpack_from("<I", raw, i + 8)[0])
            if name not in (".", ".."):
                out.append((name, de_ino))
        return out

    def lookup(self, path):
        ino = 1
        for part in [p for p in path.split("/") if p]:
            hit = [i for n, i in self.listdir(ino) if n == part]
            if not hit:
                return None
            ino = hit[0]
        return ino

    def read(self, path):
        ino = self.lookup(path)
        if ino is None:
            return None
        fsize, mode, ptrs, levels = self.inode(ino)
        if mode & 0o170000 == 0o120000:              # a link: follow it once, relative to its folder
            target = self.data(ptrs, levels, fsize).decode("latin-1")
            if not target.startswith("/"):
                target = path.rsplit("/", 1)[0] + "/" + target
            return self.read(target) if target != path else None
        if mode & 0o170000 != 0o100000:
            return None
        return self.data(ptrs, levels, fsize)

    def walk(self, ino=1, prefix="", depth=0):
        """(path, inode, mode, size) of everything, depth-first."""
        if depth > 32:
            return
        for name, i in sorted(self.listdir(ino)):
            fsize, mode, _, _ = self.inode(i)
            p = prefix + "/" + name
            yield p, i, mode, fsize
            if mode & 0o170000 == 0o040000:
                yield from self.walk(i, p, depth + 1)


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    fs = Qnx6(sys.argv[1])
    cmd = sys.argv[2]
    if cmd == "ls":
        ino = fs.lookup(sys.argv[3] if len(sys.argv) > 3 else "/")
        for name, i in sorted(fs.listdir(ino)):
            size, mode = fs.inode(i)[:2]
            print("%06o %10d %s" % (mode, size, name))
    elif cmd == "get":
        data = fs.read(sys.argv[3])
        if data is None:
            print("not found or not a file: " + sys.argv[3])
            return 1
        open(sys.argv[4], "wb").write(data)
    elif cmd == "find":
        want = set(sys.argv[3:])
        for p, _i, mode, size in fs.walk():
            if p.rsplit("/", 1)[1] in want:
                print("%06o %10d %s" % (mode, size, p))
    return 0


if __name__ == "__main__":
    sys.exit(main())
