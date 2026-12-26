"""Full app icons (512x512) for the 8 Metro.fy directions."""
from lib import *


def phones(cx, cy, dx, band_c, cw=60, ch=122, col=('#ffffff', '#c9dbe6'), dark='#4d7288', ring='#19d3ff', ring2='#0077c8', bw=26):
    """Headphones: (band behind the head, cups in front). `band_c` is the control height of the arc."""
    l, r = cx - dx, cx + dx
    defs = (lg('phG', [(0, col[0]), (1, col[1])], 0, cy - 230, 0, cy + ch / 2)
            + gel('phF', dark, ds=9, dy=-10, da=.6, ls=3, ly=5, la=1, drop=('#00243a', .35, 7, 7))
            + rg('phR', [(0, '#ffffff'), (.3, ring), (1, ring2)], 0, -8, 26))
    band = (f'<g filter="url(#phF)"><path d="M{l},{cy} C{l},{band_c} {r},{band_c} {r},{cy}" fill="none" stroke="url(#phG)" stroke-width="{bw}"/></g>')
    cups = ''
    for x, s in ((l, 1), (r, -1)):
        cups += (f'<g transform="translate({x} {cy}) scale({s} 1)">'
                 f'<rect x="{cw * .12}" y="{-ch * .44}" width="{cw * .52}" height="{ch * .88}" rx="{cw * .26}" fill="{dark}"/>'
                 f'<g filter="url(#phF)"><rect x="{-cw * .6}" y="{-ch / 2}" width="{cw}" height="{ch}" rx="{cw * .48}" fill="url(#phG)"/></g>'
                 f'<ellipse cx="{-cw * .13}" cy="4" rx="{cw * .25}" ry="{ch * .27}" fill="url(#phR)"/>'
                 f'<ellipse cx="{-cw * .17}" cy="{-ch * .1}" rx="{cw * .13}" ry="{ch * .09}" fill="#fff" fill-opacity=".85"/></g>')
    return defs, band, cups


def rana():
    pd, band, cups = phones(256, 318, 190, -22)
    head = mirror(196, [(244, 150, 224, 108, 180, 108), (132, 108, 106, 150, 110, 206), (80, 236, 62, 276, 64, 326),
                        (68, 418, 160, 462, 256, 462)])
    d = (lg('sky', [(0, '#0077c9'), (.42, '#23b9ee'), (.72, '#a8f1f3'), (1, '#e9fff0')])
         + rg('sun', [(0, '#fff', .95), (.35, '#e8ffd0', .55), (1, '#fff', 0)], 256, 330, 270)
         + rg('skin', [(0, '#eaff70'), (.35, '#a4ee1e'), (.75, '#4fc410'), (1, '#2a9a12')], 256, 250, 260, 226, 170)
         + rg('belly', [(0, '#fbffd8', .95), (1, '#e6ffa0', 0)], 256, 440, 130)
         + rg('iris', [(0, '#0b2b12'), (.62, '#06240c'), (.66, '#16a34a'), (1, '#7ff04a')], 0, 0, 31)
         + rg('ball', [(0, '#fff'), (.7, '#f3fbff'), (1, '#a9cfdd')], 0, -6, 48)
         + rg('cheek', [(0, '#ff7aa8', .75), (1, '#ff7aa8', 0)], 0, 0, 34)
         + lg('water', [(0, '#c9fbff', .85), (.25, '#3fd0f2', .8), (1, '#0084c7', .96)], 0, 408, 0, 512)
         + gel('skF', '#0c5e08', ds=18, dy=-22, da=.6, ls=6, ly=10, la=.75, drop=('#003a55', .4, 12, 12)) + blur('b10', 10) + pd)
    bg = ('<rect width="512" height="512" fill="url(#sky)"/><rect width="512" height="512" fill="url(#sun)"/>'
          '<path d="M-20,356 C120,250 280,392 540,226 V262 C300,420 130,300 -20,400Z" fill="#fff" fill-opacity=".35"/>'
          '<path d="M-20,300 C140,214 300,340 540,160 V178 C300,356 140,240 -20,326Z" fill="#fff" fill-opacity=".28"/>'
          + bubble(66, 150, 30) + bubble(448, 112, 38) + bubble(110, 72, 16) + bubble(396, 52, 14) + bubble(40, 230, 12))
    eye = lambda x, s: (f'<g transform="translate({x} 184)"><circle r="49" fill="url(#ball)"/><circle cx="{5 * s}" cy="4" r="31" fill="url(#iris)"/>'
                        f'<circle cx="{5 * s - 10}" cy="-9" r="11" fill="#fff"/><circle cx="{5 * s + 11}" cy="16" r="5" fill="#fff" fill-opacity=".85"/></g>')
    fg = (band + f'<g filter="url(#skF)"><path d="{head}" fill="url(#skin)"/></g>'
          '<ellipse cx="256" cy="440" rx="128" ry="62" fill="url(#belly)"/>'
          '<ellipse cx="256" cy="246" rx="92" ry="20" fill="#fff" fill-opacity=".45" filter="url(#b10)"/>'
          + eye(180, 1) + eye(332, -1)
          + '<ellipse cx="238" cy="272" rx="5" ry="7" fill="#1c6b0c"/><ellipse cx="274" cy="272" rx="5" ry="7" fill="#1c6b0c"/>'
          '<g transform="translate(128 330)"><circle r="34" fill="url(#cheek)"/></g><g transform="translate(384 330)"><circle r="34" fill="url(#cheek)"/></g>'
          '<path d="M142,308 C178,380 334,380 370,308" fill="none" stroke="#e9ff9c" stroke-opacity=".8" stroke-width="12" stroke-linecap="round" transform="translate(0 7)"/>'
          '<path d="M142,308 C178,380 334,380 370,308" fill="none" stroke="#17570a" stroke-width="12" stroke-linecap="round"/>' + cups
          + '<path d="M-10,430 C70,398 140,452 226,428 S390,402 522,432 V520 H-10Z" fill="url(#water)"/>'
          '<path d="M-10,430 C70,398 140,452 226,428 S390,402 522,432" fill="none" stroke="#fff" stroke-opacity=".95" stroke-width="5"/>'
          '<path d="M40,474 C120,454 190,494 280,470 S420,456 480,476" fill="none" stroke="#fff" stroke-opacity=".4" stroke-width="5" stroke-linecap="round"/>'
          + bubble(82, 470, 14) + bubble(430, 482, 10))
    return tile(d, bg, fg, title='Metro.fy — Rana (Aero)')


def conejo():
    pd, band, cups = phones(256, 344, 146, 116, cw=58, ch=116, col=('#f4ffd8', '#8be02a'), dark='#3b7d0c', ring='#ffffff', ring2='#ff6fae')
    ear = 'M0,0 C-44,-40 -58,-150 -34,-214 C-20,-250 22,-250 36,-214 C58,-150 44,-40 0,0Z'
    inn = 'M0,-26 C-24,-60 -34,-140 -18,-190 C-10,-212 12,-212 20,-190 C34,-140 24,-60 0,-26Z'
    head = mirror(230, [(200, 230, 122, 262, 118, 346), (114, 418, 186, 456, 256, 456)])
    d = (lg('sky', [(0, '#1386e8'), (.5, '#6fd0ff'), (.8, '#e4faff'), (1, '#fff')])
         + rg('sun', [(0, '#fff', .95), (.4, '#fff', .5), (1, '#fff', 0)], 256, 250, 260)
         + lg('fur', [(0, '#ffffff'), (.6, '#f4f8ff'), (1, '#c8dcf5')], 0, 20, 0, 456)
         + lg('pink', [(0, '#ffd3e4'), (1, '#ff7fb0')], 0, -210, 0, -20)
         + lg('h1', [(0, '#c4f53c'), (1, '#3fae12')], 0, 360, 0, 512) + lg('h2', [(0, '#8ee022'), (1, '#1f8a0c')], 0, 400, 0, 512)
         + rg('iris', [(0, '#1b1030'), (.55, '#2a1650'), (1, '#7a3df0')], 0, 6, 27)
         + rg('cheek', [(0, '#ff7fb0', .8), (1, '#ff7fb0', 0)], 0, 0, 32)
         + gel('fuF', '#5a8fd0', ds=16, dy=-20, da=.55, ls=5, ly=8, la=1, drop=('#0a3a78', .38, 12, 10)) + blur('b10', 10) + pd)
    bg = ('<rect width="512" height="512" fill="url(#sky)"/><rect width="512" height="512" fill="url(#sun)"/>'
          '<g fill="#fff" fill-opacity=".85" filter="url(#b10)"><ellipse cx="80" cy="250" rx="82" ry="22"/><ellipse cx="452" cy="212" rx="78" ry="20"/><ellipse cx="60" cy="230" rx="38" ry="24"/><ellipse cx="462" cy="192" rx="36" ry="22"/></g>'
          + bubble(70, 132, 32) + bubble(446, 102, 26) + bubble(120, 58, 13) + bubble(400, 164, 11)
          + '<path d="M-10,404 C120,330 330,350 522,412 V522 H-10Z" fill="url(#h1)"/>'
          '<path d="M-10,404 C120,330 330,350 522,412" fill="none" stroke="#f3ffc2" stroke-width="5" stroke-opacity=".9"/>')
    eye = lambda x: (f'<g transform="translate({x} 334)"><ellipse rx="22" ry="29" fill="url(#iris)"/><ellipse cx="-7" cy="-11" rx="8" ry="10" fill="#fff"/><circle cx="8" cy="13" r="4.5" fill="#fff" fill-opacity=".85"/></g>')
    ears = ''
    for x, a in ((206, -13), (306, 13)):
        ears += f'<g transform="translate({x} 272) rotate({a})"><g filter="url(#fuF)"><path d="{ear}" fill="#f8fbff"/></g><path d="{inn}" fill="url(#pink)"/><path d="M-8,-186 C-18,-150 -16,-110 -8,-80" fill="none" stroke="#fff" stroke-opacity=".7" stroke-width="7" stroke-linecap="round"/></g>'
    fg = (ears + f'<g filter="url(#fuF)"><path d="{head}" fill="url(#fur)"/></g>' + band
          + eye(206) + eye(306)
          + '<g transform="translate(166 384)"><circle r="32" fill="url(#cheek)"/></g><g transform="translate(346 384)"><circle r="32" fill="url(#cheek)"/></g>'
          '<path d="M241,366 Q256,358 271,366 Q268,382 256,386 Q244,382 241,366Z" fill="#ff5f9b"/><ellipse cx="251" cy="368" rx="5" ry="2.6" fill="#fff" fill-opacity=".9"/>'
          '<path d="M256,386 V394 M256,394 C250,410 230,410 226,396 M256,394 C262,410 282,410 286,396" fill="none" stroke="#4a4570" stroke-width="6.5" stroke-linecap="round"/>'
          + cups + blades(520, 34, 104, 'url(#h2)', 4) + blades(522, 26, 66, '#b7ef3a', 9))
    return tile(d, bg, fg, title='Metro.fy — Conejo (Aero)')


def gato():
    pd, band, cups = phones(256, 330, 168, 28, cw=58, ch=120, col=('#e9fffb', '#4fe0c4'), dark='#0b7a6e', ring='#ffffff', ring2='#00b39a')
    head = mirror(186, [(226, 186, 206, 190, 188, 196), (166, 160, 134, 112, 112, 96), (98, 88, 90, 96, 90, 112),
                        (88, 160, 84, 220, 88, 262), (76, 380, 150, 456, 256, 456)])
    ear = 'M118,132 C140,152 160,180 172,206 C150,216 128,232 114,252 C108,212 110,168 118,132Z'
    d = (lg('sky', [(0, '#00806f'), (.45, '#17c7b0'), (.78, '#a9f7df'), (1, '#fffbe0')])
         + rg('sun', [(0, '#fffbe0', .95), (.4, '#fff3b0', .55), (1, '#fff', 0)], 256, 330, 260)
         + rg('fur', [(0, '#ffe08a'), (.4, '#ffb02e'), (.8, '#f97a0c'), (1, '#d9560a')], 256, 260, 250, 230, 190)
         + rg('muz', [(0, '#fff'), (.7, '#fff5e2'), (1, '#ffe2b4', .0)], 256, 390, 106)
         + lg('pink', [(0, '#ffb3a0'), (1, '#ff7d8e')], 0, 120, 0, 250)
         + gel('fuF', '#8a2a00', ds=17, dy=-20, da=.55, ls=5, ly=9, la=.8, drop=('#004a42', .42, 12, 11)) + blur('b10', 10) + pd)
    bg = ('<rect width="512" height="512" fill="url(#sky)"/><rect width="512" height="512" fill="url(#sun)"/>'
          '<g fill="none" stroke="#fff" stroke-linecap="round"><path d="M-20,380 C120,300 380,460 540,300" stroke-width="26" stroke-opacity=".25"/>'
          '<path d="M-20,330 C140,250 360,420 540,240" stroke-width="10" stroke-opacity=".45"/><path d="M-20,420 C120,350 380,500 540,360" stroke-width="6" stroke-opacity=".6"/></g>'
          + bubble(58, 178, 24) + bubble(458, 200, 20) + bubble(256, 66, 13) + bubble(448, 66, 26) + bubble(52, 80, 14))
    fg = (band + f'<g filter="url(#fuF)"><path d="{head}" fill="url(#fur)"/></g>'
          f'<path d="{ear}" fill="url(#pink)"/><path d="{ear}" fill="url(#pink)" transform="matrix(-1 0 0 1 512 0)"/>'
          '<ellipse cx="256" cy="392" rx="104" ry="62" fill="url(#muz)"/>'
          # tabby "M"
          '<path d="M204,272 L212,212 L256,258 L300,212 L308,272" fill="none" stroke="#b63f00" stroke-width="19" stroke-linecap="round" stroke-linejoin="round"/>'
          '<path d="M208,240 L213,216 L254,257 L298,214" fill="none" stroke="#ffd9a0" stroke-opacity=".5" stroke-width="4" stroke-linecap="round" stroke-linejoin="round" transform="translate(-2 -5)"/>'
          '<g fill="none" stroke="#c24a02" stroke-width="13" stroke-linecap="round"><path d="M120,372 q24,-4 40,-14"/><path d="M130,404 q22,-6 36,-18"/><path d="M392,372 q-24,-4 -40,-14"/><path d="M382,404 q-22,-6 -36,-18"/></g>'
          # happy closed eyes
          '<g fill="none" stroke="#4a1a00" stroke-width="14" stroke-linecap="round"><path d="M160,334 C168,300 212,300 220,334"/><path d="M292,334 C300,300 344,300 352,334"/></g>'
          '<path d="M238,356 Q256,348 274,356 Q270,374 256,378 Q242,374 238,356Z" fill="#ff5d73"/><ellipse cx="250" cy="358" rx="6" ry="3" fill="#fff" fill-opacity=".9"/>'
          '<path d="M256,378 V388 M256,388 C248,410 222,408 218,390 M256,388 C264,410 290,408 294,390" fill="none" stroke="#4a1a00" stroke-width="8" stroke-linecap="round"/>'
          + cups + bubble(80, 452, 18) + bubble(436, 446, 24) + bubble(392, 484, 9))
    return tile(d, bg, fg, title='Metro.fy — Gato atigrado (Aero)')


def murcielago():
    # each wing is one hump of the "m"
    wing = ('M256,262 C246,176 204,128 128,66 C126,90 118,104 100,116 C52,150 22,230 8,338 C44,300 82,306 104,366 C120,322 156,318 180,376 C194,340 226,336 256,360 Z')
    head = mirror(226, [(236, 226, 218, 228, 202, 234), (190, 190, 162, 150, 134, 134), (122, 128, 116, 134, 116, 148),
                        (112, 196, 116, 244, 122, 280), (100, 392, 172, 440, 256, 440)])
    ear = 'M142,168 C162,190 176,216 182,244 C164,254 150,268 140,284 C134,246 134,204 142,168Z'
    pd, band, cups = phones(256, 330, 148, 40, cw=56, ch=114, col=('#f4ffe0', '#86ea2a'), dark='#2c6b08', ring='#ffffff', ring2='#4fd30a', bw=24)
    d = (lg('sky', [(0, '#0a0f45'), (.45, '#1b2f9a'), (.78, '#0f8fa8'), (1, '#27e6a4')])
         + rg('moon', [(0, '#f6ffd8', .95), (.5, '#a8ffe0', .45), (1, '#9affd8', 0)], 256, 200, 270)
         + lg('au1', [(0, '#39ff9d', 0), (.5, '#39ff9d', .8), (1, '#39c6ff', 0)], 0, 0, 512, 0)
         + lg('au2', [(0, '#a06bff', 0), (.5, '#5fe3ff', .7), (1, '#39ff9d', 0)], 0, 0, 512, 0)
         + rg('fur', [(0, '#dcc4ff'), (.4, '#a274fb'), (.8, '#6a35dd'), (1, '#4419b0')], 256, 300, 220, 230, 226)
         + lg('wg', [(0, '#7f58f2'), (.55, '#4a22b8'), (1, '#2b0f7c')], 0, 90, 0, 372)
         + lg('pink', [(0, '#ffc4ea'), (1, '#ff6fb8')], 0, 160, 0, 290)
         + rg('iris', [(0, '#0b0420'), (.6, '#12062e'), (.66, '#ffb300'), (1, '#ffe97a')], 0, 2, 32)
         + rg('ball', [(0, '#fff'), (1, '#cfd6ff')], 0, -4, 40)
         + rg('cheek', [(0, '#ff7fd0', .7), (1, '#ff7fd0', 0)], 0, 0, 28)
         + gel('fuF', '#16004e', ds=15, dy=-18, da=.6, ls=5, ly=9, la=.75, drop=('#00031c', .5, 12, 12)) + blur('b14', 14) + pd)
    wings = ''.join(f'<g transform="{t}"><g filter="url(#fuF)"><path d="{wing}" fill="url(#wg)"/></g>'
                    '<g fill="none" stroke="#c9b3ff" stroke-opacity=".5" stroke-width="6" stroke-linecap="round"><path d="M118,122 C100,190 98,270 104,346"/><path d="M130,118 C158,190 176,270 179,354"/></g></g>'
                    for t in ('', 'matrix(-1 0 0 1 512 0)'))
    bg = ('<rect width="512" height="512" fill="url(#sky)"/><rect width="512" height="512" fill="url(#moon)"/>'
          '<path d="M-20,430 C120,330 260,470 540,320 V420 C300,540 140,420 -20,500Z" fill="url(#au1)" filter="url(#b14)"/>'
          '<path d="M-20,380 C140,280 320,440 540,270 V310 C320,480 140,330 -20,420Z" fill="url(#au2)" filter="url(#b14)"/>'
          '<path d="M-20,446 C140,356 300,486 540,342" fill="none" stroke="#dcfff0" stroke-opacity=".75" stroke-width="4"/>'
          + ''.join(f'<circle cx="{x}" cy="{y}" r="{r}" fill="#fff"/>' for x, y, r in ((60, 74, 4), (112, 46, 2.5), (440, 58, 4), (478, 104, 2.5), (380, 40, 2.5), (256, 60, 3), (300, 34, 2)))
          + bubble(70, 442, 22, .9) + bubble(446, 440, 28, .9) + bubble(392, 482, 10, .9))
    eye = lambda x, s: (f'<g transform="translate({x} 324)"><circle r="40" fill="url(#ball)"/><circle cx="{3 * s}" cy="2" r="32" fill="url(#iris)"/><circle cx="{3 * s - 10}" cy="-10" r="11" fill="#fff"/><circle cx="{3 * s + 10}" cy="14" r="5" fill="#fff" fill-opacity=".85"/></g>')
    fg = (wings + band + f'<g filter="url(#fuF)"><path d="{head}" fill="url(#fur)"/></g>'
          f'<path d="{ear}" fill="url(#pink)"/><path d="{ear}" fill="url(#pink)" transform="matrix(-1 0 0 1 512 0)"/>'
          + eye(204, 1) + eye(308, -1)
          + '<g transform="translate(166 378)"><circle r="28" fill="url(#cheek)"/></g><g transform="translate(346 378)"><circle r="28" fill="url(#cheek)"/></g>'
          '<path d="M244,362 Q256,355 268,362 Q266,374 256,377 Q246,374 244,362Z" fill="#ff8fcb"/>'
          '<path d="M210,384 C230,408 282,408 302,384" fill="none" stroke="#1d0650" stroke-width="9" stroke-linecap="round"/>'
          '<path d="M225,395 l9,20 l10,-14Z M287,395 l-9,20 l-10,-14Z" fill="#fff"/>' + cups)
    return tile(d, bg, fg, title='Metro.fy — Murciélago (Aero)', ga=.26)


# ---------------------------------------------------------------- new ideas

MNOTE = 'M152,372 V128 L256,232 L360,128 V372'


def corchea():
    d = (rg('bgc', [(0, '#1d5a3a'), (.6, '#0c2a1c'), (1, '#06140e')], 256, 200, 380)
         + lg('gl', [(0, '#e6ff7a'), (.4, '#7bf03a'), (1, '#0fae4f')], 0, 90, 0, 430)
         + gel('gF', '#00502a', ds=11, dy=-13, da=.6, ls=4, ly=7, la=.95, drop=('#000', .5, 14, 14)) + blur('b6', 6))
    fg = ('<ellipse cx="256" cy="452" rx="170" ry="18" fill="#6dff9a" fill-opacity=".25" filter="url(#b6)"/>'
          '<g filter="url(#gF)" transform="translate(16 4)"><path d="' + MNOTE + '" fill="none" stroke="url(#gl)" stroke-width="50" stroke-linejoin="round" stroke-linecap="butt"/>'
          '<ellipse cx="122" cy="374" rx="62" ry="47" transform="rotate(-20 122 374)" fill="url(#gl)"/><ellipse cx="330" cy="374" rx="62" ry="47" transform="rotate(-20 330 374)" fill="url(#gl)"/></g>'
          '<g fill="#fff" fill-opacity=".75" transform="translate(16 4)"><ellipse cx="102" cy="356" rx="22" ry="10" transform="rotate(-28 102 356)"/><ellipse cx="310" cy="356" rx="22" ry="10" transform="rotate(-28 310 356)"/></g>')
    return tile(d, '<rect width="512" height="512" fill="url(#bgc)"/>', fg, gloss=False, title='Metro.fy — Corchea')


def lineas(bg='#0c1210', cols=('#1fe07a', '#b6f23c', '#23c9d6'), w=25, knob=None):
    return tile('', f'<rect width="512" height="512" fill="{bg}"/>', lineas_body(bg, cols, w, knob), gloss=False, title='Metro.fy — Líneas')


def lineas_body(bg, cols, w=25, knob='#f3f7f4', gap=11):
    c1, c2, cy, yb = 178, 334, 214, 404
    rs = (112, 78, 44)
    o = ''
    def arch(cx, order):
        s = ''
        for r, c in zip(rs, order):
            s += f'<path d="M{cx - r},{yb} V{cy} A{r},{r} 0 0 1 {cx + r},{cy} V{yb}" fill="none" stroke="{c}" stroke-width="{w}" stroke-linecap="round"/>'
        return s
    o += arch(c1, cols)
    # second arch passes over the first one: knock out, then draw
    for r in rs:
        o += f'<path d="M{c2 - r},{cy + 4} V{cy} A{r},{r} 0 0 1 {c2 + r},{cy}" fill="none" stroke="{bg}" stroke-width="{w + gap * 2 - 4}"/>'
    o += arch(c2, tuple(reversed(cols)))
    if knob:
        o += (f'<rect x="{c2 + 44 - 25}" y="306" width="118" height="50" rx="25" fill="{knob}" stroke="{bg}" stroke-width="12"/>')
    return o


def metronomo(bg='#ff6a3d', ink='#1a1410', needle='#fff4df', bob='#fff4df'):
    return tile('', f'<rect width="512" height="512" fill="{bg}"/>', metro_body(ink, needle, bob, bg), gloss=False, title='Metro.fy — Metrónomo')


def metro_body(ink, needle, bob, bg):
    # the needle sits behind the letter so the "M" stays whole
    return (f'<path d="M256,340 L322,72" stroke="{needle}" stroke-width="20" stroke-linecap="round"/>'
            f'<circle cx="308.5" cy="127" r="31" fill="{bob}"/>'
            f'<path d="M146,184 L256,350 L366,184 L424,420 H312 L256,366 L200,420 H88 Z" fill="{ink}" stroke="{ink}" stroke-width="36" stroke-linejoin="round"/>')


def casete():
    d = (lg('bgk', [(0, '#ff5fa8'), (.5, '#ff9ec4'), (1, '#ffe6d2')])
         + rg('sun', [(0, '#fff', .9), (1, '#fff', 0)], 256, 380, 260)
         + lg('pl', [(0, '#c8fff6', .92), (.45, '#4be3d2', .82), (1, '#0aa6b4', .9)], 0, 120, 0, 400)
         + lg('lb', [(0, '#ffffff'), (1, '#e3f7f4')], 0, 150, 0, 330)
         + lg('ml', [(0, '#ff4f9a'), (1, '#e01e72')], 0, 170, 0, 330)
         + rg('reel', [(0, '#fff'), (.6, '#eafffb'), (1, '#9adfd8')], 0, 0, 32)
         + gel('kF', '#00545e', ds=14, dy=-16, da=.55, ls=5, ly=8, la=1, drop=('#7a1040', .4, 14, 16)) + blur('b10', 10))
    reel = lambda x, a: (f'<g transform="translate({x} 256) rotate({a})"><circle r="33" fill="url(#reel)"/><circle r="33" fill="none" stroke="#0b7d86" stroke-width="5"/>'
                         + ''.join(f'<rect x="-4.5" y="-28" width="9" height="13" rx="3" fill="#0b7d86" transform="rotate({k * 60})"/>' for k in range(6)) + '</g>')
    fg = ('<g transform="rotate(-8 256 256)"><g filter="url(#kF)"><rect x="52" y="118" width="408" height="276" rx="34" fill="url(#pl)"/></g>'
          '<path d="M150,394 L172,338 H340 L362,394Z" fill="#0aa6b4" fill-opacity=".55"/><circle cx="206" cy="370" r="8" fill="#fff" fill-opacity=".85"/><circle cx="306" cy="370" r="8" fill="#fff" fill-opacity=".85"/>'
          '<rect x="80" y="144" width="352" height="180" rx="20" fill="url(#lb)"/>'
          '<path d="M108,324 V248 A74,74 0 0 1 256,248 V324 M256,324 V248 A74,74 0 0 1 404,248 V324" fill="none" stroke="url(#ml)" stroke-width="30"/>'
          + reel(182, 12) + reel(330, 40)
          + ''.join(f'<circle cx="{x}" cy="{y}" r="6" fill="#fff" fill-opacity=".85"/>' for x, y in ((74, 138), (438, 138), (74, 374), (438, 374)))
          + '<path d="M70,130 H442 C450,130 448,176 430,186 C320,226 180,190 64,246 V148 C64,136 62,130 70,130Z" fill="#fff" fill-opacity=".34"/></g>')
    bg = ('<rect width="512" height="512" fill="url(#bgk)"/><rect width="512" height="512" fill="url(#sun)"/>' + bubble(80, 66, 26) + bubble(442, 72, 16) + bubble(440, 446, 32) + bubble(92, 454, 16) + bubble(256, 52, 10))
    return tile(d, bg, fg, title='Metro.fy — Casete')


ICONS = dict(rana=rana, conejo=conejo, gato=gato, murcielago=murcielago, corchea=corchea, lineas=lineas, metronomo=metronomo, casete=casete)
