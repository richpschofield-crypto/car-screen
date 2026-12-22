"""Turn osmium's text output of UK speed cameras into the small list stored in the app: id,lat,lon."""
import sys

rows = {}
with open(sys.argv[1], encoding="utf-8") as f:
    for line in f:
        parts = line.split()
        if not parts or not parts[0].startswith("n"):
            continue
        lon = next((p[1:] for p in parts[1:] if p.startswith("x")), "")
        lat = next((p[1:] for p in parts[1:] if p.startswith("y")), "")
        if lat and lon:
            rows[int(parts[0][1:])] = (float(lat), float(lon))
if len(rows) < 1000:
    sys.exit(f"Only {len(rows)} cameras found, which can't be right")
with open(sys.argv[2], "w", encoding="utf-8") as out:
    for i in sorted(rows):
        out.write(f"{i},{rows[i][0]:.6f},{rows[i][1]:.6f}\n")
