"""Metro.fy brand kit generator.

    python brand.py <Bricolage.ttf> [output folder]

Needs: uharfbuzz, fonttools, resvg-py, pillow. Every SVG has outlined text, so no font is needed to view it.
The font is Bricolage Grotesque (variable, OFL): https://fonts.google.com/specimen/Bricolage+Grotesque
"""
import io
import math
import pathlib
import sys

import resvg_py
import uharfbuzz as hb
from fontTools.pens.svgPathPen import SVGPathPen
from PIL import Image

ORANGE, ORANGE_L, INK, CREAM = '#ff6a3d', '#ff5a28', '#1a1410', '#fff4df'
NIGHT, PAPER, SNOW, SHADE = '#120e0b', '#faf6f0', '#f6f2ec', '#f2552a'

# Same drawing at two optical sizes: the small one opens the V and thickens the needle so it survives at 16-24 px.
BIG = dict(m='M146,184 L256,350 L366,184 L424,420 H312 L256,366 L200,420 H88 Z', sw=36, needle=(256, 340, 322, 72), nw=20,
           bob=(308.5, 127, 31), box=(70, 62, 372, 376))
SMALL = dict(m='M124,192 L256,364 L388,192 L430,420 H324 L256,374 L188,420 H82 Z', sw=32, needle=(256, 340, 319, 84), nw=25,
             bob=(309, 122, 39), box=(66, 70, 380, 366))


def mark(ink, needle, art=BIG):
    x1, y1, x2, y2 = art['needle']; cx, cy, r = art['bob']
    return (f'<path d="M{x1},{y1} L{x2},{y2}" stroke="{needle}" stroke-width="{art["nw"]}" stroke-linecap="round"/>'
            f'<circle cx="{cx}" cy="{cy}" r="{r}" fill="{needle}"/>'
            f'<path d="{art["m"]}" fill="{ink}" stroke="{ink}" stroke-width="{art["sw"]}" stroke-linejoin="round"/>')


def svg(body, vb, title='Metro.fy'):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{" ".join(f"{v:g}" for v in vb)}" role="img">'
            f'<title>{title}</title>{body}</svg>\n')


def png(s, w):
    return Image.open(io.BytesIO(bytes(resvg_py.svg_to_bytes(svg_string=s, width=w)))).convert('RGBA')


class Type:
    def __init__(self, path):
        self.face = hb.Face(hb.Blob.from_file_path(str(path)))

    def __call__(self, s, size, weight=800, opsz=72):
        f = hb.Font(self.face); f.set_variations(dict(wght=weight, opsz=opsz, wdth=100))
        buf = hb.Buffer(); buf.add_str(s); buf.guess_segment_properties(); hb.shape(f, buf, {'kern': True, 'liga': False})
        k = size / self.face.upem; x = 0; out = []
        for g, p in zip(buf.glyph_infos, buf.glyph_positions):
            pen = SVGPathPen(None, ntos=lambda v: f'{v:.0f}'); f.draw_glyph_with_pen(g.codepoint, pen)
            if pen.getCommands():
                out.append((s[g.cluster], f'translate({x + p.x_offset * k:.2f} 0) scale({k:.5f} {-k:.5f})', pen.getCommands()))
            x += p.x_advance * k
        cap = f.get_glyph_extents(f.get_nominal_glyph(ord('M'))).y_bearing * k
        return out, x, cap


def glyphs(run, fill, dot=None):
    return ''.join(f'<path transform="{t}" d="{d}" fill="{dot if dot and c == "." else fill}"/>' for c, t, d in run)


def lockup(T, ink, needle, text, dot, size=200):
    """Baseline at y=0, left edge at x=0. Returns (body, width, height above the baseline, scale of the mark)."""
    run, w, cap = T('etro.fy', size)
    x, y, bw, bh = BIG['box']; h = cap * 1.36; s = h / bh; tx = bw * s + .03 * size
    return (f'<g transform="translate(0 {-h:.2f}) scale({s:.5f}) translate({-x} {-y})">{mark(ink, needle)}</g>'
            f'<g transform="translate({tx:.2f} 0)">{glyphs(run, text, dot)}</g>', tx + w, h, s)


def fan(px, py, r, color, width, bob, angles, stops):
    """The swing of the needle: many branches from one root, each with its own node."""
    o = ''
    for a, s in zip(angles, stops):
        dx, dy = math.sin(math.radians(a)), -math.cos(math.radians(a))
        o += (f'<path d="M{px:.1f},{py:.1f} L{px + dx * r:.1f},{py + dy * r:.1f}" stroke="{color}" stroke-width="{width}" stroke-linecap="round"/>'
              f'<circle cx="{px + dx * r * s:.1f}" cy="{py + dy * r * s:.1f}" r="{bob}" fill="{color}"/>')
    return o


TAG = ('Open source music,', 'at your own tempo.')
R = 116


def tile(shape):
    return svg(f'{shape}{mark(INK, CREAM)}', (0, 0, 512, 512))


def banner(T, W, H, size, x, y, lines, tsize, pivot, r, spread, nw, bob):
    b, *_ = lockup(T, INK, CREAM, INK, CREAM, size)
    t = ''.join(f'<g transform="translate({x + 4} {y + tsize * (2.1 + 1.25 * i):.0f})">{glyphs(T(l, tsize, 600, 24)[0], INK)}</g>' for i, l in enumerate(lines))
    a = [spread * k for k in (-1, -.6, -.2, .6, 1)]
    f = fan(*pivot, r, SHADE, nw, bob, a, (.72, .86, .62, .70, .84)) + fan(*pivot, r, CREAM, nw, bob, [spread * .2], [.8])
    return svg(f'<rect width="{W}" height="{H}" fill="{ORANGE}"/>{f}<g transform="translate({x} {y})">{b}</g>{t}', (0, 0, W, H),
               'Metro.fy: ' + ' '.join(TAG))


# ---------- Android ----------
NS = 'xmlns:android="http://schemas.android.com/apk/res/android"'
XML = '<?xml version="1.0" encoding="utf-8"?>\n'


def vector(dp, view, scale, tx, ty, ink, needle, art):
    x1, y1, x2, y2 = art['needle']; cx, cy, r = art['bob']
    return f"""{XML}<vector {NS}
    android:width="{dp}dp"
    android:height="{dp}dp"
    android:viewportWidth="{view}"
    android:viewportHeight="{view}">
    <group
        android:scaleX="{scale:.5f}"
        android:scaleY="{scale:.5f}"
        android:translateX="{tx:.3f}"
        android:translateY="{ty:.3f}">
        <path
            android:pathData="M{x1},{y1}L{x2},{y2}"
            android:strokeColor="{needle}"
            android:strokeWidth="{art['nw']}"
            android:strokeLineCap="round" />
        <path
            android:fillColor="{needle}"
            android:pathData="M{cx - r},{cy}a{r},{r} 0 1,0 {2 * r},0a{r},{r} 0 1,0 {-2 * r},0z" />
        <path
            android:fillColor="{ink}"
            android:pathData="{art['m']}"
            android:strokeColor="{ink}"
            android:strokeWidth="{art['sw']}"
            android:strokeLineJoin="round" />
    </group>
</vector>
"""


def android(res, T):
    w = lambda f, s: ((res / f).parent.mkdir(parents=True, exist_ok=True), (res / f).write_text(s, encoding='utf-8', newline='\n'))
    k = 30 / 231  # the mark fits a 231-unit circle centred on (256, 283); 30 dp keeps it inside the 33 dp safe radius
    at = (108, 108, k, 54 - 256 * k, 54 - 283 * k)
    n = 'ic_launcher_metrofy'
    w(f'drawable/{n}_foreground.xml', vector(*at, '@color/metrofy_ink', '@color/metrofy_cream', BIG))
    w(f'drawable/{n}_monochrome.xml', vector(*at, '#FF000000', '#FF000000', BIG))
    x, y, bw, bh = SMALL['box']; k = 21 / bw
    w('drawable/ic_notification_metrofy.xml', vector(24, 24, k, 12 - (x + bw / 2) * k, 12 - (y + bh / 2) * k, '#FFFFFFFF', '#FFFFFFFF', SMALL))
    w(f'mipmap-anydpi-v26/{n}.xml', f"""{XML}<adaptive-icon {NS}>
    <background android:drawable="@color/metrofy_orange" />
    <foreground android:drawable="@drawable/{n}_foreground" />
    <monochrome android:drawable="@drawable/{n}_monochrome" />
</adaptive-icon>
""")
    w(f'mipmap-anydpi/{n}.xml', f"""{XML}<!-- Launchers before API 26 cannot mask adaptive icons, so stack the same layers. -->
<layer-list {NS}>
    <item android:drawable="@color/metrofy_orange" />
    <item android:drawable="@drawable/{n}_foreground" />
</layer-list>
""")
    c = ''.join(f'    <color name="metrofy_{a}">#FF{b[1:].upper()}</color>\n' for a, b in
                (('orange', ORANGE), ('ink', INK), ('cream', CREAM), ('night', NIGHT), ('paper', PAPER)))
    w('values/metrofy_colors.xml', f'{XML}<resources>\n{c}</resources>\n')
    b, lw, h, _ = lockup(T, INK, CREAM, INK, CREAM, 62)
    (res / 'mipmap-xhdpi').mkdir(exist_ok=True)
    png(svg(f'<rect width="320" height="180" fill="{ORANGE}"/><g transform="translate({160 - lw / 2:.1f} {90 + h / 2 - 6:.1f})">{b}</g>', (0, 0, 320, 180)),
        320).convert('RGB').save(res / 'mipmap-xhdpi/tv_banner_metrofy.png', optimize=True)


def main(font, out):
    T = Type(font); out = pathlib.Path(out)
    for d in ('logo', 'simbolo', 'icono', 'github', 'escritorio', 'ios'):
        (out / d).mkdir(parents=True, exist_ok=True)
    w = lambda f, s: (out / f).write_text(s, encoding='utf-8', newline='\n')
    sets = {'fondo-oscuro': (ORANGE, CREAM, SNOW, CREAM), 'fondo-claro': (INK, ORANGE_L, INK, ORANGE_L), 'fondo-naranja': (INK, CREAM, INK, CREAM),
            'negro': ('#000000',) * 4, 'blanco': ('#ffffff',) * 4}
    for n, (ink, needle, text, dot) in sets.items():
        b, lw, h, _ = lockup(T, ink, needle, text, dot); p = 32
        s = svg(b, (-p, -h - p, lw + 2 * p, h + 48 + 2 * p)); w(f'logo/logo-{n}.svg', s)
        png(s, 1600).save(out / f'logo/logo-{n}.png', optimize=True)
        for art, suf in ((BIG, ''), (SMALL, '-pequeno')):
            x, y, bw, bh = art['box']; m = max(bw, bh) * 1.06
            w(f'simbolo/simbolo-{n}{suf}.svg', svg(mark(ink, needle, art), (x + bw / 2 - m / 2, y + bh / 2 - m / 2, m, m)))
    round_ = tile(f'<rect width="512" height="512" rx="{R}" fill="{ORANGE}"/>'); square = tile(f'<rect width="512" height="512" fill="{ORANGE}"/>')
    w('icono/icono.svg', round_); w('icono/icono-cuadrado.svg', square)
    png(round_, 512).save(out / 'icono/icono-512.png', optimize=True)
    big = png(square, 1024).convert('RGB'); big.save(out / 'ios/AppIcon.png', optimize=True)
    big.resize((512, 512), Image.LANCZOS).save(out / 'icono/icono-cuadrado-512.png', optimize=True)
    r1024 = png(round_, 1024)
    zoom = '<g transform="translate(-51.2 -51.2) scale(1.2)">'  # small sizes: bolder drawing, less margin
    tiny = svg(f'<rect width="512" height="512" rx="{R}" fill="{ORANGE}"/>{zoom}{mark(INK, CREAM, SMALL)}</g>', (0, 0, 512, 512))
    ico = {k: png(tiny if k <= 32 else round_, k) for k in (16, 24, 32, 48, 64, 128, 256)}
    ico[256].save(out / 'escritorio/logo.ico', sizes=[(k, k) for k in ico], append_images=[ico[k] for k in ico if k < 256])
    r1024.save(out / 'escritorio/logo.icns')
    w('github/cabecera.svg', banner(T, 1280, 400, 160, 80, 218, [' '.join(TAG)], 36, (1062, 500), 470, 26, 18, 28))
    social = banner(T, 1280, 640, 200, 84, 322, TAG, 52, (1066, 880), 830, 12, 21, 34); w('github/social-preview.svg', social)
    png(social, 1280).convert('RGB').save(out / 'github/social-preview.png', optimize=True)
    android(out / 'android/res', T)


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else pathlib.Path(__file__).resolve().parent.parent)
