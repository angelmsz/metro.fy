"""Shared SVG helpers for the Metro.fy logo set (512x512 canvas)."""
import random


def lg(i, stops, x1=0, y1=0, x2=0, y2=512):
    return (f'<linearGradient id="{i}" gradientUnits="userSpaceOnUse" x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}">'
            + _stops(stops) + '</linearGradient>')


def rg(i, stops, cx, cy, r, fx=None, fy=None):
    f = f' fx="{fx}" fy="{fy}"' if fx is not None else ''
    return (f'<radialGradient id="{i}" gradientUnits="userSpaceOnUse" cx="{cx}" cy="{cy}" r="{r}"{f}>'
            + _stops(stops) + '</radialGradient>')


def _stops(stops):
    out = ''
    for s in stops:
        o, c = s[0], s[1]
        a = f' stop-opacity="{s[2]}"' if len(s) > 2 else ''
        out += f'<stop offset="{o}" stop-color="{c}"{a}/>'
    return out


def gel(i, dark, light='#ffffff', ds=16, dy=-20, da=.55, ls=5, ly=9, la=.8, drop=None):
    """Glossy plastic: inner shade at the bottom, bright rim at the top, optional drop shadow."""
    d = ''
    pre = ''
    if drop:
        c, a, s, y = drop
        d = (f'<feGaussianBlur in="SourceAlpha" stdDeviation="{s}" result="sb"/><feOffset in="sb" dy="{y}" result="so"/>'
             f'<feFlood flood-color="{c}" flood-opacity="{a}"/><feComposite in2="so" operator="in" result="shadow"/>')
        pre = '<feMergeNode in="shadow"/>'
    return (f'<filter id="{i}" x="-30%" y="-30%" width="160%" height="160%" color-interpolation-filters="sRGB">{d}'
            f'<feGaussianBlur in="SourceAlpha" stdDeviation="{ds}" result="b1"/><feOffset in="b1" dy="{dy}" result="o1"/>'
            f'<feComposite in="SourceAlpha" in2="o1" operator="out" result="i1"/><feFlood flood-color="{dark}" flood-opacity="{da}"/>'
            f'<feComposite in2="i1" operator="in" result="dk"/>'
            f'<feGaussianBlur in="SourceAlpha" stdDeviation="{ls}" result="b2"/><feOffset in="b2" dy="{ly}" result="o2"/>'
            f'<feComposite in="SourceAlpha" in2="o2" operator="out" result="i2"/><feFlood flood-color="{light}" flood-opacity="{la}"/>'
            f'<feComposite in2="i2" operator="in" result="lt"/>'
            f'<feMerge>{pre}<feMergeNode in="SourceGraphic"/><feMergeNode in="dk"/><feMergeNode in="lt"/></feMerge></filter>')


def blur(i, s):
    return f'<filter id="{i}" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="{s}"/></filter>'


def mirror(start_y, segs, cx=256):
    """Closed symmetric path. `segs` are cubic segments of the left half, from (cx,start_y) to (cx,end_y)."""
    p = [(cx, start_y)]
    for s in segs:
        p += [(s[0], s[1]), (s[2], s[3]), (s[4], s[5])]
    m = [(2 * cx - x, y) for x, y in reversed(p)]
    f = lambda q: ' '.join(f'{x:g},{y:g}' for x, y in q)
    return f'M{cx},{start_y} C{f(p[1:])} C{f(m[1:])} Z'


def bubble(x, y, r, a=1.0):
    return (f'<g transform="translate({x} {y}) scale({r / 50})" opacity="{a}">'
            '<circle r="50" fill="url(#bub)"/><circle r="48.5" fill="none" stroke="#fff" stroke-opacity=".75" stroke-width="2.5"/>'
            '<ellipse cx="-17" cy="-24" rx="17" ry="10" transform="rotate(-35 -17 -24)" fill="#fff" fill-opacity=".9"/>'
            '<path d="M34,14 A37,37 0 0 1 8,36" fill="none" stroke="#fff" stroke-opacity=".7" stroke-width="5" stroke-linecap="round"/></g>')


BUB = ('<radialGradient id="bub" cx=".5" cy=".5" r=".5"><stop offset=".55" stop-color="#fff" stop-opacity="0"/>'
       '<stop offset=".85" stop-color="#fff" stop-opacity=".18"/><stop offset="1" stop-color="#fff" stop-opacity=".6"/></radialGradient>')

R = 116  # corner radius of the app tile


def tile(defs, bg, fg, over='', gloss=True, title='', ga=.4):
    g = ''
    if gloss:
        g = ('<path d="M0,0H512V150C400,214 150,176 0,262Z" fill="url(#glossT)"/>')
    rim = (f'<rect x="3" y="3" width="506" height="506" rx="{R - 3}" fill="none" stroke="url(#rimT)" stroke-width="6"/>' if gloss else '')
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">'
            f'<title>{title}</title><defs><clipPath id="tileC"><rect width="512" height="512" rx="{R}"/></clipPath>'
            + lg('glossT', [(0, '#fff', ga), (1, '#fff', .05)], 0, 0, 0, 240)
            + lg('rimT', [(0, '#fff', .95), (.45, '#fff', .15), (1, '#fff', .55)])
            + BUB + defs + '</defs><g clip-path="url(#tileC)">' + bg + g + fg + '</g>' + rim + over + '</svg>')


def svg(body, defs='', title='', vb='0 0 512 512'):
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}"><title>{title}</title>{"<defs>" + defs + "</defs>" if defs else ""}{body}</svg>'


def blades(y, n, h, col, seed, spread=512):
    """A row of glossy grass blades."""
    r = random.Random(seed)
    d = ''
    for k in range(n):
        x = spread * (k + r.random() * .7) / n - 8
        hh = h * (.55 + r.random() * .6)
        lean = (r.random() - .5) * 46
        w = 9 + r.random() * 7
        d += f'M{x:.0f},{y} Q{x + lean * .25:.0f},{y - hh * .6:.0f} {x + lean:.0f},{y - hh:.0f} Q{x + w + lean * .3:.0f},{y - hh * .5:.0f} {x + w:.0f},{y}Z'
    return f'<path d="{d}" fill="{col}"/>'
