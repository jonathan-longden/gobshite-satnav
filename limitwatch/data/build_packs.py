#!/usr/bin/env python3
"""Build Limit Watch speed-limit packs from an OpenStreetMap extract.

Input:  a .osm.pbf (or .osm) file already filtered to roads and speed cameras.
Output: one gzipped binary file per grid cell, plus index.json.

The grid is fixed so the app can work out which file it needs from its position:
    row = floor((lat - LAT0) / DLAT), col = floor((lon - LON0) / DLON)

A road gets a firm number only when OpenStreetMap states it (e.g. "30 mph") or
names a UK national limit ("GB:nsl_single" etc.), or it is a motorway (70).

Version 2 packs (g_*.bin, index2.json) also carry *likely* limits for roads with
nothing recorded, marked as guesses so the app shows them greyed and never warns
on them. In order of trust:
  1. Gap fill: a stretch of the same named/numbered road between pieces that
     have a limit (OSM often splits a road and only tags some pieces).
  2. Street lights: lit=yes on a minor road means a "restricted road" = 30 mph.
  3. Unlit (lit=no) country lanes: national limit, 60 mph.
  4. Residential streets 30, living streets 20.
Version 1 packs (c_*.bin, index.json) are still written for older app versions,
with no guesses.

File format (little endian, "varint" = unsigned LEB128, "zig" = zigzag varint):
    b"LW1" u8 version
    varint string_count, then each string: varint byte_len + utf8 bytes
    varint way_count, then each way:
        varint osm_id
        u8 limit_forward_mph   (0 = unknown)
        u8 limit_backward_mph  (0 = unknown)
        u8 flags   bit0 forward implied, bit1 backward implied,
                   bit2 oneway, bit3 oneway reversed,
                   bits4-7 road class (see CLASSES)
        [v2 only] u8 guess  bit0 forward limit is a guess, bit1 backward is a guess
        varint name_index (0 = none, else index+1 into strings)
        varint ref_index  (same)
        varint point_count, then points as zig deltas of (lat*1e6, lon*1e6)
    varint camera_count, then each camera:
        zig lat*1e6, zig lon*1e6, u8 limit_mph (0 unknown), i16 direction (-1 none)
"""
import gzip, json, math, os, re, struct, sys, time
from collections import defaultdict

import osmium
from array import array

LAT0, LON0, DLAT, DLON = 49.8, -8.8, 0.5, 0.75
VERSION = 2

CLASSES = ["motorway", "trunk", "primary", "secondary", "tertiary", "unclassified",
           "residential", "living_street", "service", "motorway_link", "trunk_link",
           "primary_link", "secondary_link", "tertiary_link", "road", "other"]
DRIVABLE = set(CLASSES) - {"other"}

MPH = re.compile(r"^\s*(\d{1,3})\s*mph\s*$", re.I)
NATIONAL = {
    "gb:nsl_single": 60, "uk:nsl_single": 60,
    "gb:nsl_dual": 70, "uk:nsl_dual": 70,
    "gb:motorway": 70, "uk:motorway": 70,
    "gb:nsl_restricted": 30, "uk:nsl_restricted": 30,
}


def parse_limit(value, kind=None):
    """Return (mph, implied) or (0, False) when unknown."""
    if value:
        m = MPH.match(value)
        if m:
            v = int(m.group(1))
            if 5 <= v <= 90:
                return v, False
        nat = NATIONAL.get(value.strip().lower())
        if nat:
            return nat, True
        return 0, False  # bare numbers are km/h tagging mistakes in the UK: refuse to guess
    if kind:
        nat = NATIONAL.get(kind.strip().lower())
        if nat:
            return nat, True
    return 0, False


def way_limits(tags):
    hw = tags.get("highway", "")
    kind = tags.get("maxspeed:type") or tags.get("source:maxspeed")
    both = tags.get("maxspeed")
    fwd = tags.get("maxspeed:forward") or both
    bwd = tags.get("maxspeed:backward") or both
    f = parse_limit(fwd, kind)
    b = parse_limit(bwd, kind)
    if hw == "motorway":
        if f[0] == 0:
            f = (70, True)
        if b[0] == 0:
            b = (70, True)
    return f, b


def cell_of(lat, lon):
    return int(math.floor((lat - LAT0) / DLAT)), int(math.floor((lon - LON0) / DLON))


class Handler(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.ways = []      # [id, lf, lb, flags, name, ref, pts, guess, lit, n0, n1]
        self.cells_w = defaultdict(list)  # cell -> [index into ways]
        self.cameras = []   # (lat, lon, limit, direction)
        self.count = 0
        self.known = 0

    def node(self, n):
        if n.tags.get("highway") != "speed_camera":
            return
        lim, _ = parse_limit(n.tags.get("maxspeed"))
        d = n.tags.get("direction", "")
        try:
            direction = int(float(d)) % 360
        except ValueError:
            direction = -1
        self.cameras.append((n.location.lat, n.location.lon, lim, direction))

    def way(self, w):
        hw = w.tags.get("highway")
        if hw not in DRIVABLE:
            return
        if w.tags.get("area") == "yes" or w.tags.get("access") in ("no", "private"):
            return
        (lf, imf), (lb, imb) = way_limits(w.tags)
        if hw == "service" and lf == 0 and lb == 0:
            return  # car parks and driveways add noise and no limits
        pts = array("i")
        cells = set()
        try:
            for nd in w.nodes:
                lat, lon = nd.location.lat, nd.location.lon
                pts.append(round(lat * 1e6)); pts.append(round(lon * 1e6))
                cells.add(cell_of(lat, lon))
        except osmium.InvalidLocationError:
            return
        if len(pts) < 4:
            return
        ow = w.tags.get("oneway", "")
        oneway = ow in ("yes", "true", "1", "-1") or hw in ("motorway", "motorway_link") \
            or w.tags.get("junction") == "roundabout"
        rev = ow == "-1"
        flags = (1 if imf else 0) | (2 if imb else 0) | (4 if oneway else 0) | (8 if rev else 0)
        flags |= CLASSES.index(hw) << 4
        lit = w.tags.get("lit", "")
        rec = [w.id, lf, lb, flags, w.tags.get("name", ""), w.tags.get("ref", ""), pts, 0,
               1 if lit in ("yes", "24/7", "automatic") else (-1 if lit == "no" else 0),
               w.nodes[0].ref, w.nodes[len(w.nodes) - 1].ref]
        k = len(self.ways)
        self.ways.append(rec)
        for c in cells:
            self.cells_w[c].append(k)
        self.count += 1
        self.known += 1 if (lf or lb) else 0
        if self.count % 500000 == 0:
            print(f"  {self.count} roads", flush=True)


LIT_30 = {"residential", "unclassified", "tertiary", "tertiary_link", "living_street", "road"}
UNLIT_60 = {"unclassified", "tertiary"}


def add_guesses(ways):
    """Fill in likely limits for roads with nothing recorded (see the module notes)."""
    def cls(r):
        return CLASSES[r[3] >> 4]

    # 1. Gap fill along the same named or numbered road, a few passes for chains.
    ends = defaultdict(list)
    for k, r in enumerate(ways):
        if r[4] or r[5]:
            ends[r[9]].append(k); ends[r[10]].append(k)
    filled = 0
    for _ in range(3):
        changed = 0
        for r in ways:
            if r[1] or r[2] or not (r[4] or r[5]) or cls(r) in ("motorway", "service"):
                continue
            # Both ends must join the same road with a limit, and they must agree:
            # a true gap. A road leaving a village with one end at 30 is not filled.
            per_end = []
            for node in (r[9], r[10]):
                vals = set()
                for k in ends.get(node, ()):
                    o = ways[k]
                    if o is r or not ((r[5] and o[5] == r[5]) or (r[4] and o[4] == r[4])):
                        continue
                    vals.update(v for v in (o[1], o[2]) if v)
                per_end.append(vals)
            if not per_end[0] or not per_end[1]:
                continue
            seen = per_end[0] | per_end[1]
            if len(seen) == 1:
                v = seen.pop()
                r[1] = r[2] = v
                r[7] = 3
                changed += 1
        filled += changed
        if not changed:
            break

    # 2-4. Rules of the road for whatever is still blank.
    rules = 0
    for r in ways:
        if r[1] or r[2]:
            continue
        c = cls(r)
        v = 0
        if r[8] == 1 and c in LIT_30:
            v = 30
        elif r[8] == -1 and c in UNLIT_60:
            v = 60
        elif c == "residential":
            v = 30
        elif c == "living_street":
            v = 20
        if v:
            r[1] = r[2] = v
            r[7] = 3
            rules += 1
    return filled, rules


def varint(n):
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            return bytes(out)


def zig(n):
    return varint((n << 1) ^ (n >> 63))


def encode(ways, cams, version):
    strings, sidx = [], {}

    def si(s):
        if not s:
            return 0
        if s not in sidx:
            sidx[s] = len(strings)
            strings.append(s)
        return sidx[s] + 1

    body = bytearray()
    body += varint(len(ways))
    for wid, lf, lb, flags, name, ref, pts, guess, *_ in ways:
        if version == 1 and guess:
            lf = lb = 0
        body += varint(wid) + bytes([lf, lb, flags])
        if version >= 2:
            body += bytes([guess])
        body += varint(si(name)) + varint(si(ref))
        body += varint(len(pts) // 2)
        plat = plon = 0
        for i in range(0, len(pts), 2):
            ilat, ilon = pts[i], pts[i + 1]
            body += zig(ilat - plat) + zig(ilon - plon)
            plat, plon = ilat, ilon
    body += varint(len(cams))
    for lat, lon, lim, d in cams:
        body += zig(round(lat * 1e6)) + zig(round(lon * 1e6)) + bytes([lim]) + struct.pack("<h", d)
    head = bytearray(b"LW1") + bytes([version]) + varint(len(strings))
    for s in strings:
        b = s.encode("utf-8")
        head += varint(len(b)) + b
    return bytes(head + body)


def main(src, outdir):
    t0 = time.time()
    h = Handler()
    h.apply_file(src, locations=True, idx=os.environ.get("LW_IDX", "flex_mem"))
    print(f"read {h.count} roads, {len(h.cameras)} cameras in {time.time()-t0:.0f}s", flush=True)

    filled, rules = add_guesses(h.ways)
    print(f"likely limits: {filled} gap-filled, {rules} from road rules", flush=True)

    cells_c = defaultdict(list)
    for c in h.cameras:
        cells_c[cell_of(c[0], c[1])].append(c)

    os.makedirs(outdir, exist_ok=True)
    known = h.known
    for version, prefix, index_name in ((1, "c", "index.json"), (2, "g", "index2.json")):
        index = {"version": version, "built": time.strftime("%Y-%m-%d"), "grid": [LAT0, LON0, DLAT, DLON],
                 "source": "© OpenStreetMap contributors, ODbL", "cells": {}}
        total = 0
        for c in sorted(set(h.cells_w) | set(cells_c)):
            ways = [h.ways[k] for k in h.cells_w.get(c, [])]
            data = gzip.compress(encode(ways, cells_c.get(c, []), version), 9)
            name = f"{prefix}_{c[0]}_{c[1]}.bin"
            with open(os.path.join(outdir, name), "wb") as f:
                f.write(data)
            index["cells"][f"{c[0]}_{c[1]}"] = len(data)
            total += len(data)
        index["roads"] = h.count
        index["roads_with_limit"] = known
        if version >= 2:
            index["roads_with_likely_limit"] = filled + rules
        index["cameras"] = len(h.cameras)
        with open(os.path.join(outdir, index_name), "w") as f:
            json.dump(index, f, separators=(",", ":"))
        print(f"v{version}: {len(index['cells'])} cells, {total/1e6:.1f} MB", flush=True)
    print(f"{known}/{h.count} roads with a recorded limit, {filled + rules} more with a likely one", flush=True)

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
