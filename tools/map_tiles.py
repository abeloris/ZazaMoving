#!/usr/bin/env python3
"""Genera el mapa base de la app desde OpenStreetMap.

Lee un extracto de OpenStreetMap (.osm.pbf, p. ej. el de Aragón de Geofabrik) y
escribe las teselas (zaragoza.mbtiles) y los nombres de barrios y núcleos
(places.geojson) de app/src/main/assets/map/.

Cada objeto lleva su zoom mínimo ("tippecanoe": {"minzoom": …}), sacado de los
niveles de detalle de CoMaps (data/styles/default/include/*.mapcss; zoom
MapLibre = zoom CoMaps − 1). tippecanoe no descarta nada por densidad: lo que
hay en un zoom es lo que se decide aquí, no lo que cabe.

Capas (nombres y campos que usa assets/map/style.json):
    water       agua (superficies)                      name
    waterway    ríos, canales, acequias                 name, waterway, tunnel
    landcover   parques, jardines, bosques, campos…     name, leisure, landuse, natural
    road_major  autovías a secundarias                  name, highway, ref, bridge, tunnel
    road_minor  terciarias, calles, caminos, aceras     name, highway, bridge, tunnel
    railway     tren y tranvía                          railway, service, bridge, tunnel
    building    edificios                               building:levels
    transit     estaciones                              name, railway, amenity
    poi         lugares con nombre (CoMaps)             name, class, subclass, minzoom
    housenumber números de portal                       housenumber

En "poi", class es la clave de OSM (amenity, shop, tourism…), subclass su valor
y minzoom el zoom MapLibre desde el que CoMaps lo enseña (puede pasar de 16, el
último zoom de las teselas: el estilo filtra con él).

Uso:
    pip install osmium
    curl -LO https://download.geofabrik.de/europe/spain/aragon-latest.osm.pbf
    python3 tools/map_tiles.py aragon-latest.osm.pbf app/src/main/assets/map \\
        --comaps ruta/a/comaps

Necesita osmium-tool y tippecanoe. Si se cambian las teselas, subir
MapStyleLoader.TILES_FILE para que la app las copie de nuevo.

Datos © colaboradores de OpenStreetMap, licencia ODbL.
"""

import argparse
import json
import re
import sqlite3
import subprocess
import sys
import tempfile
from pathlib import Path

import osmium

# Zona del mapa de la app (MapStyleLoader.TILES_AREA).
SOUTH, WEST, NORTH, EAST = 41.581231, -0.998425, 41.714955, -0.786982
MIN_ZOOM, MAX_ZOOM = 10, 16

# Zoom mínimo (MapLibre) de cada tipo, del detalle por zoom de CoMaps y de las
# decisiones de la app (tabla del mapa base).
ROAD_MAJOR = {
    "motorway": 10, "trunk": 10, "primary": 10, "secondary": 10,
    "motorway_link": 11, "trunk_link": 11, "primary_link": 12, "secondary_link": 12,
}
ROAD_MINOR = {
    "tertiary": 12, "tertiary_link": 12,
    "residential": 13, "unclassified": 13, "living_street": 13, "pedestrian": 13,
    "road": 13, "cycleway": 13, "service": 13,
    "track": 13, "path": 13, "bridleway": 13, "footway": 14, "steps": 14,
}
# Aparcamientos y accesos sin nombre: ruido que CoMaps tampoco dibuja de lejos.
MINOR_SERVICE = {"parking_aisle", "driveway", "drive-through", "emergency_access"}
RAILWAY = {"rail": 10, "light_rail": 10, "tram": 10, "narrow_gauge": 10, "subway": 12}
WATERWAY = {"river": 10, "canal": 10, "stream": 13, "ditch": 14, "drain": 14}
WATER = {("natural", "water"), ("landuse", "reservoir"), ("landuse", "basin"),
         ("waterway", "riverbank")}
# (clave, valor): zoom mínimo.
LANDCOVER = {
    ("leisure", "park"): 10, ("landuse", "forest"): 10, ("natural", "wood"): 10,
    ("landuse", "cemetery"): 11, ("leisure", "nature_reserve"): 10,
    ("landuse", "grass"): 11, ("landuse", "meadow"): 11, ("landuse", "village_green"): 11,
    ("leisure", "recreation_ground"): 11, ("natural", "scrub"): 11, ("natural", "heath"): 11,
    ("natural", "grassland"): 11,
    ("leisure", "garden"): 12, ("landuse", "allotments"): 12, ("landuse", "orchard"): 12,
    ("leisure", "pitch"): 13, ("leisure", "playground"): 13, ("leisure", "dog_park"): 13,
    ("leisure", "swimming_pool"): 13, ("leisure", "sports_centre"): 13,
    ("leisure", "stadium"): 12, ("leisure", "track"): 13,
}
# Superficies menores que esto (en grados², ~900 m²) no salen antes del 14.
SMALL_AREA = 1e-7
POI_KEYS = ("amenity", "shop", "tourism", "leisure", "historic", "office", "craft",
            "healthcare", "man_made", "railway", "public_transport")
# Por encima de esto (zoom MapLibre) no se guarda: CoMaps solo lo enseña a pie de calle.
POI_MAX_ZOOM = 18


def comaps_poi_zooms(comaps: Path) -> dict:
    """Zoom mínimo de cada clave=valor (y clave sola) con icono o nombre en CoMaps."""
    selector = re.compile(r"^(node|area)\|z(\d+)(?:-\d*)?((?:\[[^\]]+\])+)")
    zooms = {}
    for name in ("Icons.mapcss", "Basemap_label.mapcss"):
        for line in (comaps / "data/styles/default/include" / name).read_text().splitlines():
            m = selector.match(line.strip())
            if not m:
                continue
            conditions = re.findall(r"\[([^\]]+)\]", m.group(3))
            # Solo las reglas de un tipo (y, como mucho, "[name]"): las demás son casos raros.
            conditions = [c for c in conditions if c != "name"]
            if len(conditions) != 1 or "!" in conditions[0] or "?" in conditions[0]:
                continue
            key, _, value = conditions[0].partition("=")
            if key not in POI_KEYS:
                continue
            tag = (key, value or None)
            zoom = int(m.group(2)) - 1
            zooms[tag] = min(zoom, zooms.get(tag, 99))
    return zooms


def line_coords(way):
    return [[round(n.lon, 6), round(n.lat, 6)] for n in way.nodes if n.location.valid()]


def ring_area(ring):
    """Superficie aproximada (grados²) de un anillo, por la fórmula del zapato."""
    s = 0.0
    for (x1, y1), (x2, y2) in zip(ring, ring[1:]):
        s += x1 * y2 - x2 * y1
    return abs(s) / 2


def centre(rings):
    """Centro de la caja del anillo exterior mayor (suficiente para poner un nombre)."""
    ring = max(rings, key=ring_area)
    xs = [p[0] for p in ring]
    ys = [p[1] for p in ring]
    return [round((min(xs) + max(xs)) / 2, 6), round((min(ys) + max(ys)) / 2, 6)]


class Handler(osmium.SimpleHandler):

    def __init__(self, out, poi_zooms):
        super().__init__()
        self.out = out
        self.poi_zooms = poi_zooms
        self.places = []
        self.counts = {}

    def emit(self, layer, minzoom, geometry, props):
        props = {k: v for k, v in props.items() if v is not None}
        feature = {"type": "Feature", "tippecanoe": {"layer": layer, "minzoom": max(MIN_ZOOM, minzoom)},
                   "properties": props, "geometry": geometry}
        self.out.write(json.dumps(feature, ensure_ascii=False, separators=(",", ":")) + "\n")
        self.counts[layer] = self.counts.get(layer, 0) + 1

    def poi(self, tags, coords):
        name = tags.get("name")
        best = None
        for key in POI_KEYS:
            value = tags.get(key)
            if value is None:
                continue
            zoom = self.poi_zooms.get((key, value), self.poi_zooms.get((key, None)))
            if zoom is not None and (best is None or zoom < best[0]):
                best = (zoom, key, value)
        if best is None or best[0] > POI_MAX_ZOOM or not name:
            return False
        zoom, key, value = best
        self.emit("poi", min(zoom, MAX_ZOOM), {"type": "Point", "coordinates": coords},
                  {"name": name, "class": key, "subclass": value, "minzoom": zoom})
        return True

    def housenumber(self, tags, coords):
        number = tags.get("addr:housenumber")
        if number:
            self.emit("housenumber", MAX_ZOOM, {"type": "Point", "coordinates": coords},
                      {"housenumber": number})

    def node(self, n):
        tags = n.tags
        if not n.location.valid() or len(tags) == 0:
            return
        coords = [round(n.location.lon, 6), round(n.location.lat, 6)]
        place = tags.get("place")
        if place in ("city", "town", "village", "suburb", "quarter", "neighbourhood", "hamlet") and "name" in tags:
            props = {"name": tags["name"], "place": place}
            if "population" in tags:
                props["population"] = tags["population"]
            self.places.append({"type": "Feature", "properties": props,
                                "geometry": {"type": "Point", "coordinates": coords}})
            return
        if (tags.get("railway") == "station" or tags.get("amenity") == "bus_station") and "name" in tags \
                and tags.get("station") not in ("light_rail", "tram") and tags.get("railway") != "tram_stop":
            self.emit("transit", 11, {"type": "Point", "coordinates": coords},
                      {"name": tags["name"], "railway": tags.get("railway"), "amenity": tags.get("amenity")})
            return
        if not self.poi(tags, coords):
            self.housenumber(tags, coords)

    def way(self, w):
        tags = w.tags
        highway = tags.get("highway")
        bridge = "yes" if tags.get("bridge") not in (None, "no") else None
        tunnel = "yes" if tags.get("tunnel") not in (None, "no") or tags.get("covered") == "yes" else None
        if highway and tags.get("area") != "yes":
            if highway in ROAD_MAJOR:
                layer, zoom = "road_major", ROAD_MAJOR[highway]
            elif highway in ROAD_MINOR:
                layer, zoom = "road_minor", ROAD_MINOR[highway]
                if highway == "service" and tags.get("service") in MINOR_SERVICE:
                    zoom = 14
                if highway == "footway" and tags.get("footway") in ("sidewalk", "crossing"):
                    zoom = 14
            else:
                return
            coords = line_coords(w)
            if len(coords) >= 2:
                self.emit(layer, zoom, {"type": "LineString", "coordinates": coords},
                          {"name": tags.get("name"), "highway": highway, "ref": tags.get("ref"),
                           "bridge": bridge, "tunnel": tunnel})
            return
        railway = tags.get("railway")
        if railway in RAILWAY:
            zoom = RAILWAY[railway]
            if tags.get("service") in ("siding", "yard", "spur", "crossover"):
                zoom = 13
            coords = line_coords(w)
            if len(coords) >= 2:
                self.emit("railway", zoom, {"type": "LineString", "coordinates": coords},
                          {"railway": railway, "service": tags.get("service"),
                           "bridge": bridge, "tunnel": tunnel})
            return
        waterway = tags.get("waterway")
        if waterway in WATERWAY:
            coords = line_coords(w)
            if len(coords) >= 2:
                self.emit("waterway", WATERWAY[waterway], {"type": "LineString", "coordinates": coords},
                          {"name": tags.get("name"), "waterway": waterway, "tunnel": tunnel})

    def area(self, a):
        tags = a.tags
        rings = []
        try:
            for outer in a.outer_rings():
                polygon = [[[round(n.lon, 6), round(n.lat, 6)] for n in outer]]
                for inner in a.inner_rings(outer):
                    polygon.append([[round(n.lon, 6), round(n.lat, 6)] for n in inner])
                rings.append(polygon)
        except osmium.InvalidLocationError:
            return
        if not rings:
            return
        geometry = {"type": "MultiPolygon", "coordinates": rings}
        size = sum(ring_area(p[0]) for p in rings)
        small = size < SMALL_AREA
        outers = [p[0] for p in rings]

        if "building" in tags and tags["building"] != "no":
            self.emit("building", 15, geometry, {"building:levels": tags.get("building:levels")})
            if not self.poi(tags, centre(outers)):
                self.housenumber(tags, centre(outers))
            return
        for key, value in WATER:
            if tags.get(key) == value:
                self.emit("water", 14 if small else 10, geometry, {"name": tags.get("name")})
                return
        for key in ("leisure", "landuse", "natural"):
            zoom = LANDCOVER.get((key, tags.get(key)))
            if zoom is not None:
                self.emit("landcover", max(zoom, 14) if small else zoom, geometry,
                          {"name": tags.get("name"), key: tags[key]})
                break
        if tags.get("railway") == "station" and "name" in tags or tags.get("amenity") == "bus_station":
            self.emit("transit", 11, {"type": "Point", "coordinates": centre(outers)},
                      {"name": tags.get("name"), "railway": tags.get("railway"), "amenity": tags.get("amenity")})
        elif not a.from_way() or "highway" not in tags:
            self.poi(tags, centre(outers))


def run(command):
    print("  $", " ".join(command), flush=True)
    subprocess.run(command, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("pbf", type=Path)
    parser.add_argument("out_dir", type=Path)
    parser.add_argument("--comaps", type=Path, required=True, help="clon del repositorio de CoMaps")
    args = parser.parse_args()

    poi_zooms = comaps_poi_zooms(args.comaps)
    print(f"{len(poi_zooms)} tipos de lugar con zoom en CoMaps")

    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        area = tmp / "area.osm.pbf"
        run(["osmium", "extract", "--bbox", f"{WEST},{SOUTH},{EAST},{NORTH}", "--strategy", "smart",
             "--option", "types=multipolygon", "-o", str(area), str(args.pbf)])
        timestamp = subprocess.run(["osmium", "fileinfo", "-g", "header.option.timestamp", str(args.pbf)],
                                   capture_output=True, text=True).stdout.strip()

        features = tmp / "features.geojsonseq"
        with features.open("w", encoding="utf-8") as out:
            handler = Handler(out, poi_zooms)
            handler.apply_file(str(area), locations=True)
        for layer, count in sorted(handler.counts.items()):
            print(f"  {layer:12} {count:7}")

        tiles = tmp / "zaragoza.mbtiles"
        run(["tippecanoe", "-o", str(tiles), "--force", "--quiet",
             f"--minimum-zoom={MIN_ZOOM}", f"--maximum-zoom={MAX_ZOOM}",
             f"--clip-bounding-box={WEST},{SOUTH},{EAST},{NORTH}",
             "--no-feature-limit", "--no-tile-size-limit", "-r1",
             "--detect-shared-borders", "--read-parallel",
             "-n", "ZazaMoving", "-N", f"OpenStreetMap {timestamp}",
             "-A", "© colaboradores de OpenStreetMap (ODbL)",
             str(features)])
        # Sin rutas de la máquina en los metadatos.
        with sqlite3.connect(tiles) as db:
            db.execute("DELETE FROM metadata WHERE name IN ('generator_options', 'strategies')")
        db.close()
        with sqlite3.connect(tiles) as db:
            db.execute("VACUUM")
        db.close()

        args.out_dir.mkdir(parents=True, exist_ok=True)
        target = args.out_dir / "zaragoza.mbtiles"
        target.write_bytes(tiles.read_bytes())

    handler.places.sort(key=lambda f: (f["properties"]["place"], f["properties"]["name"]))
    places = {"type": "FeatureCollection", "features": handler.places}
    (args.out_dir / "places.geojson").write_text(
        json.dumps(places, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(f"{target}: {target.stat().st_size / 1e6:.1f} MB, {len(handler.places)} nombres de barrios y núcleos")


if __name__ == "__main__":
    sys.exit(main())
