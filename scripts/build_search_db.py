#!/usr/bin/env python3
"""Builds Mouthy Maps' offline search database (SQLite, FTS4).

Inputs:  an OpenStreetMap .osm.pbf extract (already filtered with osmium tags-filter)
         and optionally the OS Code-Point Open CSV zip (UK postcodes, Open Government Licence).
Output:  uk-search.db with
         p(id, name, area, kind, lat, lon, cell)  — places, streets and points of interest
         f (FTS4, external content on p)          — full-text index over name + area
         pc(pc, lat, lon)                          — postcodes without spaces, upper case
kind: 0 city/town, 1 village/suburb/hamlet, 2 street, 3 point of interest.
"""
import math, sqlite3, sys, zipfile, io, csv, os
from collections import defaultdict

import osmium

pbf, out = sys.argv[1], sys.argv[2]
codepoint = sys.argv[3] if len(sys.argv) > 3 else None

TOWN = {"city", "town"}
LOCAL = {"village", "suburb", "hamlet", "neighbourhood", "quarter", "locality"}
ROADS = {"motorway", "trunk", "primary", "secondary", "tertiary", "unclassified", "residential",
         "living_street", "service", "pedestrian", "road", "trunk_link", "primary_link", "secondary_link"}
POI_KEYS = {
    "amenity": {"fuel", "pub", "restaurant", "cafe", "fast_food", "hospital", "school", "college", "university",
                "parking", "library", "pharmacy", "doctors", "dentist", "cinema", "theatre", "police",
                "fire_station", "post_office", "bank", "townhall", "community_centre", "place_of_worship",
                "bus_station", "ferry_terminal", "charging_station", "veterinary", "bar", "nightclub", "car_wash"},
    "shop": None,  # any named shop
    "tourism": {"hotel", "motel", "guest_house", "attraction", "museum", "zoo", "theme_park", "camp_site",
                "caravan_site", "viewpoint", "hostel"},
    "leisure": {"park", "sports_centre", "stadium", "golf_course", "swimming_pool", "nature_reserve", "marina"},
    "railway": {"station"},
    "aeroway": {"aerodrome"},
}


def poi_kind(tags):
    for k, allowed in POI_KEYS.items():
        v = tags.get(k)
        if v and (allowed is None or v in allowed):
            return True
    return False


places, streets, pois = [], {}, []


class H(osmium.SimpleHandler):
    def node(self, n):
        name = n.tags.get("name")
        if not name or not n.location.valid():
            return
        pl = n.tags.get("place")
        if pl in TOWN or pl in LOCAL:
            places.append((name, 0 if pl in TOWN else 1, n.location.lat, n.location.lon))
        elif poi_kind(n.tags):
            pois.append((name, n.location.lat, n.location.lon))

    def way(self, w):
        name = w.tags.get("name")
        if not name:
            return
        try:
            pts = [(nd.lat, nd.lon) for nd in w.nodes if nd.location.valid()]
        except osmium.InvalidLocationError:
            return
        if not pts:
            return
        lat, lon = pts[len(pts) // 2]
        if w.tags.get("highway") in ROADS:
            # One record per street name per ~1 km square; long roads get several.
            key = (name, round(lat * 90), round(lon * 55))
            streets.setdefault(key, (name, lat, lon))
        elif poi_kind(w.tags):
            la = sum(p[0] for p in pts) / len(pts); lo = sum(p[1] for p in pts) / len(pts)
            pois.append((name, la, lo))


H().apply_file(pbf, locations=True, idx="flex_mem")
print(f"places {len(places)}  street pieces {len(streets)}  pois {len(pois)}", flush=True)

# Grid of places for "nearest town / suburb" lookups.
grid = defaultdict(list)
for i, (name, k, la, lo) in enumerate(places):
    grid[(int(la * 10), int(lo * 10))].append(i)


def dist_km(a, b, c, d):
    x = (d - b) * math.cos(math.radians((a + c) / 2)); y = c - a
    return math.hypot(x, y) * 111.2


def nearest(la, lo, kind, max_km):
    best, bd = None, max_km
    cy, cx = int(la * 10), int(lo * 10)
    r = 2 if max_km <= 6 else 3
    for dy in range(-r, r + 1):
        for dx in range(-r, r + 1):
            for i in grid.get((cy + dy, cx + dx), ()):
                name, k, pla, plo = places[i]
                if k != kind:
                    continue
                d = dist_km(la, lo, pla, plo)
                if d < bd:
                    best, bd = name, d
    return best


def area_for(la, lo, own=None):
    local = nearest(la, lo, 1, 3.0)
    town = nearest(la, lo, 0, 15.0)
    parts = [p for p in (local, town) if p and p != own]
    return ", ".join(dict.fromkeys(parts))


if os.path.exists(out):
    os.remove(out)
db = sqlite3.connect(out)
db.executescript("""
PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF; PRAGMA page_size=4096;
CREATE TABLE p(id INTEGER PRIMARY KEY, name TEXT, area TEXT, kind INTEGER, lat REAL, lon REAL, cell INTEGER);
CREATE TABLE pc(pc TEXT PRIMARY KEY, lat REAL, lon REAL) WITHOUT ROWID;
""")


def cell(la, lo):
    return int(math.floor(la * 100)) * 100000 + int(math.floor(lo * 100) + 50000)


rows = []
for name, k, la, lo in places:
    rows.append((name, "" if k == 0 else area_for(la, lo, own=name), k, la, lo))
for name, la, lo in streets.values():
    rows.append((name, area_for(la, lo), 2, la, lo))
for name, la, lo in pois:
    rows.append((name, area_for(la, lo), 3, la, lo))
db.executemany("INSERT INTO p(name, area, kind, lat, lon, cell) VALUES (?,?,?,?,?,?)",
               [(n, a, k, round(la, 6), round(lo, 6), cell(la, lo)) for n, a, k, la, lo in rows])
db.execute("CREATE INDEX p_cell ON p(cell)")
db.execute("CREATE VIRTUAL TABLE f USING fts4(content='p', name, area, tokenize=unicode61)")
db.execute("INSERT INTO f(docid, name, area) SELECT id, name, area FROM p")
db.execute("INSERT INTO f(f) VALUES('optimize')")
print(f"rows {len(rows)}", flush=True)

if codepoint:
    from pyproj import Transformer
    tr = Transformer.from_crs("EPSG:27700", "EPSG:4326", always_xy=True)
    n = 0
    with zipfile.ZipFile(codepoint) as z:
        for member in z.namelist():
            if not (member.lower().endswith(".csv") and "data/csv/" in member.lower()):
                continue
            batch = []
            for r in csv.reader(io.TextIOWrapper(z.open(member), encoding="utf-8")):
                if len(r) < 4 or not r[2].strip().isdigit():
                    continue
                e, nn = float(r[2]), float(r[3])
                if e == 0 and nn == 0:
                    continue
                lo, la = tr.transform(e, nn)
                batch.append((r[0].replace(" ", "").upper(), round(la, 6), round(lo, 6)))
            db.executemany("INSERT OR IGNORE INTO pc VALUES (?,?,?)", batch)
            n += len(batch)
    print(f"postcodes {n}", flush=True)

db.commit()
db.execute("VACUUM")
db.close()
print("done", os.path.getsize(out) // 1048576, "MB")
