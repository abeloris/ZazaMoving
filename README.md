# ZazaMoving

Bizi, bus y tranvía de Zaragoza en una app libre, sin publicidad y sin
rastreadores.

- Mapa con estaciones Bizi, postes de bus y paradas del tranvía, con carriles bici.
- Tiempos en directo, bicis y anclajes libres.
- Avisos de desvíos del bus e incidencias del tranvía.
- Cómo llegar a pie, en transporte público y en Bizi.
- Favoritos y ubicaciones guardadas, que se importan y exportan (GPX, KML o KMZ; p. ej. de CoMaps).

## Instalar

Descarga `ZazaMoving-<versión>.apk` de la última
[release](../../releases/latest). Funciona en Android 8 o posterior.
Después, la app avisa de cada versión nueva (lo mira en las releases de
GitHub una vez al día; se puede desactivar en Ajustes) y la instala con un toque.

## Privacidad

Sin cuentas, sin anuncios, sin analíticas y sin servicios de Google. Tu
ubicación y tus favoritos no salen del móvil. Solo al buscar una dirección o
calcular una ruta se envía esa búsqueda a [Photon](https://photon.komoot.io) o
a [Transitous](https://transitous.org).

## Compilar

Hace falta JDK 17 o posterior y el Android SDK (`platforms;android-37`).

```bash
./gradlew test              # tests
./gradlew assembleDebug     # APK de pruebas
./gradlew assembleRelease   # APK de publicación (sin firmar)
```

## Cómo está hecha

- `core/`: Kotlin puro, sin Android y con tests. Lectores de cada fuente
  (`zaragoza/`), planificador de bus (`bus/`), rutas en bici y a pie en el móvil
  (`bike/`, `streets/`), seguimiento del viaje (`navigation/`) y ubicaciones (`places/`).
- `app/`: la app Android. `data/` pide y guarda los datos, `ui/` son las
  pantallas (vistas XML) y `navigation/` la notificación mientras se navega.
- `tools/`: scripts que generan lo que va en `assets/` (red de bus, grafo de
  calles, nombres de barrios) a partir del GTFS y de OpenStreetMap.

Cada dato tiene una fuente principal y, si existe, una de respaldo: Bizi (GBFS →
portal municipal), bus (Avanza → portal municipal) y tranvía (portal municipal →
horario de Transitous). Si algo falla, la app dice qué y sigue con lo demás.

## Créditos

- Basada en [Roue Libre](https://github.com/mgdx/RoueLibre) de mgdx (GPLv3):
  arquitectura, estilo del mapa y teselas de
  [RoueLibre-data](https://github.com/mgdx/RoueLibre-data).
- Datos de transporte: datos abiertos del Ayuntamiento de Zaragoza y Avanza.
- Mapa y calles: © [colaboradores de OpenStreetMap](https://www.openstreetmap.org/copyright) (ODbL).
- Rutas en bici: modelo adaptado de [CoMaps](https://codeberg.org/comaps/comaps)
  (Apache 2.0, ver `app/src/main/assets/licences/NOTICE-CoMaps.txt`).
- Fuentes Atkinson Hyperlegible y Bricolage Grotesque (SIL OFL 1.1) e iconos de
  [Material Icons](https://github.com/google/material-design-icons) (Apache 2.0).

Gran parte del código se ha escrito con ayuda de
[Claude Code](https://claude.com/claude-code), con las decisiones y revisiones
de quien mantiene el proyecto.

## Licencia

[GPL-3.0-or-later](LICENSE): puedes usarla, modificarla y compartirla, pero si
distribuyes una versión tiene que ser con su código y bajo la misma licencia.
