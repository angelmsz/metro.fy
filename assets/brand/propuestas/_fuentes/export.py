"""One process, resumable: every file is written as soon as it is ready; existing icon PNGs are kept."""
import pathlib, sys, time
from icons import ICONS
from lockups import CFG, lockup, mark, png
DST = pathlib.Path(sys.argv[1]); FORCE = set(sys.argv[2:])
for i, n in enumerate(CFG, 1):
    t = time.time(); d = DST / f'{i:02d}-{n}'; d.mkdir(parents=True, exist_ok=True)
    w = lambda f, s: (d / f).write_text(s, encoding='utf-8', newline='\n')
    ico = ICONS[n](); w('icono.svg', ico)
    for m, es in (('dark', 'fondo-oscuro'), ('light', 'fondo-claro')):
        w(f'mini-{es}.svg', mark(n, m)); w(f'logo-{es}.svg', lockup(n, m))
    w('mini-mono.svg', mark(n, 'light', '#111815')); w('logo-mono.svg', lockup(n, 'light', '#111815'))
    if n in FORCE or not (d / 'icono.png').exists():
        png(ico, 512).save(d / 'icono.png', optimize=True)
    print(n, f'{time.time() - t:.1f}s', flush=True)
