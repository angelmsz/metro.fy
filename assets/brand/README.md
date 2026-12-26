# Marca de Metro.fy

![Metro.fy](github/cabecera.svg)

**La idea.** La M es un metrónomo: metro + ritmo. La aguja es lo único que se mueve, y por eso lleva siempre el color de acento.

**El código abierto.** Cuando la aguja oscila deja un abanico: muchas ramas que salen de la misma raíz, cada una con su nodo, como las ramas de Git. Una va en crema: la tuya. Es el recurso gráfico para cabeceras y carteles.

**Lema.** «Open source music, at your own tempo.» En español: «Música de código abierto, a tu ritmo.»

## Qué archivo usar

| Para | Archivo |
|---|---|
| Fondo oscuro, claro o naranja | `logo/logo-fondo-*.svg` (o `.png`) |
| Un solo color | `logo/logo-negro.svg`, `logo/logo-blanco.svg` |
| Solo la M | `simbolo/simbolo-*.svg` |
| Solo la M a 32 px o menos | `simbolo/simbolo-*-pequeno.svg` (aguja más gruesa y V más abierta) |
| Avatar o icono general | `icono/icono-512.png`, `icono/icono-cuadrado-512.png` |
| Cabecera del README | `github/cabecera.svg` |
| Vista previa al compartir el repo | `github/social-preview.png` (GitHub: Settings → General → Social preview) |
| Android | `android/res/` |
| iOS | `ios/AppIcon.png` |
| Windows y macOS | `escritorio/logo.ico`, `escritorio/logo.icns` |

## Color

| Nombre | Hex | Uso |
|---|---|---|
| Naranja | `#FF6A3D` | Color principal, botones y acento sobre oscuro |
| Naranja sobre claro | `#FF5A28` | Aguja y punto del logo en fondo claro |
| Naranja texto | `#C2380C` | Enlaces y texto naranja en fondo claro |
| Naranja sombra | `#F2552A` | Ramas del abanico sobre naranja |
| Tinta | `#1A1410` | Texto y M sobre naranja o claro |
| Crema | `#FFF4DF` | Aguja y punto sobre naranja u oscuro |
| Noche | `#120E0B` | Fondo oscuro |
| Superficie / superficie alta | `#1E1814` / `#2B231D` | Tarjetas y menús en oscuro |
| Nieve | `#F6F2EC` | Texto en oscuro |
| Texto secundario | `#B9ADA0` | Texto secundario en oscuro |
| Papel | `#FAF6F0` | Fondo claro |

Sobre naranja, el texto va siempre en tinta (contraste 6,4:1). El blanco sobre naranja se queda en 2,8:1 y no se lee bien.

## Tipografía

[Bricolage Grotesque](https://fonts.google.com/specimen/Bricolage+Grotesque) (gratuita, licencia OFL). ExtraBold 800 para títulos y SemiBold 600 para frases cortas. En los logos el texto ya está convertido a trazos.

## Reglas

- Deja alrededor del logo un espacio libre como el ancho de la «o».
- La aguja no cambia de ángulo dentro del logo. Solo oscila en el abanico.
- No pongas degradados, sombras ni contornos, y no uses el verde de Spotify.
- En texto corrido se escribe **Metro.fy**.

## Android

`android/res/` añade recursos nuevos (`ic_launcher_metrofy`, `ic_notification_metrofy`, `tv_banner_metrofy`) y no pisa los de Metrolist. Para activarlo, copia la carpeta en `androidApp/src/main/res/` y apunta a esos nombres en `AndroidManifest.xml`.

## Regenerar

```sh
pip install uharfbuzz fonttools resvg-py pillow
python assets/brand/_fuentes/brand.py ruta/a/BricolageGrotesque.ttf
```
