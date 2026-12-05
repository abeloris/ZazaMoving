#!/usr/bin/env python3
"""Genera la red de calles que usa la app para las rutas a pie y en bici.

Lee un extracto de OpenStreetMap (.osm.pbf, p. ej. el de Aragón de Geofabrik)
y escribe app/src/main/assets/streets/graph.bin con las vías por las que se
puede ir andando o en bici dentro de la zona del mapa de la app.

Las etiquetas de OSM se interpretan igual que el generador de CoMaps / Organic
Maps (generator/osm2type.cpp): qué es carril bici, qué calle tiene carril
pintado (cycleway=lane…), firme bueno o malo, sentidos únicos y sus
excepciones para bicis. El fichero sólo guarda esos atributos ya
normalizados; el coste de cada vía (las "velocidades de preferencia" del
modelo de bici de CoMaps) lo pone la app (core/bike/BikeModel.kt). Así se
puede ajustar el modelo sin regenerar los datos, y actualizar los datos sin
tocar el código.

Uso:
    pip install osmium
    curl -LO https://download.geofabrik.de/europe/spain/aragon-latest.osm.pbf
    python3 tools/street_graph.py aragon-latest.osm.pbf app/src/main/assets/streets/graph.bin

Formato (little-endian), versión 2:
    "ZMBG", u16 versión
    i64 segundos (UTC) de los datos de OSM, cadena: fuente y licencia
    u8 nº de tipos de vía, y sus nombres (cadenas): el índice es el código
    u32 nº de nodos; i32 lat·1e6 de todos; i32 lon·1e6 de todos
    u32 nº de vías; por vía: u8 tipo, u8 marcas, u8 firme,
        varint nº de nodos, y los nodos como diferencias zigzag-varint
    cadena = u16 longitud + UTF-8

Marcas: 1 bici sí (bicycle=yes/designated o carril bici en la calzada),
2 sin carril bici (cycleway=no), 4 sentido único (en el orden de los nodos),
8 bici en los dos sentidos (oneway:bicycle=no…), 16 sentido único también
para bici, 32 acceso privado, 64 sin bici (bicycle=no), 128 sin peatones
(foot=no).
Firme: 0 desconocido, 1 asfaltado bueno, 2 asfaltado malo, 3 tierra buena,
4 tierra mala.

Datos © colaboradores de OpenStreetMap, licencia ODbL.
"""

import argparse
import struct
import sys

import osmium

# Zona del mapa de la app (MapStyleLoader.TILES_AREA), con un margen.
SOUTH, WEST, NORTH, EAST = 41.575, -1.005, 41.721, -0.780

# Tipos de vía del modelo de bici de CoMaps (routing_common/bicycle_model.cpp).
# El orden es el código en el fichero; la app los lee por nombre.
HIGHWAYS = [
    "trunk", "trunk_link", "primary", "primary_link", "secondary", "secondary_link",
    "tertiary", "tertiary_link", "unclassified", "residential", "service", "road",
    "track", "path", "bridleway", "cycleway", "living_street", "steps",
    "pedestrian", "footway", "pier",
]
CODE = {name: i for i, name in enumerate(HIGHWAYS)}

YES_BICYCLE, NO_CYCLEWAY, ONEWAY, BIDIR_BICYCLE, ONEDIR_BICYCLE, PRIVATE = 1, 2, 4, 8, 16, 32
NO_BICYCLE, NO_FOOT = 64, 128
SURFACES = {"": 0, "paved_good": 1, "paved_bad": 2, "unpaved_good": 3, "unpaved_bad": 4}


# --- Valores de las etiquetas, como TagProcessor de osm2type.cpp ---

def is_negative(v):
    return v in ("no", "none", "false")


def is_negative_routing(v):
    return v in ("use_sidepath", "separate") or is_negative(v)


def is_positive_routing(v):
    return v not in ("unknown", "dismount", "private") and not is_negative_routing(v)


# --- Firme y tipo de camino: DetermineSurfaceAndHighwayType ---

PAVED = {"asphalt", "cobblestone", "chipseal", "concrete", "grass_paver", "stone", "metal", "paved",
         "paving_stones", "sett", "brick", "bricks", "unhewn_cobblestone", "wood"}
BAD = {"cobblestone", "dirt", "earth", "soil", "grass", "gravel", "ground", "metal", "mud", "rock", "stone",
       "unpaved", "pebblestone", "sand", "sett", "brick", "bricks", "snow", "stepping_stones",
       "unhewn_cobblestone", "grass_paver", "wood", "woodchips"}
VERY_BAD = {"dirt", "earth", "soil", "grass", "ground", "mud", "rock", "sand", "snow", "stepping_stones",
            "woodchips", "laterite"}
VERY_BAD_SMOOTHNESS = {"very_bad", "horrible", "very_horrible", "impassable", "robust_wheels",
                       "high_clearance", "off_road_wheels", "rough"}
MID_SMOOTHNESS = {"unknown", "intermediate"}
GOOD_PATH_SMOOTHNESS = {"excellent", "good", "very_good", "intermediate"}


def has(values, v):
    """Como Has() de CoMaps: vale también "concrete:plates" o "sand/dirt"."""
    for sep in ";:/":
        v = v.replace(sep, ";")
    return any(part in values for part in v.split(";") if part)


def surface_and_highways(tags):
    """Devuelve (firme, [tipos de vía]) aplicando las conversiones de CoMaps
    entre footway, path y cycleway (un carril segregado es cycleway + footway)."""
    surface = tags.get("surface", "")
    smoothness = tags.get("smoothness", "")
    track_grade = tags.get("tracktype", "")
    highway = tags.get("highway", "")
    try:
        surface_grade = float(tags.get("surface:grade", "2"))
    except ValueError:
        surface_grade = 2
    if tags.get("4wd_only") in ("yes", "recommended"):
        return "unpaved_bad", [highway], {}

    highways = [highway]
    extra = {}  # etiquetas añadidas por la conversión (bicycle=designated)

    if highway in ("footway", "path", "cycleway"):
        has_quality = bool(smoothness) or bool(track_grade)
        is_good = (not smoothness or has(GOOD_PATH_SMOOTHNESS, smoothness)) and \
                  (not track_grade or track_grade in ("grade1", "grade2"))
        is_med = smoothness == "intermediate" or track_grade == "grade2"
        trail = any(k in tags for k in ("sac_scale", "trail_visibility", "ford")) or tags.get("informal") == "yes"
        urban = "footway" in tags or "segregated" in tags or ("lit" in tags and tags.get("lit") != "no")
        formed = bool(surface) and has(PAVED, surface)
        if surface in ("compacted", "fine_gravel") and is_good:
            formed = True
        if surface in ("gravel", "pebblestone") and is_good and (urban or (has_quality and not trail)):
            formed = True

        def convert_path_or_footway(to_path, current):
            target = "path" if to_path else "footway"
            if surface:
                if (not formed) if to_path else formed:
                    return target
            elif has_quality and not is_med:
                if (not is_good) if to_path else is_good:
                    return target
            elif (trail and not urban) if to_path else (not trail and urban):
                return target
            return current

        if highway == "cycleway":
            if tags.get("segregated") == "yes" or tags.get("sidewalk") in ("right", "left", "both"):
                highways = ["cycleway", "footway"]
            elif tags.get("foot") in ("designated", "yes"):
                # Compartido con peatones sin separar: acera-bici.
                extra["bicycle"] = "designated"
                highways = [convert_path_or_footway(True, "footway")]
        elif highway == "path":
            if tags.get("segregated") == "yes":
                highways = ["cycleway", "footway"]
            elif tags.get("foot") == "no" and tags.get("bicycle") == "designated":
                highways = ["cycleway"]
            elif tags.get("foot") != "no":
                highways = [convert_path_or_footway(False, "path")]
        else:
            highways = [convert_path_or_footway(True, "footway")]

    psurface = ""
    if highways[0] and (surface or smoothness):
        is_good, is_paved = True, True
        if not surface:
            if smoothness in VERY_BAD_SMOOTHNESS:
                return "unpaved_bad", highways, extra
            if highways[0] == "track" and track_grade != "grade1":
                is_paved = False
        else:
            is_paved = has(PAVED, surface)
        if smoothness:
            if smoothness in MID_SMOOTHNESS:
                is_good = (not has(BAD, surface)) if not is_paved else False
            else:
                is_good = smoothness != "bad" and smoothness not in VERY_BAD_SMOOTHNESS
        elif surface_grade < 2:
            is_good = False
        elif surface and surface_grade < 3:
            is_good = (not has(BAD, surface)) if is_paved else (not has(VERY_BAD, surface))
        psurface = ("paved_" if is_paved else "unpaved_") + ("good" if is_good else "bad")
    return psurface, highways, extra


def flags_of(tags, highway):
    """Marcas de bici de una vía, como el bloque "highway" de osm2type.cpp."""
    flags = 0
    bicycle_flag = cycleway_flag = 0
    oneway, no_oneway, reversed_ = False, False, False
    v = tags.get("oneway")
    if v in ("yes", "1"):
        oneway = True
    elif v == "-1":
        oneway, reversed_ = True, True
    elif v is not None and is_negative(v):
        no_oneway = True
    if tags.get("junction") in ("circular", "roundabout"):
        oneway = True
    if tags.get("motor_vehicle:backward") == "no" or tags.get("vehicle:backward") == "no":
        oneway = True
    if tags.get("motor_vehicle:forward") == "no" or tags.get("vehicle:forward") == "no":
        oneway, reversed_ = True, True
    if tags.get("motor_vehicle:backward") == "no" or tags.get("motor_vehicle:forward") == "no":
        flags |= BIDIR_BICYCLE
    if tags.get("access") == "private" or (tags.get("access") is not None and is_negative(tags["access"])):
        flags |= PRIVATE

    def tri(value):
        if value is None:
            return 0
        if is_negative_routing(value):
            return -1
        return 1 if is_positive_routing(value) else 0

    for key in ("bicycle", "bicycle_road", "cyclestreet"):
        t = tri(tags.get(key))
        if key != "bicycle" and t < 0:
            t = 0  # bicycle_road/cyclestreet sólo cuentan en positivo
        if t:
            bicycle_flag = t
    for key in ("cycleway", "cycleway:both", "cycleway:left", "cycleway:right"):
        t = tri(tags.get(key))
        if key in ("cycleway:left", "cycleway:right") and t < 0:
            t = 0  # CoMaps no trata left/right = no
        if t:
            cycleway_flag = t if cycleway_flag <= 0 else cycleway_flag
    ob = tags.get("oneway:bicycle")
    if ob is not None:
        flags |= BIDIR_BICYCLE if is_negative(ob) else ONEDIR_BICYCLE
    if tags.get("cycleway") == "opposite":
        flags |= BIDIR_BICYCLE

    designated = highway == "cycleway"
    if bicycle_flag == 1 and not designated:
        flags |= YES_BICYCLE
    elif bicycle_flag == -1:
        flags |= NO_BICYCLE  # se queda para ir andando
    elif cycleway_flag == 1 and not designated:
        flags |= YES_BICYCLE
    elif cycleway_flag == -1:
        flags |= NO_CYCLEWAY
    if oneway and not no_oneway:
        flags |= ONEWAY
    return flags, reversed_


class Collector(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.ways = []  # (tipo, marcas, firme, [(lat, lon, id)])

    def way(self, w):
        tags = {t.k: t.v for t in w.tags}
        highway = tags.get("highway")
        if tags.get("man_made") == "pier" and not highway:
            highway = "pier"
        if highway not in CODE:
            return
        if tags.get("area") == "yes" and highway in ("pedestrian", "footway"):
            return  # plazas dibujadas como área: no son una línea que seguir
        psurface, highways, extra = surface_and_highways(tags)
        tags.update(extra)
        hw = next((h for h in highways if h in CODE), None)
        if hw is None:
            return
        flags, reversed_ = flags_of(tags, hw)
        foot = tags.get("foot")
        if foot is not None and is_negative_routing(foot):
            flags |= NO_FOOT
        if flags & NO_BICYCLE and flags & NO_FOOT:
            return
        try:
            nodes = [(n.lat, n.lon, n.ref) for n in w.nodes]
        except osmium.InvalidLocationError:
            return
        if len(nodes) < 2 or not any(SOUTH <= lat <= NORTH and WEST <= lon <= EAST for lat, lon, _ in nodes):
            return
        if reversed_:
            nodes.reverse()
        self.ways.append((CODE[hw], flags, SURFACES[psurface], nodes))


def varint(value):
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def zigzag(value):
    return (value << 1) ^ (value >> 63)


def string(text):
    data = text.encode("utf-8")
    return struct.pack("<H", len(data)) + data


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("pbf")
    parser.add_argument("output")
    args = parser.parse_args()

    reader = osmium.io.Reader(args.pbf, osmium.osm.osm_entity_bits.NOTHING)
    header = reader.header()
    stamp = header.get("osmosis_replication_timestamp") or header.get("timestamp") or ""
    reader.close()

    collector = Collector()
    collector.apply_file(args.pbf, locations=True)

    index = {}
    lats, lons = [], []
    for _, _, _, nodes in collector.ways:
        for lat, lon, ref in nodes:
            if ref not in index:
                index[ref] = len(lats)
                lats.append(round(lat * 1e6))
                lons.append(round(lon * 1e6))

    import datetime
    try:
        seconds = int(datetime.datetime.fromisoformat(stamp.replace("Z", "+00:00")).timestamp())
    except ValueError:
        seconds = int(datetime.datetime.now(datetime.timezone.utc).timestamp())

    out = bytearray(b"ZMBG")
    out += struct.pack("<H", 2)
    out += struct.pack("<q", seconds)
    out += string(f"OpenStreetMap {stamp} · © colaboradores de OpenStreetMap, ODbL")
    out += struct.pack("<B", len(HIGHWAYS))
    for name in HIGHWAYS:
        out += string(name)
    out += struct.pack("<I", len(lats))
    out += struct.pack(f"<{len(lats)}i", *lats)
    out += struct.pack(f"<{len(lons)}i", *lons)
    out += struct.pack("<I", len(collector.ways))
    for hw, flags, surface, nodes in collector.ways:
        out += struct.pack("<BBB", hw, flags, surface)
        out += varint(len(nodes))
        previous = 0
        for _, _, ref in nodes:
            i = index[ref]
            out += varint(zigzag(i - previous))
            previous = i
    with open(args.output, "wb") as f:
        f.write(out)

    counts = {}
    for hw, flags, _, nodes in collector.ways:
        counts[HIGHWAYS[hw]] = counts.get(HIGHWAYS[hw], 0) + 1
    lanes = sum(1 for _, flags, _, _ in collector.ways if flags & YES_BICYCLE)
    print(f"{len(collector.ways)} vías, {len(lats)} nodos, {len(out) / 1e6:.2f} MB; datos de {stamp}", file=sys.stderr)
    print(f"  con bici marcada (carril en calzada, bicycle=yes…): {lanes}", file=sys.stderr)
    print("  " + ", ".join(f"{k} {v}" for k, v in sorted(counts.items(), key=lambda kv: -kv[1])), file=sys.stderr)


if __name__ == "__main__":
    main()
