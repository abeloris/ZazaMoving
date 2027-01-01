"""Genera las paletas Material 3 (claro y oscuro) de cada color de ZazaMoving.

Salidas: overlays de tema en XML (vistas antiguas) y, si se da la tercera ruta,
los ColorScheme de Compose (core/designsystem/.../theme/Palettes.kt).

Aproxima HCT con CIELAB LCh: el "tono" de Material es L*, así que para cada
rol se fija L* y se mantiene el tono (h) de la semilla, reduciendo el croma
hasta que el color cabe en sRGB. Sólo biblioteca estándar.
"""
import math
import sys

SEEDS = {
    "Red": "#C8102E",
    "Green": "#0F6E56",
    "Blue": "#1565C0",
    "Purple": "#6A1B9A",
    "Orange": "#E65100",
    "Teal": "#00838F",
    "Pink": "#AD1457",
}

def srgb_to_linear(c):
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4

def linear_to_srgb(c):
    return 12.92 * c if c <= 0.0031308 else 1.055 * c ** (1 / 2.4) - 0.055

XN, YN, ZN = 0.95047, 1.0, 1.08883

def hex_to_lch(hx):
    r, g, b = (srgb_to_linear(int(hx[i:i + 2], 16) / 255) for i in (1, 3, 5))
    x = 0.4124 * r + 0.3576 * g + 0.1805 * b
    y = 0.2126 * r + 0.7152 * g + 0.0722 * b
    z = 0.0193 * r + 0.1192 * g + 0.9505 * b
    f = lambda t: t ** (1 / 3) if t > 216 / 24389 else (24389 / 27 * t + 16) / 116
    fx, fy, fz = f(x / XN), f(y / YN), f(z / ZN)
    L, a, bb = 116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz)
    return L, math.hypot(a, bb), math.atan2(bb, a)

def lch_to_rgb(L, C, h):
    a, bb = C * math.cos(h), C * math.sin(h)
    fy = (L + 16) / 116
    fx, fz = fy + a / 500, fy - bb / 200
    finv = lambda t: t ** 3 if t ** 3 > 216 / 24389 else (116 * t - 16) / (24389 / 27)
    x, y, z = finv(fx) * XN, finv(fy) * YN, finv(fz) * ZN
    r = 3.2406 * x - 1.5372 * y - 0.4986 * z
    g = -0.9689 * x + 1.8758 * y + 0.0415 * z
    b = 0.0557 * x - 0.2040 * y + 1.0570 * z
    return r, g, b

def tone(seed_lch, L, chroma):
    _, _, h = seed_lch
    C = chroma
    while C > 0:
        r, g, b = lch_to_rgb(L, C, h)
        if all(-1e-4 <= v <= 1 + 1e-4 for v in (r, g, b)):
            break
        C -= 0.5
    r, g, b = lch_to_rgb(L, max(C, 0), h)
    to8 = lambda v: max(0, min(255, round(linear_to_srgb(max(0.0, min(1.0, v))) * 255)))
    return "#%02X%02X%02X" % (to8(r), to8(g), to8(b))

# Tonos de Material 3 para cada rol (claro, oscuro).
ROLES = {
    "colorPrimary": ("p", 40, 80),
    "colorOnPrimary": ("p", 100, 20),
    "colorPrimaryContainer": ("p", 90, 30),
    "colorOnPrimaryContainer": ("p", 10, 90),
    "colorPrimaryInverse": ("p", 80, 40),
    "colorSecondary": ("s", 40, 80),
    "colorOnSecondary": ("s", 100, 20),
    "colorSecondaryContainer": ("s", 90, 30),
    "colorOnSecondaryContainer": ("s", 10, 90),
    "colorTertiary": ("t", 40, 80),
    "colorOnTertiary": ("t", 100, 20),
    "colorTertiaryContainer": ("t", 90, 30),
    "colorOnTertiaryContainer": ("t", 10, 90),
}

# Superficies y textos: grises con un toque del tono de la semilla (paletas
# "neutral" y "neutral variant" de Material 3). Es lo que hace que fondos,
# tarjetas y barras combinen con el color elegido, como en Android.
NEUTRAL_ROLES = {
    "android:colorBackground": ("n", 98, 6),
    "colorOnBackground": ("n", 10, 90),
    "colorSurface": ("n", 98, 6),
    "colorOnSurface": ("n", 10, 90),
    "colorSurfaceDim": ("n", 87, 6),
    "colorSurfaceBright": ("n", 98, 24),
    "colorSurfaceContainerLowest": ("n", 100, 4),
    "colorSurfaceContainerLow": ("n", 96, 10),
    "colorSurfaceContainer": ("n", 94, 12),
    "colorSurfaceContainerHigh": ("n", 92, 17),
    "colorSurfaceContainerHighest": ("n", 90, 22),
    "colorSurfaceInverse": ("n", 20, 90),
    "colorOnSurfaceInverse": ("n", 95, 20),
    "colorSurfaceVariant": ("nv", 90, 30),
    "colorOnSurfaceVariant": ("nv", 30, 80),
    "colorOutline": ("nv", 50, 60),
    "colorOutlineVariant": ("nv", 80, 30),
}

def overlay(name, hx, dark):
    seed = hex_to_lch(hx)
    chroma = {"p": max(seed[1], 48), "s": 16, "t": 24, "n": 4, "nv": 8}
    tertiary = (seed[0], seed[1], seed[2] + math.radians(60))
    lines = [f'    <style name="ThemeOverlay.ZazaMoving.Color.{name}" parent="">']
    for role, (palette, light_tone, dark_tone) in ROLES.items():
        src = tertiary if palette == "t" else seed
        lines.append(f'        <item name="{role}">{tone(src, dark_tone if dark else light_tone, chroma[palette])}</item>')
    for role, (palette, light_tone, dark_tone) in NEUTRAL_ROLES.items():
        lines.append(f'        <item name="{role}">{tone(seed, dark_tone if dark else light_tone, chroma[palette])}</item>')
    lines.append("    </style>")
    return "\n".join(lines)

def document(dark):
    head = ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- Generado por tools/palettes.py (python3 tools/palettes.py app/src/main/res/values/theme_colors.xml app/src/main/res/values-night/theme_colors.xml): no editar a mano. -->\n<resources>')
    body = "\n\n".join(overlay(n, h, dark) for n, h in SEEDS.items())
    return f"{head}\n{body}\n</resources>\n"

COMPOSE_NAMES = {
    "colorPrimary": "primary", "colorOnPrimary": "onPrimary",
    "colorPrimaryContainer": "primaryContainer", "colorOnPrimaryContainer": "onPrimaryContainer",
    "colorPrimaryInverse": "inversePrimary",
    "colorSecondary": "secondary", "colorOnSecondary": "onSecondary",
    "colorSecondaryContainer": "secondaryContainer", "colorOnSecondaryContainer": "onSecondaryContainer",
    "colorTertiary": "tertiary", "colorOnTertiary": "onTertiary",
    "colorTertiaryContainer": "tertiaryContainer", "colorOnTertiaryContainer": "onTertiaryContainer",
    "android:colorBackground": "background", "colorOnBackground": "onBackground",
    "colorSurface": "surface", "colorOnSurface": "onSurface",
    "colorSurfaceDim": "surfaceDim", "colorSurfaceBright": "surfaceBright",
    "colorSurfaceContainerLowest": "surfaceContainerLowest", "colorSurfaceContainerLow": "surfaceContainerLow",
    "colorSurfaceContainer": "surfaceContainer", "colorSurfaceContainerHigh": "surfaceContainerHigh",
    "colorSurfaceContainerHighest": "surfaceContainerHighest",
    "colorSurfaceInverse": "inverseSurface", "colorOnSurfaceInverse": "inverseOnSurface",
    "colorSurfaceVariant": "surfaceVariant", "colorOnSurfaceVariant": "onSurfaceVariant",
    "colorOutline": "outline", "colorOutlineVariant": "outlineVariant",
}

def scheme(name, hx, dark):
    seed = hex_to_lch(hx)
    chroma = {"p": max(seed[1], 48), "s": 16, "t": 24, "n": 4, "nv": 8}
    tertiary = (seed[0], seed[1], seed[2] + math.radians(60))
    fn = "darkColorScheme" if dark else "lightColorScheme"
    lines = [f"internal val {name}{'Dark' if dark else 'Light'} = {fn}("]
    for role, (palette, light_tone, dark_tone) in ROLES.items():
        src = tertiary if palette == "t" else seed
        lines.append(f"    {COMPOSE_NAMES[role]} = Color(0xFF{tone(src, dark_tone if dark else light_tone, chroma[palette])[1:]}),")
    for role, (palette, light_tone, dark_tone) in NEUTRAL_ROLES.items():
        lines.append(f"    {COMPOSE_NAMES[role]} = Color(0xFF{tone(seed, dark_tone if dark else light_tone, chroma[palette])[1:]}),")
    lines.append(f"    surfaceTint = Color(0xFF{tone(seed, 80 if dark else 40, chroma['p'])[1:]}),")
    lines.append(")")
    return "\n".join(lines)

def kotlin():
    head = ("// Generado por tools/palettes.py: no editar a mano.\n"
            "package es.zazamoving.core.designsystem.theme\n\n"
            "import androidx.compose.material3.darkColorScheme\n"
            "import androidx.compose.material3.lightColorScheme\n"
            "import androidx.compose.ui.graphics.Color\n")
    body = "\n\n".join(scheme(n, h, d) for n, h in SEEDS.items() for d in (False, True))
    return f"{head}\n{body}\n"

if __name__ == "__main__":
    light_path, dark_path = sys.argv[1], sys.argv[2]
    open(light_path, "w").write(document(False))
    open(dark_path, "w").write(document(True))
    if len(sys.argv) > 3:
        open(sys.argv[3], "w").write(kotlin())
