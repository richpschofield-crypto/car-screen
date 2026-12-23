"""Small made-up road layouts, to check the right approach is worked out."""
from collections import defaultdict
from cameras import Way, approaches, dist

O = (51.4, -0.3)
def at(x, y): return (O[0] + y / 110540, O[1] + x / (111320 * 0.62388))
def build(*ws):
    ways, nodes = [], defaultdict(list)
    for ids, pts, tags in ws:
        w = Way(ids, [at(*p) for p in pts], tags); ways.append(w)
        for i, n in enumerate(ids): nodes[n].append((w, i))
    return ways, nodes
def run(cam, ws, cid=99, tags={}, frm=None):
    ways, nodes = build(*ws)
    return approaches(cid, at(*cam), tags, ways, nodes, at(*frm) if frm else None)
def total(p): return sum(dist(a, b) for a, b in zip(p, p[1:]))

A = {"highway": "primary", "ref": "A1"}
# Two-way road in two pieces: both directions, each running on across the join.
two = [([1, 2], [(0, -900), (0, -100)], A), ([2, 3], [(0, -100), (0, 900)], A)]
r = run((5, 0), two); assert len(r) == 2 and all(abs(total(p) - 520) < 3 for _, p in r), r
# The map says traffic comes from the south.
r = run((5, 0), two, frm=(0, -50)); assert len(r) == 1 and r[0][1][0][0] < r[0][1][-1][0]
# Dual carriageway: only the side the camera is on.
D = dict(A, oneway="yes")
dual = [([1, 2], [(0, -900), (0, 900)], D), ([3, 4], [(20, 900), (20, -900)], D)]
r = run((-4, 0), dual); assert len(r) == 1 and r[0][1][0][0] < r[0][1][-1][0]
# Beside a junction: belongs to the main road, not the side road.
side = [([1, 2, 3], [(0, -900), (0, 0), (0, 900)], A), ([2, 5], [(0, 0), (400, 0)], {"highway": "residential", "name": "Side St"})]
r = run((6, 2), side); assert len(r) == 2 and {x[0] for x in r} == {"A1"}
# Point on the road itself, with a direction.
on = [([1, 99, 3], [(0, -900), (0, 0), (0, 900)], A)]
assert len(run((0, 0), on)) == 2
r = run((0, 0), on, tags={"direction": "backward"}); assert len(r) == 1 and r[0][1][0][0] > r[0][1][-1][0]
# Nowhere near a road.
assert run((80, 0), [([1, 2], [(0, -900), (0, 900)], A)]) == []
print("Road tracing checks passed")
