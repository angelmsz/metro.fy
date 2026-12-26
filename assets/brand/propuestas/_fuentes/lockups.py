"""Transparent marks + outlined wordmarks. python lockups.py -> out/lockups.png and all SVGs in out/kit."""
import io, pathlib, re
import uharfbuzz as hb
from fontTools.pens.svgPathPen import SVGPathPen
from PIL import Image
import resvg_py
from marks import MARKS
from lib import svg

ROOT = pathlib.Path(__file__).resolve().parent.parent
KIT = ROOT / 'out' / 'kit'
# name: font, axes, mark height / cap height, integrated?, (a,b) on dark, (a,b) on light, gap (em)
CFG = dict(
    rana=('Fredoka', dict(wght=600), 1.30, True, ('#8ce62e', '#22c7e8'), ('#4fa80f', '#0a8fc0'), .05),
    conejo=('Nunito', dict(wght=900), 1.62, True, ('#f4f7ff', '#ff7fb0'), ('#1d2440', '#f0508c'), .06),
    gato=('Outfit', dict(wght=700), 1.16, True, ('#ff9a1f', '#2fdcc0'), ('#ee7400', '#0fa58e'), .05),
    murcielago=('Unbounded', dict(wght=700), 2.0, False, ('#8b5cf6', '#c9f76a'), ('#6a35dd', '#8fd420'), .22),
    corchea=('Outfit', dict(wght=700), 1.22, True, ('#f1f4f2', '#3ddc6a'), ('#11221a', '#12a84e'), .04),
    lineas=('Sora', dict(wght=700), 1.12, True, ('#1fe07a', '#b6f23c'), ('#0fae56', '#7fbf12'), .07),
    metronomo=('Bricolage', dict(wght=800, opsz=72, wdth=100), 1.36, True, ('#ff6a3d', '#fff4df'), ('#1a1410', '#ff5a28'), .03),
    casete=('Fredoka', dict(wght=600), 1.55, False, ('#2fd6c6', '#ff5fa8'), ('#12a99c', '#f0408c'), .22),
)
INK = {'dark': '#f1f4f2', 'light': '#111815'}
BG = {'dark': '#0d110f', 'light': '#f6f8f6'}


def cutout(name, a, b, pid):
    """Mark with real transparency: whatever the drawing paints with the background colour becomes a hole."""
    K = '#010203'
    body, bb = MARKS[name](a, b, K)
    if K not in body:
        return '', body, bb
    white = body
    for c in {a, b}:
        white = white.replace(f'"{c}"', '"#ffffff"')
    white = white.replace(K, '#000000')
    d = f'<mask id="{pid}" maskUnits="userSpaceOnUse" x="0" y="0" width="512" height="512">{white}</mask>'
    return d, f'<g mask="url(#{pid})">{body.replace(K, a)}</g>', bb


def text(font, axes, s, size):
    f = hb.Font(hb.Face(hb.Blob.from_file_path(str(ROOT / 'fonts' / f'{font}.ttf'))))
    f.set_variations(axes)
    upm = f.face.upem
    buf = hb.Buffer(); buf.add_str(s); buf.guess_segment_properties()
    hb.shape(f, buf, {'kern': True, 'liga': False})
    k = size / upm; x = 0; out = []
    for g, p in zip(buf.glyph_infos, buf.glyph_positions):
        pen = SVGPathPen(None, ntos=lambda v: f'{v:.0f}'); f.draw_glyph_with_pen(g.codepoint, pen)
        out.append((s[g.cluster], f'translate({x + p.x_offset * k:.2f} 0) scale({k:.5f} {-k:.5f})', pen.getCommands()))
        x += p.x_advance * k
    def top(ch):
        b2 = hb.Buffer(); b2.add_str(ch); b2.guess_segment_properties(); hb.shape(f, b2)
        return f.get_glyph_extents(b2.glyph_infos[0].codepoint).y_bearing * k
    return out, x, top('M'), top('x')


def lockup(name, mode, mono=None):
    font, axes, ratio, integrated, dark, light, gap = CFG[name]
    a, b = dark if mode == 'dark' else light
    ink = INK[mode]
    if mono:
        a = b = ink = mono
    size = 200
    glyphs, w, cap, xh = text(font, axes, 'etro.fy' if integrated else 'Metro.fy', size)
    d, body, bb = cutout(name, a, b, 'm')
    h = cap * ratio; s = h / bb[3]; mw = bb[2] * s
    y0 = -h if integrated else -cap / 2 - h / 2
    if name == 'conejo':
        y0 = -h + size * .06  # optical: the chin is round
    tx = mw + gap * size
    dot = ink if mono else b
    t = ''.join(f'<path transform="{tr}" d="{p}" fill="{dot if ch == "." else ink}"/>' for ch, tr, p in glyphs)
    pad = size * .16; top = min(y0, -cap) - pad; bottom = max(size * .24, y0 + h) + pad
    W = tx + w + 2 * pad
    mark = f'<g transform="translate(0 {y0:.2f}) scale({s:.5f}) translate({-bb[0]} {-bb[1]})">{body}</g>'
    return svg(f'{mark}<g transform="translate({tx:.2f} 0)">{t}</g>', d, 'Metro.fy', f'{-pad:.1f} {top:.1f} {W:.1f} {bottom - top:.1f}')


def mark(name, mode, mono=None, pid='m'):
    a, b = CFG[name][4 if mode == 'dark' else 5]
    if mono:
        a = b = mono
    d, body, bb = cutout(name, a, b, pid)
    side = max(bb[2], bb[3]) * 1.08
    return svg(body, d, 'Metro.fy', f'{bb[0] + bb[2] / 2 - side / 2:.1f} {bb[1] + bb[3] / 2 - side / 2:.1f} {side:.1f} {side:.1f}')


def png(s, h):
    return Image.open(io.BytesIO(bytes(resvg_py.svg_to_bytes(svg_string=s, height=h)))).convert('RGBA')


if __name__ == '__main__':
    KIT.mkdir(parents=True, exist_ok=True)
    sh = Image.new('RGB', (1500, 8 * 150), '#888888')
    for i, n in enumerate(CFG):
        x = 0
        for m in ('dark', 'light'):
            sh.paste(BG[m], (x, i * 150, x + 560, i * 150 + 150))
            q = png(lockup(n, m), 130); sh.paste(q, (x + 14, i * 150 + 10), q); x += 560
        sh.paste('#ffffff', (x, i * 150, 1500, i * 150 + 150))
        q = png(lockup(n, 'light', '#111815'), 70); sh.paste(q, (x + 8, i * 150 + 8), q)
        for h, xx in ((48, 10), (32, 70), (24, 112), (16, 146)):
            q = png(mark(n, 'light', '#111815'), h); sh.paste(q, (x + xx, i * 150 + 90), q)
    sh.save(ROOT / 'out' / 'lockups.png')
