"""
Work out, for every UK speed camera on OpenStreetMap, the stretch of road that leads up to it.

  cameras.py keep.osm.pbf approaches.csv all-cameras.csv

approaches.csv:  id|road|lat lon,lat lon,...   from up to 520 m before the camera, ending at the camera.
One line per direction of travel. A camera on a two-way road gets both directions unless the map says
which way it works, because an extra warning is better than a missed one.
all-cameras.csv: id,lat,lon  (only used to compare with the old rule when testing)
"""
import math
import sys
from collections import Counter, defaultdict

LENGTH_M = 520
NEAR_M = 35        # a camera further than this from any road is ignored
SIMILAR_M = 8      # roads this much further than the nearest one are considered too
RANK = {"motorway": 0, "trunk": 1, "primary": 2, "secondary": 3, "tertiary": 4,
        "unclassified": 5, "residential": 5, "living_street": 6}


def xy(p, o):
    """Metres east and north of o."""
    return ((p[1] - o[1]) * 111320.0 * math.cos(math.radians(o[0])), (p[0] - o[0]) * 110540.0)


def dist(a, b):
    x, y = xy(b, a)
    return math.hypot(x, y)


def turn(a, b, c):
    """How far the road bends at b, in degrees, going a -> b -> c."""
    x1, y1 = xy(b, a)
    x2, y2 = xy(c, b)
    d = abs(math.degrees(math.atan2(x1, y1) - math.atan2(x2, y2))) % 360
    return min(d, 360 - d)


class Way:
    __slots__ = ("ids", "pts", "rank", "names", "label", "oneway")

    def __init__(self, ids, pts, tags):
        self.ids, self.pts = ids, pts
        hw = tags.get("highway", "")
        self.rank = RANK.get(hw.replace("_link", ""), 7) + (0.5 if hw.endswith("_link") else 0)
        ref, name = tags.get("ref", ""), tags.get("name", "")
        self.names = {n for n in (ref, name) if n}
        self.label = " ".join(n for n in (ref, name) if n).replace("|", " ") or "Unnamed road"
        ow = tags.get("oneway", "")
        if ow in ("-1", "reverse"):
            self.oneway = -1
        elif ow in ("yes", "1", "true") or (ow != "no" and (hw in ("motorway", "motorway_link") or
                                                            tags.get("junction") in ("roundabout", "circular"))):
            self.oneway = 1
        else:
            self.oneway = 0

    def upstream(self, pos, forward):
        """Points passed before reaching position pos, nearest first."""
        r = range(pos - 1, -1, -1) if forward else range(pos + 1, len(self.pts))
        return [(self.ids[i], self.pts[i]) for i in r]

    def allows(self, forward):
        return self.oneway >= 0 if forward else self.oneway <= 0


def nearest_on(way, cam):
    """(distance, segment index, point) of the closest place on the way."""
    best = None
    for i in range(len(way.pts) - 1):
        ax, ay = xy(way.pts[i], cam)
        bx, by = xy(way.pts[i + 1], cam)
        dx, dy = bx - ax, by - ay
        l2 = dx * dx + dy * dy
        t = 0.0 if l2 == 0 else max(0.0, min(1.0, -(ax * dx + ay * dy) / l2))
        d = math.hypot(ax + t * dx, ay + t * dy)
        if best is None or d < best[0]:
            a, b = way.pts[i], way.pts[i + 1]
            best = (d, i, (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t))
    return best


def trace(way, start, first, at_node):
    """Follow the road back from the camera. first: upstream points on the camera's own way, nearest first."""
    path, length, names = [start], 0.0, way.names
    used = {id(way)}
    ahead = first
    while True:
        node = None
        for nid, p in ahead:
            step = dist(path[-1], p)
            if step < 0.05:
                node = nid
                continue
            if length + step >= LENGTH_M:
                f = (LENGTH_M - length) / step
                a = path[-1]
                path.append((a[0] + (p[0] - a[0]) * f, a[1] + (p[1] - a[1]) * f))
                return path[::-1]
            path.append(p)
            length += step
            node = nid
        if node is None or len(path) < 2:
            break
        # Carry on along the same road where ways join, else the straightest one.
        options = []
        for w, pos in at_node.get(node, ()):
            if id(w) in used:
                continue
            for forward in (True, False):
                if not w.allows(forward):
                    continue
                up = w.upstream(pos, forward)
                if not up:
                    continue
                bend = turn(up[0][1], path[-1], path[-2])
                same = bool(names & w.names)
                if bend < (60 if same else 35):
                    options.append((not same, bend, len(options), w, up))
        if not options:
            break
        _, _, _, w, ahead = min(options)
        used.add(id(w))
        names = w.names or names
    return path[::-1] if length >= 40 else None


def simplify(pts, tol=2.5):
    if len(pts) < 3:
        return pts
    o = pts[0]
    x2, y2 = xy(pts[-1], o)
    l2 = x2 * x2 + y2 * y2
    worst, at = 0.0, 0
    for i in range(1, len(pts) - 1):
        x, y = xy(pts[i], o)
        t = 0 if l2 == 0 else max(0, min(1, (x * x2 + y * y2) / l2))
        d = math.hypot(x - t * x2, y - t * y2)
        if d > worst:
            worst, at = d, i
    if worst <= tol:
        return [pts[0], pts[-1]]
    return simplify(pts[:at + 1], tol)[:-1] + simplify(pts[at:], tol)


def approaches(cam_id, cam, tags, ways, at_node, coming_from):
    """[(road, path)] for one camera, given the roads near it."""
    found = [(0.0, w, pos, None) for w, pos in at_node.get(cam_id, ())]
    if not found:
        for w in ways:
            d, i, p = nearest_on(w, cam)
            if d <= NEAR_M:
                found.append((d, w, i, p))
    if not found:
        return []
    near = min(f[0] for f in found)
    close = [f for f in found if f[0] <= near + SIMILAR_M]
    # By a junction, the camera belongs to the bigger road.
    top = min(close, key=lambda f: (f[1].rank, f[0]))[1]
    close = [f for f in close if f[1].rank == top.rank and (f[1] is top or f[1].names & top.names)]
    out = []
    for d, w, i, p in close:
        for forward in (True, False):
            if not w.allows(forward):
                continue
            if p is None:  # the camera is a point on the road itself
                want = tags.get("direction", "")
                if want in ("forward", "backward") and (want == "forward") != forward:
                    continue
                path = trace(w, cam, w.upstream(i, forward), at_node)
            else:
                first = ([(w.ids[i], w.pts[i])] + w.upstream(i, True)) if forward else w.upstream(i, False)
                path = trace(w, p, first, at_node)
            if path:
                out.append((w.label, simplify(path)))
    if coming_from and len(out) > 1:
        fx, fy = xy(cam, coming_from)
        kept = [o for o in out if (lambda v: v[0] * fx + v[1] * fy > 0)(xy(o[1][-1], o[1][-2]))]
        out = kept or out
    return out


def main(source, out_file, all_file):
    import osmium

    cams = {}
    for n in osmium.FileProcessor(source, osmium.osm.NODE).with_filter(osmium.filter.KeyFilter("highway")):
        if n.tags.get("highway") == "speed_camera":
            cams[n.id] = ((n.location.lat, n.location.lon), dict((t.k, t.v) for t in n.tags))
    if len(cams) < 1000:
        sys.exit(f"Only {len(cams)} cameras found, which can't be right")

    # Some cameras also say where the watched traffic comes from.
    from_node = {}
    for r in osmium.FileProcessor(source, osmium.osm.RELATION).with_filter(osmium.filter.KeyFilter("enforcement")):
        nodes = defaultdict(list)
        for m in r.members:
            if m.type == "n":
                nodes[m.role].append(m.ref)
        if len(nodes["from"]) == 1:
            for dev in nodes["device"]:
                if dev in cams:
                    from_node.setdefault(dev, set()).add(nodes["from"][0])
    wanted = {f for s in from_node.values() for f in s}
    where = {}
    if wanted:
        for n in osmium.FileProcessor(source, osmium.osm.NODE).with_filter(osmium.filter.IdFilter(wanted)):
            where[n.id] = (n.location.lat, n.location.lon)

    def cell(p):
        return int(math.floor(p[0] * 200)), int(math.floor(p[1] * 200))

    keep = set()
    for (p, _) in cams.values():
        cy, cx = cell(p)
        keep.update((cy + a, cx + b) for a in (-1, 0, 1) for b in (-2, -1, 0, 1, 2))

    at_node, by_cell, count = defaultdict(list), defaultdict(list), 0
    ways = osmium.FileProcessor(source, osmium.osm.NODE | osmium.osm.WAY).with_locations() \
        .with_filter(osmium.filter.EntityFilter(osmium.osm.WAY)).with_filter(osmium.filter.KeyFilter("highway"))
    for w in ways:
        good = [(n.ref, (n.location.lat, n.location.lon)) for n in w.nodes if n.location.valid()]
        cells = {cell(p) for _, p in good}
        if len(good) < 2 or not (cells & keep):
            continue
        way = Way([g[0] for g in good], [g[1] for g in good], dict((t.k, t.v) for t in w.tags))
        if way.rank >= 7:
            continue
        count += 1
        for pos, nid in enumerate(way.ids):
            at_node[nid].append((way, pos))
        for a, b in zip(way.pts, way.pts[1:]):   # every cell the road passes through
            steps = int(dist(a, b) // 150) + 1
            for s in range(steps + 1):
                c = cell((a[0] + (b[0] - a[0]) * s / steps, a[1] + (b[1] - a[1]) * s / steps))
                if not by_cell[c] or by_cell[c][-1] is not way:
                    by_cell[c].append(way)

    tally, lines = Counter(), []
    with open(all_file, "w", encoding="utf-8") as f:
        for i in sorted(cams):
            f.write(f"{i},{cams[i][0][0]:.6f},{cams[i][0][1]:.6f}\n")
    for i in sorted(cams):
        p, tags = cams[i]
        cy, cx = cell(p)
        near = {id(w): w for a in (-1, 0, 1) for b in (-1, 0, 1) for w in by_cell.get((cy + a, cx + b), ())}
        froms = from_node.get(i, set())
        origin = where.get(next(iter(froms))) if len(froms) == 1 else None
        found = approaches(i, p, tags, list(near.values()), at_node, origin)
        tally[min(len(found), 3)] += 1
        for road, path in found:
            lines.append(f"{i}|{road}|" + ",".join(f"{a:.5f} {b:.5f}" for a, b in path))
    with open(out_file, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print(f"{len(cams)} cameras, {count} roads nearby. One direction: {tally[1]}, two: {tally[2]}, "
          f"more: {tally[3]}, not beside a road (left out): {tally[0]}. Traffic direction mapped: {len(from_node)}")


if __name__ == "__main__":
    main(*sys.argv[1:4])
