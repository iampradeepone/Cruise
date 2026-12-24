#!/usr/bin/env python3
"""Writes Cruise's two map styles into app/src/main/assets/map/.

Calm land, a clear road hierarchy (motorway, main, minor), quiet water and parks, few labels, no
shops or landmarks. Map data is OpenFreeMap's OpenMapTiles vector tiles; nothing else is fetched.
Run it after changing a colour:  python3 scripts/make-map-styles.py
"""
import json, os

LOOKS = {
    "dark": dict(
        bg="#13171A", land="#151A1D", park="#14201A", wood="#152119", water="#0B1620", waterline="#10202C",
        building="#1B2125", building3d="#232A2F", rail="#2A3237",
        minor="#252C31", minor_case=None, main="#333C42", main_case=None, trunk="#4A4436", trunk_case=None,
        motorway="#5C5032", motorway_case=None, label="#8F9AA1", label_main="#B4BEC4", halo="#13171A",
        place="#A3AEB6", place_big="#C9D1D6", water_label="#4D6A80",
    ),
    "light": dict(
        bg="#EEF0EE", land="#EEF0EE", park="#DCE8D6", wood="#D5E3CF", water="#C9DAE4", waterline="#B8CDDA",
        building="#E1E3E0", building3d="#D9DCD8", rail="#D2D6D6",
        minor="#FFFFFF", minor_case="#DADEDD", main="#FFFFFF", main_case="#CBD1D2", trunk="#FFF3CF", trunk_case="#E3CD8C",
        motorway="#FFE49A", motorway_case="#D9B24A", label="#5A646B", label_main="#3D464C", halo="#FFFFFF",
        place="#566169", place_big="#2E363C", water_label="#5E7F94",
    ),
}

def zoom(*stops, base=1.5):
    return ["interpolate", ["exponential", base], ["zoom"], *[v for s in stops for v in s]]

MOTORWAY = ["match", ["get", "class"], ["motorway"], True, False]
TRUNK = ["match", ["get", "class"], ["trunk"], True, False]
MAIN = ["match", ["get", "class"], ["primary", "secondary"], True, False]
TERTIARY = ["match", ["get", "class"], ["tertiary"], True, False]
MINOR = ["match", ["get", "class"], ["minor", "service"], True, False]
NOT_TUNNEL = ["!=", ["get", "brunnel"], "tunnel"]

def road(id, flt, color, width, minzoom=0, case=False):
    return {
        "id": id, "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": minzoom,
        "filter": ["all", flt, NOT_TUNNEL] if not case else ["all", flt],
        "layout": {"line-cap": "round", "line-join": "round"},
        "paint": {"line-color": color, "line-width": width},
    }

def style(name, c):
    layers = [
        {"id": "background", "type": "background", "paint": {"background-color": c["bg"]}},
        {"id": "wood", "type": "fill", "source": "openmaptiles", "source-layer": "landcover",
         "filter": ["match", ["get", "class"], ["wood", "forest"], True, False], "paint": {"fill-color": c["wood"], "fill-opacity": 0.7}},
        {"id": "park", "type": "fill", "source": "openmaptiles", "source-layer": "park", "paint": {"fill-color": c["park"], "fill-opacity": 0.8}},
        {"id": "grass", "type": "fill", "source": "openmaptiles", "source-layer": "landuse",
         "filter": ["match", ["get", "class"], ["park", "grass", "cemetery", "pitch", "recreation_ground"], True, False],
         "paint": {"fill-color": c["park"], "fill-opacity": 0.6}},
        {"id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water", "paint": {"fill-color": c["water"]}},
        {"id": "waterway", "type": "line", "source": "openmaptiles", "source-layer": "waterway", "minzoom": 11,
         "paint": {"line-color": c["waterline"], "line-width": zoom((11, 0.6), (18, 3))}},
        {"id": "building", "type": "fill", "source": "openmaptiles", "source-layer": "building", "minzoom": 14,
         "paint": {"fill-color": c["building"], "fill-opacity": zoom((14, 0), (15.5, 1), base=1)}},
        # No raised buildings: extruded layers crashed the emulator's renderer and could not be
        # proven smooth on a phone.
        {"id": "rail", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 12,
         "filter": ["match", ["get", "class"], ["rail", "transit"], True, False],
         "paint": {"line-color": c["rail"], "line-width": zoom((12, 0.8), (18, 2)), "line-dasharray": [3, 2]}},
        {"id": "tunnel", "type": "line", "source": "openmaptiles", "source-layer": "transportation", "minzoom": 12,
         "filter": ["all", ["==", ["get", "brunnel"], "tunnel"], ["match", ["get", "class"], ["motorway", "trunk", "primary", "secondary", "tertiary"], True, False]],
         "paint": {"line-color": c["main"], "line-opacity": 0.5, "line-width": zoom((12, 1), (18, 10)), "line-dasharray": [2, 1]}},
    ]
    # Casings first (light look only), then fills from minor to motorway, so bigger roads sit on top.
    cases = [("minor", MINOR, 14, zoom((14, 2), (18, 16))), ("tertiary", TERTIARY, 12, zoom((12, 1.6), (18, 20))),
             ("main", MAIN, 9, zoom((9, 1.2), (18, 24))), ("trunk", TRUNK, 6, zoom((6, 1.2), (18, 28))),
             ("motorway", MOTORWAY, 5, zoom((5, 1.4), (18, 30)))]
    for n, f, z, w in cases:
        case = c[{"minor": "minor_case", "tertiary": "main_case", "main": "main_case", "trunk": "trunk_case", "motorway": "motorway_case"}[n]]
        if case:
            layers.append(road(f"road-{n}-case", f, case, w, z))
    fills = [("minor", MINOR, 13, c["minor"], zoom((13, 0.6), (18, 12))), ("tertiary", TERTIARY, 11, c["main"], zoom((11, 0.8), (18, 16))),
             ("main", MAIN, 8, c["main"], zoom((8, 0.6), (18, 20))), ("trunk", TRUNK, 5, c["trunk"], zoom((5, 0.6), (18, 24))),
             ("motorway", MOTORWAY, 4, c["motorway"], zoom((4, 0.8), (18, 26)))]
    for n, f, z, col, w in fills:
        if c[{"minor": "minor_case", "tertiary": "main_case", "main": "main_case", "trunk": "trunk_case", "motorway": "motorway_case"}[n]]:
            # Fill narrower than its casing.
            w = ["*", w, 0.78]
        layers.append(road(f"road-{n}", f, col, w, z))
    halo = {"text-halo-color": c["halo"], "text-halo-width": 1.6, "text-halo-blur": 0.4}
    layers += [
        {"id": "water-name", "type": "symbol", "source": "openmaptiles", "source-layer": "water_name", "minzoom": 12,
         "layout": {"text-field": ["coalesce", ["get", "name:en"], ["get", "name"]], "text-font": ["Noto Sans Italic"], "text-size": 12},
         "paint": {"text-color": c["water_label"], **halo}},
        {"id": "road-name-minor", "type": "symbol", "source": "openmaptiles", "source-layer": "transportation_name", "minzoom": 16,
         "filter": ["match", ["get", "class"], ["minor", "tertiary"], True, False],
         "layout": {"symbol-placement": "line", "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]], "text-font": ["Noto Sans Regular"],
                    "text-size": 13, "symbol-spacing": 400, "text-padding": 8},
         "paint": {"text-color": c["label"], **halo}},
        {"id": "road-name-main", "type": "symbol", "source": "openmaptiles", "source-layer": "transportation_name", "minzoom": 13,
         "filter": ["match", ["get", "class"], ["motorway", "trunk", "primary", "secondary"], True, False],
         "layout": {"symbol-placement": "line", "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]], "text-font": ["Noto Sans Bold"],
                    "text-size": zoom((13, 12), (17, 15), base=1), "symbol-spacing": 500, "text-padding": 10},
         "paint": {"text-color": c["label_main"], **halo}},
        {"id": "place-small", "type": "symbol", "source": "openmaptiles", "source-layer": "place", "minzoom": 12, "maxzoom": 16,
         "filter": ["match", ["get", "class"], ["suburb", "neighbourhood", "quarter"], True, False],
         "layout": {"text-field": ["coalesce", ["get", "name:en"], ["get", "name"]], "text-font": ["Noto Sans Regular"], "text-size": 13,
                    "text-transform": "uppercase", "text-letter-spacing": 0.08, "text-max-width": 8, "text-padding": 24},
         "paint": {"text-color": c["place"], **halo}},
        {"id": "place-big", "type": "symbol", "source": "openmaptiles", "source-layer": "place", "maxzoom": 13,
         "filter": ["match", ["get", "class"], ["city", "town"], True, False],
         "layout": {"text-field": ["coalesce", ["get", "name:en"], ["get", "name"]], "text-font": ["Noto Sans Bold"],
                    "text-size": zoom((5, 12), (12, 18), base=1), "text-max-width": 8},
         "paint": {"text-color": c["place_big"], **halo}},
    ]
    return {
        "version": 8, "name": f"Cruise {name}",
        "sources": {"openmaptiles": {"type": "vector", "url": "https://tiles.openfreemap.org/planet",
                                     "attribution": "© OpenStreetMap, OpenMapTiles, OpenFreeMap"}},
        "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
        "layers": layers,
    }

out = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "map")
os.makedirs(out, exist_ok=True)
for name, colors in LOOKS.items():
    with open(os.path.join(out, f"cruise-{name}.json"), "w") as f:
        json.dump(style(name, colors), f, separators=(",", ":"))
    print("wrote", f"cruise-{name}.json")
