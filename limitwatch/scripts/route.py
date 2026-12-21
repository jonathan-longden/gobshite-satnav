#!/usr/bin/env python3
"""Make a fake drive for the emulator: follow a real limited road from the data pack.
Prints lines "lon lat knots" one per second, about 30 mph."""
import gzip, math, sys, random

def varint(d, p):
    r = s = 0
    while True:
        b = d[p]; p += 1; r |= (b & 0x7F) << s
        if not b & 0x80: return r, p
        s += 7

def zig(d, p):
    v, p = varint(d, p); return (v >> 1) ^ -(v & 1), p

d = gzip.decompress(open(sys.argv[1], "rb").read()); p = 4
n, p = varint(d, p); strs = []
for _ in range(n):
    l, p = varint(d, p); strs.append(d[p:p + l].decode()); p += l
n, p = varint(d, p); roads = []
for _ in range(n):
    wid, p = varint(d, p); lf, lb, fl = d[p], d[p + 1], d[p + 2]; p += 3
    ni, p = varint(d, p); ri, p = varint(d, p); k, p = varint(d, p)
    a = b = 0; pts = []
    for _ in range(k):
        x, p = zig(d, p); y, p = zig(d, p); a += x; b += y; pts.append((a / 1e6, b / 1e6))
    roads.append((lf, fl, strs[ni - 1] if ni else "", strs[ri - 1] if ri else "", pts))

def length(pts):
    return sum(math.hypot((pts[i+1][0]-pts[i][0]) * 111320, (pts[i+1][1]-pts[i][1]) * 111320 * math.cos(math.radians(pts[i][0]))) for i in range(len(pts)-1))

# The longest 30 mph primary road with a name (two-way), so the drive is believable.
cands = [r for r in roads if r[0] == 30 and (r[1] >> 4) in (1, 2, 3) and not (r[1] & 4) and r[2]]
cands.sort(key=lambda r: -length(r[4]))
road = cands[0]
print(f"# {road[3]} {road[2]} {length(road[4]):.0f} m", file=sys.stderr)
speed = 13.4  # m/s
pts = road[4]; out = []
for i in range(len(pts) - 1):
    (la1, lo1), (la2, lo2) = pts[i], pts[i + 1]
    seg = math.hypot((la2-la1) * 111320, (lo2-lo1) * 111320 * math.cos(math.radians(la1)))
    steps = max(1, int(seg / speed))
    for s in range(steps):
        t = s / steps
        out.append((lo1 + (lo2-lo1) * t, la1 + (la2-la1) * t))
for lo, la in out[:90]:
    print(f"{lo:.6f} {la:.6f} {speed * 1.94384:.1f}")
