#!/usr/bin/env python3
"""Genera la red de autobús urbano que usa el planificador propio de la app.

Lee el GTFS de Avanza Zaragoza (Punto de Acceso Nacional, transportes.gob.es)
descomprimido en un directorio y escribe un JSON compacto con, para cada
recorrido distinto de cada línea:

- los postes en orden (número de poste, el de la marquesina: "719");
- los segundos desde la cabecera hasta cada poste (mediana de las expediciones);
- el trazado (polilínea de Google, precisión 5) y en qué punto de él está cada poste;
- la frecuencia por hora (minutos entre buses) en laborable, sábado y domingo.

No guarda horarios exactos: la app combina esta red con los tiempos de llegada
en directo de cada poste. Así sigue sirviendo aunque el GTFS haya caducado,
mientras Avanza no cambie los recorridos.

Uso:
    python3 tools/bus_network.py DIRECTORIO_GTFS app/src/main/assets/bus/network.json \
        [--weekday AAAAMMDD] [--saturday AAAAMMDD] [--sunday AAAAMMDD]

Las fechas de muestra deben caer dentro de la vigencia del GTFS y ser días
normales (no festivos). Si no se dan, se eligen solas: el martes, sábado y
domingo con más expediciones de la vigencia.
"""

import argparse
import csv
import datetime
import json
import math
import os
import statistics
import sys
from collections import defaultdict

TRAM_ROUTE_TYPES = {"0", "900"}


def read(directory, name):
    with open(os.path.join(directory, name), encoding="utf-8-sig", newline="") as f:
        yield from csv.DictReader(f)


def seconds(text):
    h, m, s = (int(x) for x in text.strip().split(":"))
    return h * 3600 + m * 60 + s


def poste(stop_code):
    """'PA00719' -> '719'."""
    digits = stop_code.strip().lstrip("PA")
    return str(int(digits)) if digits.isdigit() else None


def encode_polyline(points, precision=5):
    factor = 10 ** precision
    out = []
    prev_lat = prev_lon = 0
    for lat, lon in points:
        ilat, ilon = round(lat * factor), round(lon * factor)
        for delta in (ilat - prev_lat, ilon - prev_lon):
            value = ~(delta << 1) if delta < 0 else delta << 1
            while value >= 0x20:
                out.append(chr((0x20 | (value & 0x1F)) + 63))
                value >>= 5
            out.append(chr(value + 63))
        prev_lat, prev_lon = ilat, ilon
    return "".join(out)


def distance2(a, b):
    """Distancia al cuadrado en metros aproximados (suficiente para comparar)."""
    dy = (a[0] - b[0]) * 111_320
    dx = (a[1] - b[1]) * 111_320 * math.cos(math.radians(a[0]))
    return dx * dx + dy * dy


def simplify(points, tolerance=4.0):
    """Douglas-Peucker en metros; devuelve los índices que se quedan."""
    if len(points) < 3:
        return list(range(len(points)))
    keep = {0, len(points) - 1}
    stack = [(0, len(points) - 1)]
    tol2 = tolerance * tolerance
    while stack:
        first, last = stack.pop()
        a, b = points[first], points[last]
        best, best_d = None, tol2
        for i in range(first + 1, last):
            d = segment_distance2(points[i], a, b)
            if d > best_d:
                best, best_d = i, d
        if best is not None:
            keep.add(best)
            stack += [(first, best), (best, last)]
    return sorted(keep)


def segment_distance2(p, a, b):
    cos = math.cos(math.radians(p[0]))
    px, py = p[1] * cos, p[0]
    ax, ay = a[1] * cos, a[0]
    bx, by = b[1] * cos, b[0]
    vx, vy = bx - ax, by - ay
    length = vx * vx + vy * vy
    t = 0.0 if length == 0 else max(0.0, min(1.0, ((px - ax) * vx + (py - ay) * vy) / length))
    dx, dy = (px - ax - t * vx) * 111_320, (py - ay - t * vy) * 111_320
    return dx * dx + dy * dy


def cut_points(shape, stop_positions):
    """Índice del trazado más cercano a cada poste, siempre hacia delante."""
    cuts = []
    start = 0
    for position in stop_positions:
        # Mira hacia delante una ventana amplia: el bus puede pasar dos veces cerca.
        window = range(start, len(shape))
        best = min(window, key=lambda i: distance2(shape[i], position)) if window else len(shape) - 1
        cuts.append(best)
        start = best
    return cuts


def service_days(directory):
    days = defaultdict(set)
    if os.path.exists(os.path.join(directory, "calendar.txt")):
        names = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]
        for row in read(directory, "calendar.txt"):
            day = datetime.date.fromisoformat(fmt(row["start_date"]))
            end = datetime.date.fromisoformat(fmt(row["end_date"]))
            while day <= end:
                if row[names[day.weekday()]] == "1":
                    days[day].add(row["service_id"])
                day += datetime.timedelta(days=1)
    if os.path.exists(os.path.join(directory, "calendar_dates.txt")):
        for row in read(directory, "calendar_dates.txt"):
            day = datetime.date.fromisoformat(fmt(row["date"]))
            if row["exception_type"] == "1":
                days[day].add(row["service_id"])
            else:
                days[day].discard(row["service_id"])
    return days


def fmt(yyyymmdd):
    return f"{yyyymmdd[:4]}-{yyyymmdd[4:6]}-{yyyymmdd[6:]}"


def pick_day(days, trips_per_service, weekday, given):
    if given:
        return datetime.date.fromisoformat(fmt(given))
    candidates = [d for d in days if d.weekday() == weekday]
    if not candidates:
        sys.exit(f"no hay días de la semana {weekday} en el GTFS")
    return max(candidates, key=lambda d: (sum(trips_per_service[s] for s in days[d]), d))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("gtfs")
    parser.add_argument("output")
    parser.add_argument("--weekday")
    parser.add_argument("--saturday")
    parser.add_argument("--sunday")
    args = parser.parse_args()
    d = args.gtfs

    routes = {r["route_id"]: r for r in read(d, "routes.txt") if r["route_type"] not in TRAM_ROUTE_TYPES}
    stops = {}
    for s in read(d, "stops.txt"):
        number = poste(s["stop_code"]) if s.get("stop_code") else None
        if number:
            stops[s["stop_id"]] = (number, float(s["stop_lat"]), float(s["stop_lon"]), s["stop_name"].strip())

    trips = {t["trip_id"]: t for t in read(d, "trips.txt") if t["route_id"] in routes}
    trips_per_service = defaultdict(int)
    for t in trips.values():
        trips_per_service[t["service_id"]] += 1

    days = service_days(d)
    samples = {
        "wd": pick_day(days, trips_per_service, 1, args.weekday),
        "sa": pick_day(days, trips_per_service, 5, args.saturday),
        "su": pick_day(days, trips_per_service, 6, args.sunday),
    }
    print("días de muestra:", {k: v.isoformat() for k, v in samples.items()}, file=sys.stderr)

    calls = defaultdict(list)
    for row in read(d, "stop_times.txt"):
        if row["trip_id"] in trips and row["stop_id"] in stops:
            calls[row["trip_id"]].append((int(row["stop_sequence"]), row["stop_id"], seconds(row["departure_time"] or row["arrival_time"])))

    shapes = defaultdict(list)
    if os.path.exists(os.path.join(d, "shapes.txt")):
        for row in read(d, "shapes.txt"):
            shapes[row["shape_id"]].append((int(row["shape_pt_sequence"]), float(row["shape_pt_lat"]), float(row["shape_pt_lon"])))

    patterns = {}
    for trip_id, trip_calls in calls.items():
        trip_calls.sort()
        trip = trips[trip_id]
        key = (trip["route_id"], tuple(c[1] for c in trip_calls))
        p = patterns.setdefault(key, {"trips": [], "headsigns": defaultdict(int), "shape": trip.get("shape_id")})
        start = trip_calls[0][2]
        p["trips"].append((trip["service_id"], start, [c[2] - start for c in trip_calls]))
        p["headsigns"][trip.get("trip_headsign", "").strip()] += 1

    out_patterns = []
    used_stops = set()
    for (route_id, stop_ids), p in sorted(patterns.items(), key=lambda kv: (routes[kv[0][0]]["route_short_name"], kv[0][1])):
        if len(stop_ids) < 2:
            continue
        headway = {}
        sampled = 0
        for label, day in samples.items():
            services = days.get(day, set())
            per_hour = [0] * 28
            for service_id, start, _ in p["trips"]:
                if service_id in services:
                    per_hour[min(start // 3600, 27)] += 1
                    sampled += 1
            headway[label] = [round(60 / n) if n else 0 for n in per_hour]
        if sampled == 0:
            continue  # recorrido que no circula en ningún día de muestra
        offsets = [round(statistics.median(t[2][i] for t in p["trips"])) for i in range(len(stop_ids))]
        positions = [(stops[s][1], stops[s][2]) for s in stop_ids]
        shape = [(lat, lon) for _, lat, lon in sorted(shapes.get(p["shape"], []))] or positions
        cuts = cut_points(shape, positions)
        keep = sorted(set(simplify(shape)) | set(cuts))
        index = {old: new for new, old in enumerate(keep)}
        route = routes[route_id]
        headsign = max(p["headsigns"].items(), key=lambda kv: kv[1])[0] or route["route_long_name"]
        out_patterns.append({
            "line": route["route_short_name"].strip(),
            "color": route.get("route_color", "").strip(),
            "headsign": headsign,
            "stops": [stops[s][0] for s in stop_ids],
            "times": offsets,
            "shape": encode_polyline([shape[i] for i in keep]),
            "cuts": [index[c] for c in cuts],
            "headway": headway,
        })
        used_stops.update(stop_ids)

    feed = next(read(d, "feed_info.txt"), {}) if os.path.exists(os.path.join(d, "feed_info.txt")) else {}
    network = {
        "source": "Avanza Zaragoza S.A.U. — Punto de Acceso Nacional (nap.transportes.gob.es)",
        "version": feed.get("feed_version", ""),
        "validUntil": feed.get("feed_end_date", ""),
        "samples": {k: v.isoformat() for k, v in samples.items()},
        "stops": {stops[s][0]: [round(stops[s][1], 6), round(stops[s][2], 6), stops[s][3]] for s in sorted(used_stops)},
        "patterns": out_patterns,
    }
    os.makedirs(os.path.dirname(os.path.abspath(args.output)), exist_ok=True)
    with open(args.output, "w", encoding="utf-8") as f:
        json.dump(network, f, ensure_ascii=False, separators=(",", ":"))
    print(f"{len(out_patterns)} recorridos, {len(network['stops'])} postes -> {args.output}", file=sys.stderr)


if __name__ == "__main__":
    main()
