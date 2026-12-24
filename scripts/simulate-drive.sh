#!/bin/sh
# Feeds a drive into the Android emulator, one GPS reading a second, so the live screen moves.
#
#   scripts/simulate-drive.sh [route] [km/h] [serial]
#
#   route   a name from app/src/debug/assets/sample_routes.json, such as home-office (the default),
#           or a .gpx file
#   km/h    cruising speed, 40 by default. It slows for corners and at the ends.
#   serial  the emulator, emulator-5554 by default. Only emulators are accepted.
#
# Prints the route's length when it starts, so the distance Cruise records can be compared with it.
# Stop it with Ctrl+C; the position stays where it was.
set -e
ROUTE=${1:-home-office}
KMH=${2:-40}
SERIAL=${3:-emulator-5554}
case "$SERIAL" in emulator-*) ;; *) echo "Only emulators, not $SERIAL" >&2; exit 1 ;; esac
ADB=${ADB:-$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")}
HERE=$(cd "$(dirname "$0")/.." && pwd)
python3 - "$ROUTE" "$KMH" "$HERE/app/src/debug/assets/sample_routes.json" <<'PY' | while read -r lon lat knots; do
import json, math, sys, re
route, kmh, sample = sys.argv[1], float(sys.argv[2]), sys.argv[3]
if route.endswith(".gpx"):
    pts = [(float(a), float(b)) for a, b in re.findall(r'lat="([-\d.]+)"\s+lon="([-\d.]+)"', open(route).read())]
else:
    r = next(r for r in json.load(open(sample))["routes"] if f"{r['from']}-{r['to']}" == route)
    pts = [(c[1], c[0]) for c in r["coords"]]
def dist(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (*a, *b))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * 6371008.8 * math.asin(min(1, math.sqrt(h)))
along = [0.0]
for i in range(1, len(pts)): along.append(along[-1] + dist(pts[i - 1], pts[i]))
total = along[-1]
print(f"# {route}: {total / 1000:.3f} km", file=sys.stderr)
def turn(i):
    if i <= 0 or i >= len(pts) - 1: return 0
    a = math.atan2(pts[i][0] - pts[i-1][0], pts[i][1] - pts[i-1][1]); b = math.atan2(pts[i+1][0] - pts[i][0], pts[i+1][1] - pts[i][1])
    return abs((b - a + math.pi) % (2 * math.pi) - math.pi)
at, v, k, cruise = 0.0, 0.0, 0, kmh / 3.6
while True:
    while k < len(pts) - 2 and along[k + 1] < at: k += 1
    nxt = min(len(pts) - 1, k + 1)
    corner = turn(nxt) > 0.6 and along[nxt] - at < 40
    target = 4.0 if corner else 3.0 if total - at < 60 else cruise
    v += max(-2.0, min(1.5, target - v))
    p = (at - along[k]) / max(1e-9, along[k + 1] - along[k]) if k + 1 < len(pts) else 1
    lat = pts[k][0] + (pts[k + 1][0] - pts[k][0]) * p
    lon = pts[k][1] + (pts[k + 1][1] - pts[k][1]) * p
    print(f"{lon:.7f} {lat:.7f} {v * 1.943844:.2f}", flush=True)
    if at >= total: break
    at = min(total, at + v)
PY
  case "$lon" in "#"*) continue ;; esac
  "$ADB" -s "$SERIAL" emu geo fix "$lon" "$lat" 920 12 "$knots" >/dev/null
  sleep 1
done
echo "Arrived." >&2
