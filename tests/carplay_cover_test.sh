#!/bin/bash
# carplay/cover/carplay_cover.c against a made-up iPod driver: which cover it
# writes, when it writes none, and that it ends with its owner. Needs cc and
# python3 (to read the PNGs back).
#   bash tests/carplay_cover_test.sh
set -u
cd "$(dirname "$0")/.."
T=$(mktemp -d); PIDS=
trap 'kill $PIDS 2>/dev/null; rm -rf "$T"' EXIT
# Plain squares: red 300x300, blue 300x300 (progressive), green 320x160.
RED=/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT0//wAARCAEsASwDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDBooorzD7kKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooA/9k=
BLUE=/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT0//wgARCAEsASwDASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAX/xAAWAQEBAQAAAAAAAAAAAAAAAAAAAwX/2gAMAwEAAhADEAAAAYo3JAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAf/EABQQAQAAAAAAAAAAAAAAAAAAAKD/2gAIAQEAAQUCNJ//xAAUEQEAAAAAAAAAAAAAAAAAAACA/9oACAEDAQE/ATT/AP/EABQRAQAAAAAAAAAAAAAAAAAAAID/2gAIAQIBAT8BNP8A/8QAFBABAAAAAAAAAAAAAAAAAAAAoP/aAAgBAQAGPwI0n//EABQQAQAAAAAAAAAAAAAAAAAAAKD/2gAIAQEAAT8hNJ//2gAMAwEAAgADAAAAEAwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww//xAAUEQEAAAAAAAAAAAAAAAAAAACA/9oACAEDAQE/EDT/AP/EABQRAQAAAAAAAAAAAAAAAAAAAID/2gAIAQIBAT8QNP8A/8QAFBABAAAAAAAAAAAAAAAAAAAAoP/aAAgBAQABPxA0n//Z
WIDE=/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT0//wAARCACgAUADASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwBKKKK+dPlAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooAKKKKACiiigAooooA//Z
for c in RED BLUE WIDE; do eval "v=\$$c"; printf %s "$v" | python3 -c 'import base64,sys; sys.stdout.buffer.write(base64.b64decode(sys.stdin.read()))' > "$T/$c.jpg"; done

# The driver as the unit's works: one picture, one read position for everyone,
# which starts over when a read reaches the end.
cat > "$T/fake.c" <<'C'
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <stdlib.h>
#include <sys/stat.h>
static int pos; static long long seen;
void *iap2_connect(const char *p, uint32_t f) { (void)p; (void)f; return getenv("FAKE_NO_DRIVER") ? NULL : (void *)&pos; }
int iap2_disconnect(void *h) { (void)h; return 0; }
int iap2_nowplay_getartwork(void *h, void *buf, size_t len)
{
    static unsigned char d[1 << 20]; int n; struct stat st; FILE *f = fopen(getenv("FAKE_ART"), "rb");
    (void)h;
    if (!f) return -1;
    fstat(fileno(f), &st); if ((long long)st.st_ino != seen) { seen = (long long)st.st_ino; pos = 0; }
    n = (int)fread(d, 1, sizeof d, f); fclose(f);
    if (!len || !buf) return n;
    if ((int)len > n - pos) len = (size_t)(n - pos);
    memcpy(buf, d + pos, len); pos += (int)len; if (pos == n) pos = 0;
    return (int)len;
}
C
CC=${CC:-cc}
mkdir "$T/out"
$CC -shared -fPIC -o "$T/fake.so" "$T/fake.c" || exit 1
$CC -g -O1 -Wall -Wextra -fsanitize=address,undefined -fno-sanitize-recover=undefined -std=gnu99 -DTICK_MS=15 \
    "-DCOVER_NOWPLAYING=\"$T/nowplaying\"" "-DCOVER_LIB=\"$T/fake.so\"" "-DCOVER_DIR=\"$T/out\"" \
    "-DCOVER_POINTER=\"$T/pointer\"" "-DCOVER_LOG=\"$T/log\"" \
    carplay/cover/carplay_cover.c -o "$T/cover" -ldl 2> "$T/cc.txt" || { cat "$T/cc.txt"; exit 1; }
grep 'carplay_cover.c.*warning' "$T/cc.txt" && exit 1

FAILED=0
ok() { echo "ok    $1"; }
fail() { echo "FAIL  $1"; FAILED=1; sed 's/^/      /' "$T/log"; }
playing() { printf '[n]@nowplaying\nMediaItemArtist::x\nMediaItemArtworkFileTransferIdentifier::%s\nMediaItemArtworkSize::%s\nMediaItemTitle::MediaItemArtworkSize::9\n' "$1" "$2" > "$T/np.new"; mv "$T/np.new" "$T/nowplaying"; }
art() { cp "$T/$1.jpg" "$T/art.new"; mv "$T/art.new" "$T/art"; }
size() { wc -c < "$T/$1.jpg" | tr -d ' '; }
# what the pointer names: none, or the colours of the PNG's middle and top
shown() {
    python3 - "$T/pointer" <<'P'
import sys, zlib, struct
try: name = open(sys.argv[1]).read().split(' ', 1)[1].strip()
except (OSError, IndexError): print('missing'); sys.exit()
if name == '-': print('none'); sys.exit()
d = open(name, 'rb').read(); assert d[:8] == b'\x89PNG\r\n\x1a\n'
p = 8; z = b''
while p < len(d):
    n, t = struct.unpack('>I4s', d[p:p+8]); body = d[p+8:p+8+n]
    assert struct.unpack('>I', d[p+8+n:p+12+n])[0] == zlib.crc32(t + body)
    if t == b'IHDR': w, h, depth, kind = struct.unpack('>IIBB', body[:10]); assert (w, h, depth, kind) == (256, 256, 8, 2)
    if t == b'IDAT': z += body
    p += 12 + n
raw = zlib.decompress(z); prev = bytearray(768); rows = []
for y in range(256):
    f = raw[y*769]; r = bytearray(raw[y*769+1:(y+1)*769])
    for i in range(768):
        a = r[i-3] if i > 2 else 0; b = prev[i]; c = prev[i-3] if i > 2 else 0
        pa, pb, pc = abs(b-c), abs(a-c), abs(a+b-2*c)
        r[i] = (r[i] + (0, a, b, (a+b)//2, a if pa <= pb and pa <= pc else b if pb <= pc else c)[f]) & 255
    rows.append(r); prev = r
def colour(x, y):
    q = rows[y][x*3:x*3+3]
    return 'black' if max(q) < 30 else ('red', 'green', 'blue')[q.index(max(q))]
print(colour(128, 128) + '/' + colour(128, 10))
P
}
expect() { # text, wanted
    n=0; while [ $n -lt 60 ]; do got=$(shown); [ "$got" = "$2" ] && { ok "$1"; return; }; sleep 0.05; n=$((n + 1)); done
    fail "$1: wanted $2, got $got"
}
start() { sleep 60 & OWNER=$!; FAKE_ART="$T/art" "$T/cover" $OWNER 2> "$T/err" & RUN=$!; PIDS="$PIDS $OWNER $RUN"; }

start
expect "nothing playing: none" none
art RED; playing 129 "$(size RED)"
expect "first cover" red/red
[ "$(wc -c < "$T/pointer" | tr -d ' ')" = 160 ] && ok "pointer line of fixed length" || fail "pointer length"
grep -qE '(^|[^a-z_])rename *\(' <(sed 's|/\*.*||; s|^ \*.*||' carplay/cover/carplay_cover.c) && fail "rename() does not work in the unit's /tmp" || ok "no rename()"
FIRST=$(cat "$T/pointer")
# the number changes while the driver still has the old picture
playing 130 "$(size RED)"; sleep 0.2
[ "$(cat "$T/pointer")" = "$FIRST" ] && ok "same picture is not sent again" || fail "same picture sent again"
art BLUE; playing 130 "$(size BLUE)"
expect "the new picture follows, progressive JPEG" blue/blue
[ "$(echo "$FIRST" | cut -d' ' -f2)" != "$(cut -d' ' -f2 "$T/pointer")" ] && ok "another file name than before" || fail "same file name: the cockpit would not reload it"
art WIDE; playing 131 "$(size WIDE)"
expect "not square: black above" green/black
playing 132 0
expect "a track without a cover" none
art BLUE; playing 133 "$(size BLUE)"
expect "and a cover after it" blue/blue
printf "this is not a picture" > "$T/BAD.jpg"; art BAD; playing 134 "$(size BAD)"; sleep 0.3
[ "$(shown)" != missing ] && kill -0 $RUN 2>/dev/null && ok "not a JPEG: still running" || fail "not a JPEG"
head -c 300 "$T/RED.jpg" > "$T/CUT.jpg"; art CUT; playing 135 "$(size CUT)"; sleep 0.3
kill -0 $RUN 2>/dev/null && ok "cut-off JPEG: still running" || fail "cut-off JPEG"
art RED; playing 136 "$(size RED)"
expect "recovers with the next cover" red/red
kill $OWNER; wait $OWNER 2>/dev/null
n=0; while kill -0 $RUN 2>/dev/null && [ $n -lt 60 ]; do sleep 0.05; n=$((n + 1)); done
kill -0 $RUN 2>/dev/null && fail "still running without its owner" || ok "ends with its owner"
[ "$(shown)" = none ] && [ -z "$(ls "$T/out")" ] && ok "leaves no cover behind" || fail "left something behind"
grep -q 'runtime error\|Sanitizer' "$T/err" && { fail "sanitizer"; cat "$T/err"; } || ok "no memory errors"
grep -q 'x$\|Title' "$T/log" && fail "track text in the log" || ok "no track text in the log"
# no iPod driver at all
rm -f "$T/log"; art RED; playing 1 "$(size RED)"; export FAKE_NO_DRIVER=1; start; unset FAKE_NO_DRIVER
n=0; while ! grep -q 'no picture from the driver' "$T/log" 2>/dev/null && [ $n -lt 60 ]; do sleep 0.05; n=$((n + 1)); done
kill -0 $RUN 2>/dev/null && [ "$(shown)" = none ] && [ $n -lt 60 ] && ok "without the driver: says so, no cover" || fail "without the driver"
[ $FAILED -eq 0 ] && echo CARPLAY_COVER_TEST_OK
exit $FAILED
