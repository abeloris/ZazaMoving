#!/usr/bin/env python3
"""Saca los nombres de barrios y núcleos de las teselas a un GeoJSON aparte.

Al generar las teselas, tippecanoe descarta puntos en los zooms bajos para
aligerarlas, y la capa "place" se quedó casi vacía de lejos: en el zoom 13
sólo venían 9 de los 33 barrios. Este script lee todos los puntos de "place"
del zoom más detallado y los escribe en un GeoJSON pequeño que el estilo usa
como fuente propia ("places"), así los barrios están a cualquier zoom.

Sin dependencias: lee el MBTiles con sqlite3 y decodifica las teselas a mano.

Uso:
    python3 tools/place_labels.py app/src/main/assets/map/zaragoza.mbtiles \
        app/src/main/assets/map/places.geojson

Volver a ejecutarlo cada vez que se cambien las teselas.
"""

import gzip
import json
import math
import sqlite3
import sys


def varint(b, i):
    result = shift = 0
    while True:
        x = b[i]
        i += 1
        result |= (x & 0x7F) << shift
        shift += 7
        if x < 0x80:
            return result, i


def fields(b):
    """Campos (número, valor) de un mensaje protobuf."""
    i = 0
    while i < len(b):
        key, i = varint(b, i)
        number, wire = key >> 3, key & 7
        if wire == 0:
            value, i = varint(b, i)
        elif wire == 2:
            n, i = varint(b, i)
            value = b[i:i + n]
            i += n
        elif wire == 1:
            value = b[i:i + 8]
            i += 8
        elif wire == 5:
            value = b[i:i + 4]
            i += 4
        else:
            raise ValueError(f"tipo protobuf {wire} no soportado")
        yield number, value


def packed(b):
    out, i = [], 0
    while i < len(b):
        x, i = varint(b, i)
        out.append(x)
    return out


def tile_value(b):
    for number, value in fields(b):
        if number == 1:
            return value.decode()
        return value
    return None


def zigzag(n):
    return (n >> 1) ^ -(n & 1)


def places_in_tile(data, column, row_xyz, zoom):
    """Puntos de la capa "place" de una tesela, con su posición en grados."""
    for number, layer in fields(data):
        if number != 3:
            continue
        name, keys, values, features, extent = None, [], [], [], 4096
        for n, v in fields(layer):
            if n == 1:
                name = v.decode()
            elif n == 2:
                features.append(v)
            elif n == 3:
                keys.append(v.decode())
            elif n == 4:
                values.append(tile_value(v))
            elif n == 5:
                extent = v
        if name != "place":
            continue
        for feature in features:
            tags, geometry = {}, []
            for n, v in fields(feature):
                if n == 2:
                    ids = packed(v)
                    for a in range(0, len(ids), 2):
                        tags[keys[ids[a]]] = values[ids[a + 1]]
                elif n == 4:
                    geometry = packed(v)
            if not geometry or geometry[0] & 7 != 1:
                continue
            x, y = zigzag(geometry[1]), zigzag(geometry[2])
            # Los puntos del margen pertenecen a la tesela vecina: se cuentan allí.
            if not (0 <= x < extent and 0 <= y < extent):
                continue
            tiles = 1 << zoom
            lon = (column + x / extent) / tiles * 360 - 180
            lat = math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * (row_xyz + y / extent) / tiles))))
            yield tags, round(lon, 6), round(lat, 6)


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    source, target = sys.argv[1], sys.argv[2]
    db = sqlite3.connect(f"file:{source}?mode=ro", uri=True)
    zoom = db.execute("select max(zoom_level) from tiles").fetchone()[0]
    found = {}
    for column, row, data in db.execute(
        "select tile_column, tile_row, tile_data from tiles where zoom_level = ?", (zoom,)
    ):
        if data[:2] == b"\x1f\x8b":
            data = gzip.decompress(data)
        row_xyz = (1 << zoom) - 1 - row  # MBTiles numera las filas desde el sur
        for tags, lon, lat in places_in_tile(data, column, row_xyz, zoom):
            if tags.get("name") and tags.get("place"):
                found[(tags["place"], tags["name"])] = (lon, lat, tags)
    features = []
    for (place, name), (lon, lat, tags) in sorted(found.items()):
        properties = {"name": name, "place": place}
        if tags.get("population"):
            properties["population"] = tags["population"]
        features.append({
            "type": "Feature",
            "properties": properties,
            "geometry": {"type": "Point", "coordinates": [lon, lat]},
        })
    with open(target, "w", encoding="utf-8") as out:
        json.dump({"type": "FeatureCollection", "features": features}, out, ensure_ascii=False, separators=(",", ":"))
    counts = {}
    for f in features:
        counts[f["properties"]["place"]] = counts.get(f["properties"]["place"], 0) + 1
    print(f"{len(features)} lugares del zoom {zoom}: {counts}")


if __name__ == "__main__":
    main()
