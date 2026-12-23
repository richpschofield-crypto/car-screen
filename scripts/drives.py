"""
Pretend drives along real roads, one GPS fix a second, to test the camera warnings.

  drives.py area.osm.pbf folder     writes folder/<name>.csv: lat,lon,heading,mph per line
"""
import heapq
import math
import os
import random
import sys
from collections import defaultdict

import osmium
from cameras import Way, dist, xy

PLACES = {"Kingston": (51.4110, -0.3062), "Hook": (51.2800, -0.9616), "Hyde Park": (51.5030, -0.1525)}
DRIVES = [("Kingston", "Hook"), ("Hook", "Kingston"), ("Kingston", "Hyde Park"), ("Hyde Park", "Kingston")]
MPH = {0: 68, 1: 50, 2: 36, 3: 32, 4: 28, 5: 20, 6: 12}

edges, where = defaultdict(list), {}
for w in osmium.FileProcessor(sys.argv[1], osmium.osm.NODE | osmium.osm.WAY).with_locations() \
        .with_filter(osmium.filter.EntityFilter(osmium.osm.WAY)).with_filter(osmium.filter.KeyFilter("highway")):
    tags = dict((t.k, t.v) for t in w.tags)
    if tags.get("access") in ("no", "private") or tags.get("motor_vehicle") in ("no", "private"):
        continue
    good = [(n.ref, (n.location.lat, n.location.lon)) for n in w.nodes if n.location.valid()]
    if len(good) < 2:
        continue
    way = Way([g[0] for g in good], [g[1] for g in good], tags)
    mph = MPH.get(int(way.rank), 20) * (0.7 if way.rank % 1 else 1)
    for (a, pa), (b, pb) in zip(good, good[1:]):
        where[a], where[b] = pa, pb
        t = dist(pa, pb) / (mph * 0.44704)
        if way.allows(True):
            edges[a].append((b, t, mph))
        if way.allows(False):
            edges[b].append((a, t, mph))


def route(start, end):
    best, prev, queue = {start: 0.0}, {}, [(0.0, start)]
    while queue:
        t, n = heapq.heappop(queue)
        if n == end:
            break
        if t > best[n]:
            continue
        for m, dt, mph in edges[n]:
            if t + dt < best.get(m, 1e18):
                best[m] = t + dt
                prev[m] = (n, mph)
                heapq.heappush(queue, (t + dt, m))
    if end not in prev:
        return None
    out = [(end, 30)]
    while out[-1][0] != start:
        n, mph = prev[out[-1][0]]
        out.append((n, mph))
    return [(where[n], mph) for n, mph in out[::-1]]


def nearest(p):
    return sorted((n for n in edges), key=lambda n: dist(where[n], p))[:40]


os.makedirs(sys.argv[2], exist_ok=True)
random.seed(7)
for a, b in DRIVES:
    line = None
    for s, e in zip(nearest(PLACES[a]), nearest(PLACES[b])):
        line = route(s, e)
        if line:
            break
    if not line:
        sys.exit(f"No route {a} to {b}")
    fixes, carry, nx, ny, miles = [], 0.0, 0.0, 0.0, 0.0
    for (p, mph), (q, _) in zip(line, line[1:]):
        d = dist(p, q)
        miles += d / 1609.344
        if d == 0:
            continue
        v = mph * 0.44704
        x, y = xy(q, p)
        head = math.degrees(math.atan2(x, y)) % 360
        while carry < d:
            f = carry / d
            # GPS wanders a few metres either way.
            nx, ny = 0.9 * nx + random.gauss(0, 1.6), 0.9 * ny + random.gauss(0, 1.6)
            lat = p[0] + (q[0] - p[0]) * f + ny / 110540
            lon = p[1] + (q[1] - p[1]) * f + nx / (111320 * math.cos(math.radians(p[0])))
            fixes.append(f"{lat:.6f},{lon:.6f},{(head + random.gauss(0, 4)) % 360:.1f},{mph:.0f}")
            carry += v
        carry -= d
    with open(os.path.join(sys.argv[2], f"{a} to {b}.csv"), "w") as f:
        f.write("\n".join(fixes))
    print(f"{a} to {b}: {miles:.1f} miles, {len(fixes)} fixes")
