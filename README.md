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

## Privacidad

Sin cuentas, sin anuncios, sin analíticas y sin servicios de Google. Tu
ubicación y tus favoritos no salen del móvil. Solo al buscar una dirección o
calcular una ruta se envía esa búsqueda a [Photon](https://photon.komoot.io) o
a [Transitous](https://transitous.org).

## Compilar

Hace falta JDK 21 y el Android SDK (`platforms;android-37`).

```bash
./gradlew :core:test        # tests
./gradlew assembleDebug     # APK de pruebas
./gradlew assembleRelease   # APK de publicación (sin firmar)
```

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
