#!/usr/bin/env python3
"""Unpack an MHI2 "LZOZ" image (mifs-stage2.img and similar), read only.

    python3 -I tools/lzoz.py IMAGE OUTFILE

Layout, as read from the MHI2 update packages: "LZOZ", the chunk size (u32,
0x200000), then the compressed size of each chunk (u32 each, ending at a 0);
the chunks follow from 0x800, each starting on a 512-byte boundary (0xFF
between), each an independent LZO1Z stream that unpacks to one chunk (the
last may be shorter). The result is a
QNX IFS image (tools/qnx_ifs.py reads its files).

The decoder follows the reference lzo1x_d.ch with its LZO1Z branches (offsets
packed high bits first, M2_MAX_OFFSET 0x700, codes 0x1c-0x1f reuse the last
offset, trailing literals counted from the last byte), in plain Python,
and checks every offset it uses so a damaged stream stops with an error.
"""
import struct, sys

DATA_START = 0x800
ALIGN = 0x200


class LzoError(Exception):
    pass


def lzo1x_decompress(src, max_out, z=False):
    """LZO1X, or with z=True LZO1Z (offsets packed high-first, last offset reused)."""
    dst = bytearray()
    n = len(src)
    ip = 0

    def need(k):
        if ip + k > n:
            raise LzoError("input overrun")

    def back(dist, length):
        start = len(dst) - dist
        if start < 0:
            raise LzoError("lookbehind overrun")
        if dist >= length:
            dst.extend(dst[start:start + length])
        else:
            for k in range(length):
                dst.append(dst[start + k])

    def lit(k):
        nonlocal ip
        need(k)
        dst.extend(src[ip:ip + k])
        ip += k

    state = "loop"
    t = 0
    last = 0
    need(1)
    if src[0] > 17:
        t = src[0] - 17
        ip = 1
        if t < 4:
            lit(t)
            need(1)
            t = src[ip]
            ip += 1
            state = "match"
        else:
            lit(t)
            state = "first_literal_run"
    while True:
        if len(dst) > max_out:
            raise LzoError("output overrun")
        if state == "loop":
            need(1)
            t = src[ip]
            ip += 1
            if t >= 16:
                state = "match"
                continue
            if t == 0:
                need(1)
                while src[ip] == 0:
                    t += 255
                    ip += 1
                    need(1)
                t += 15 + src[ip]
                ip += 1
            lit(t + 3)
            state = "first_literal_run"
            continue
        if state == "first_literal_run":
            need(1)
            t = src[ip]
            ip += 1
            if t >= 16:
                state = "match"
                continue
            need(1)
            if z:
                dist = 1 + 0x0700 + (t << 6) + (src[ip] >> 2)   # LZO1Z: M2_MAX_OFFSET 0x700
                last = dist
            else:
                dist = 1 + 0x0800 + (t >> 2) + (src[ip] << 2)
            ip += 1
            back(dist, 3)
            state = "match_done"
            continue
        if state == "match":
            if t >= 64:
                if z:
                    off = t & 0x1f
                    if off >= 0x1c:
                        if not last:
                            raise LzoError("no last offset")
                        dist = last
                    else:
                        need(1)
                        dist = 1 + (off << 6) + (src[ip] >> 2)
                        ip += 1
                        last = dist
                else:
                    need(1)
                    dist = 1 + ((t >> 2) & 7) + (src[ip] << 3)
                    ip += 1
                back(dist, (t >> 5) - 1 + 2)
            elif t >= 32:
                t &= 31
                if t == 0:
                    need(1)
                    while src[ip] == 0:
                        t += 255
                        ip += 1
                        need(1)
                    t += 31 + src[ip]
                    ip += 1
                need(2)
                if z:
                    dist = 1 + (src[ip] << 6) + (src[ip + 1] >> 2)
                    last = dist
                else:
                    dist = 1 + ((src[ip] | (src[ip + 1] << 8)) >> 2)
                ip += 2
                back(dist, t + 2)
            elif t >= 16:
                dist = (t & 8) << 11
                t &= 7
                if t == 0:
                    need(1)
                    while src[ip] == 0:
                        t += 255
                        ip += 1
                        need(1)
                    t += 7 + src[ip]
                    ip += 1
                need(2)
                if z:
                    dist += (src[ip] << 6) + (src[ip + 1] >> 2)
                else:
                    dist += (src[ip] | (src[ip + 1] << 8)) >> 2
                ip += 2
                if dist == 0:
                    return bytes(dst), ip           # end of stream
                dist += 0x4000
                last = dist
                back(dist, t + 2)
            else:
                need(1)
                if z:
                    dist = 1 + (t << 6) + (src[ip] >> 2)
                    last = dist
                else:
                    dist = 1 + (t >> 2) + (src[ip] << 2)
                ip += 1
                back(dist, 2)
            state = "match_done"
            continue
        if state == "match_done":
            t = src[ip - 1] & 3 if z else src[ip - 2] & 3
            if t == 0:
                state = "loop"
                continue
            lit(t)
            need(1)
            t = src[ip]
            ip += 1
            state = "match"
            continue


def unpack(data):
    if data[:4] != b"LZOZ":
        raise LzoError("not an LZOZ image")
    chunk, = struct.unpack_from("<I", data, 4)
    sizes = []
    o = 8
    while o + 4 <= DATA_START:
        v, = struct.unpack_from("<I", data, o)
        if v == 0:
            break
        sizes.append(v)
        o += 4
    out = bytearray()
    pos = DATA_START
    for i, sz in enumerate(sizes):
        part, used = lzo1x_decompress(data[pos:pos + sz], chunk, z=True)
        if used != sz:
            raise LzoError("chunk %d: stream used %d of %d bytes" % (i, used, sz))
        if len(part) != chunk and i != len(sizes) - 1:
            raise LzoError("chunk %d unpacked to %d bytes" % (i, len(part)))
        out += part
        pos = (pos + sz + ALIGN - 1) // ALIGN * ALIGN     # chunks start on 512-byte boundaries (0xFF between)
    return bytes(out)


def main():
    if len(sys.argv) != 3:
        print(__doc__)
        return 2
    out = unpack(open(sys.argv[1], "rb").read())
    open(sys.argv[2], "wb").write(out)
    print("%s: %d bytes" % (sys.argv[2], len(out)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
