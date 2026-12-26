"""Minimal marks. Each returns (body, bbox) with `a` = main colour, `b` = accent, `k` = background (knock-out)."""
from lib import mirror


def rana(a, b, k):
    # lowercase "m": two eye humps on a wide jaw, two arches underneath
    body = ('M256,206 C246,150 214,112 170,112 C122,112 88,150 90,200 C66,232 54,270 54,312 V396 A30,30 0 0 0 84,426 H104 A30,30 0 0 0 134,396'
            ' A30,34 0 0 1 194,396 A30,30 0 0 0 224,426 H288 A30,30 0 0 0 318,396 A30,34 0 0 1 378,396 A30,30 0 0 0 408,426 H428 A30,30 0 0 0 458,396 V312'
            ' C458,270 446,232 422,200 C424,150 390,112 342,112 C298,112 266,150 256,206 Z')
    return (f'<path d="{body}" fill="{a}"/><circle cx="170" cy="192" r="46" fill="{k}"/><circle cx="342" cy="192" r="46" fill="{k}"/>'
            f'<circle cx="181" cy="196" r="22" fill="{a}"/><circle cx="331" cy="196" r="22" fill="{a}"/>'
            f'<path d="M130,276 C176,338 336,338 382,276" fill="none" stroke="{k}" stroke-width="18" stroke-linecap="round"/>'
            f'<rect x="18" y="246" width="62" height="116" rx="31" fill="{b}" stroke="{k}" stroke-width="14"/><rect x="432" y="246" width="62" height="116" rx="31" fill="{b}" stroke="{k}" stroke-width="14"/>'), (11, 112, 490, 314)


def conejo(a, b, k):
    p = 'M132,330 V122 A62,62 0 0 1 256,122 V236 M256,122 A62,62 0 0 1 380,122 V330 A124,112 0 0 1 132,330'
    return (f'<path d="{p}" fill="none" stroke="{a}" stroke-width="38" stroke-linecap="round" stroke-linejoin="round"/>'
            f'<circle cx="208" cy="322" r="17" fill="{a}"/><circle cx="304" cy="322" r="17" fill="{a}"/>'
            f'<path d="M238,358 H274 L256,378Z" fill="{b}" stroke="{b}" stroke-width="12" stroke-linejoin="round"/>'
            f'<rect x="92" y="270" width="66" height="116" rx="33" fill="{b}" stroke="{k}" stroke-width="14"/><rect x="354" y="270" width="66" height="116" rx="33" fill="{b}" stroke="{k}" stroke-width="14"/>'), (85, 41, 342, 420)


def gato(a, b, k):
    # capital "M" whose outer tips are the ears; the face sits in the lower counter
    m = 'M112,408 V112 L256,256 L400,112 V408'
    return (f'<path d="{m}" fill="none" stroke="{a}" stroke-width="64" stroke-linejoin="round" stroke-linecap="round"/>'
            f'<g fill="none" stroke="{a}" stroke-width="18" stroke-linecap="round"><path d="M172,336 C178,312 212,312 218,336"/><path d="M294,336 C300,312 334,312 340,336"/></g>'
            f'<path d="M240,368 H272 L256,386Z" fill="{b}" stroke="{b}" stroke-width="12" stroke-linejoin="round"/>'
            f'<rect x="48" y="262" width="62" height="116" rx="31" fill="{b}" stroke="{k}" stroke-width="14"/><rect x="402" y="262" width="62" height="116" rx="31" fill="{b}" stroke="{k}" stroke-width="14"/>'), (41, 80, 430, 360)


def murcielago(a, b, k):
    # two wing humps = "m"; round head in front
    wings = mirror(250, [(246, 176, 204, 132, 126, 78), (124, 100, 116, 112, 100, 122), (54, 154, 28, 236, 16, 366), (50, 326, 84, 330, 106, 390),
                         (122, 350, 156, 338, 186, 362), (206, 360, 236, 350, 256, 350)])
    head = mirror(262, [(240, 262, 226, 264, 214, 268), (206, 234, 190, 208, 172, 192), (163, 186, 159, 192, 159, 203), (155, 242, 159, 274, 164, 300), (152, 374, 202, 410, 256, 410)])
    return (f'<path d="{wings}" fill="{a}" stroke="{a}" stroke-width="10" stroke-linejoin="round"/>'
            f'<path d="{head}" fill="{b}" stroke="{k}" stroke-width="28" stroke-linejoin="round" paint-order="stroke"/>'
            f'<circle cx="221" cy="322" r="18" fill="{k}"/><circle cx="291" cy="322" r="18" fill="{k}"/>'
            f'<path d="M226,362 C240,376 272,376 286,362" fill="none" stroke="{k}" stroke-width="13" stroke-linecap="round"/>'
            f'<rect x="124" y="288" width="48" height="86" rx="25" fill="{a}" stroke="{k}" stroke-width="13"/><rect x="340" y="288" width="48" height="86" rx="25" fill="{a}" stroke="{k}" stroke-width="13"/>'), (11, 72, 490, 352)


def corchea(a, b, k):
    return (f'<path d="M168,376 V128 L272,232 L376,128 V376" fill="none" stroke="{a}" stroke-width="50" stroke-linejoin="round"/>'
            f'<ellipse cx="138" cy="378" rx="62" ry="47" transform="rotate(-20 138 378)" fill="{b}"/><ellipse cx="346" cy="378" rx="62" ry="47" transform="rotate(-20 346 378)" fill="{b}"/>'), (76, 100, 330, 328)


def lineas(a, b, k):
    # two lines instead of three so it survives at 16-24 px
    c1, c2, cy, yb, w = 173, 339, 206, 400, 40
    def arch(cx, cols):
        return ''.join(f'<path d="M{cx - r},{yb} V{cy} A{r},{r} 0 0 1 {cx + r},{cy} V{yb}" fill="none" stroke="{c}" stroke-width="{w}" stroke-linecap="round"/>' for r, c in zip((112, 54), cols))
    gap = ''.join(f'<path d="M{c2 - r},{cy + 4} V{cy} A{r},{r} 0 0 1 {c2 + r},{cy}" fill="none" stroke="{k}" stroke-width="{w + 32}"/>' for r in (112, 54))
    return arch(c1, (a, b)) + gap + arch(c2, (b, a)), (41, 74, 430, 346)


def metronomo(a, b, k):
    from icons import metro_body
    return metro_body(a, b, b, k), (70, 62, 372, 376)


def casete(a, b, k):
    b = k if b == a else b
    return (f'<rect x="48" y="112" width="416" height="288" rx="52" fill="{a}"/>'
            f'<path d="M116,342 V252 A70,70 0 0 1 256,252 V342 M256,342 V252 A70,70 0 0 1 396,252 V342" fill="none" stroke="{k}" stroke-width="34" stroke-linecap="round"/>'
            f'<circle cx="186" cy="262" r="24" fill="{b}"/><circle cx="326" cy="262" r="24" fill="{b}"/>'), (48, 112, 416, 288)


MARKS = dict(rana=rana, conejo=conejo, gato=gato, murcielago=murcielago, corchea=corchea, lineas=lineas, metronomo=metronomo, casete=casete)
