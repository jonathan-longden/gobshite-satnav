#!/usr/bin/env python3
"""Build Limit Watch speed-limit packs from an OpenStreetMap extract.

Input:  a .osm.pbf (or .osm) file already filtered to roads and speed cameras.
Output: one gzipped binary file per grid cell, plus index.json.

The grid is fixed so the app can work out which file it needs from its position:
    row = floor((lat - LAT0) / DLAT), col = floor((lon - LON0) / DLON)

Speed limits are never guessed. A road gets a number only when OpenStreetMap
states it (e.g. "30 mph") or names a UK national limit ("GB:nsl_single" etc.),
or it is a motorway (70). Otherwise the limit is 0 = unknown.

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
VERSION = 1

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
        self.cells_w = defaultdict(list)  # cell -> [(id, lf, lb, flags, name, ref, array of lat,lon e6)]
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
        rec = (w.id, lf, lb, flags, w.tags.get("name", ""), w.tags.get("ref", ""), pts)
        for c in cells:
            self.cells_w[c].append(rec)
        self.count += 1
        self.known += 1 if (lf or lb) else 0
        if self.count % 500000 == 0:
            print(f"  {self.count} roads", flush=True)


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


def encode(ways, cams):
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
    for wid, lf, lb, flags, name, ref, pts in ways:
        body += varint(wid) + bytes([lf, lb, flags]) + varint(si(name)) + varint(si(ref))
        body += varint(len(pts) // 2)
        plat = plon = 0
        for i in range(0, len(pts), 2):
            ilat, ilon = pts[i], pts[i + 1]
            body += zig(ilat - plat) + zig(ilon - plon)
            plat, plon = ilat, ilon
    body += varint(len(cams))
    for lat, lon, lim, d in cams:
        body += zig(round(lat * 1e6)) + zig(round(lon * 1e6)) + bytes([lim]) + struct.pack("<h", d)
    head = bytearray(b"LW1") + bytes([VERSION]) + varint(len(strings))
    for s in strings:
        b = s.encode("utf-8")
        head += varint(len(b)) + b
    return bytes(head + body)


def main(src, outdir):
    t0 = time.time()
    h = Handler()
    h.apply_file(src, locations=True, idx=os.environ.get("LW_IDX", "flex_mem"))
    print(f"read {h.count} roads, {len(h.cameras)} cameras in {time.time()-t0:.0f}s", flush=True)

    cells_w, cells_c = h.cells_w, defaultdict(list)
    for c in h.cameras:
        cells_c[cell_of(c[0], c[1])].append(c)

    os.makedirs(outdir, exist_ok=True)
    index = {"version": VERSION, "built": time.strftime("%Y-%m-%d"), "grid": [LAT0, LON0, DLAT, DLON],
             "source": "© OpenStreetMap contributors, ODbL", "cells": {}}
    total = 0
    known = h.known
    for c in sorted(set(cells_w) | set(cells_c)):
        data = gzip.compress(encode(cells_w.get(c, []), cells_c.get(c, [])), 9)
        name = f"c_{c[0]}_{c[1]}.bin"
        with open(os.path.join(outdir, name), "wb") as f:
            f.write(data)
        index["cells"][f"{c[0]}_{c[1]}"] = len(data)
        total += len(data)
    index["roads"] = h.count
    index["roads_with_limit"] = known
    index["cameras"] = len(h.cameras)
    with open(os.path.join(outdir, "index.json"), "w") as f:
        json.dump(index, f, separators=(",", ":"))
    print(f"{len(index['cells'])} cells, {total/1e6:.1f} MB, {known}/{h.count} roads with a limit", flush=True)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
