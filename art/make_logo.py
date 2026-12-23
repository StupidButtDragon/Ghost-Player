"""Writes the Ghost Cable TV logo SVGs. Letters are outlines of the app's Inter, so nothing needs the font afterwards.
Needs: pip install fonttools. Then run art/render.sh."""
import math
import os
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen

HERE = os.path.dirname(os.path.abspath(__file__))
font = TTFont(os.path.join(HERE, "../app/src/main/res/font/inter.ttf"))
if "fvar" in font:
    axes = {a.axisTag: a.defaultValue for a in font["fvar"].axes}
    axes["wght"] = 700
    font = instantiateVariableFont(font, axes)
glyphs, cmap, upm = font.getGlyphSet(), font.getBestCmap(), font["head"].unitsPerEm

def word(text, x, y, size):
    pen, k = SVGPathPen(glyphs, lambda v: f"{v:.2f}".rstrip("0").rstrip(".")), size / upm
    for ch in text:
        g = cmap[ord(ch)]
        glyphs[g].draw(TransformPen(pen, (k, 0, 0, -k, x, y)))
        x += (glyphs[g].width - upm * .02) * k
    return pen.getCommands(), x

def ball(x, y, r):
    return f"M{x-r:.2f},{y:.2f}a{r},{r},0,1,0,{2*r},0a{r},{r},0,1,0,{-2*r},0Z"

def rod(x1, y1, x2, y2, w):
    n = math.hypot(x2 - x1, y2 - y1)
    dx, dy = (y2 - y1) / n * w / 2, -(x2 - x1) / n * w / 2
    # Anticlockwise like ball(), so a rod and its tip merge instead of cutting a hole.
    return f"M{x1-dx:.2f},{y1-dy:.2f}L{x2-dx:.2f},{y2-dy:.2f}L{x2+dx:.2f},{y2+dy:.2f}L{x1+dx:.2f},{y1+dy:.2f}Z"

# A ghost with a TV aerial, 130 x 190 units: [ghost, aerial].
def mark(x, y, s):
    c, top, foot, r = x + 65*s, y + 48*s, y + 172*s, 58*s
    w = 2 * r / 3
    # Body clockwise, eyes anticlockwise, so the eyes are holes under the default fill rule.
    feet = "".join(f"q{-w/4:.2f},{18*s:.2f},{-w/2:.2f},{18*s:.2f}t{-w/2:.2f},{-18*s:.2f}" for _ in range(3))
    body = f"M{c-r:.2f},{top+r:.2f}a{r:.2f},{r:.2f},0,0,1,{2*r:.2f},0V{foot:.2f}{feet}Z"
    eyes = ball(c - 21*s, top + 56*s, 10.5*s) + ball(c + 21*s, top + 56*s, 10.5*s)
    aerial = "".join(rod(c + d*6*s, top + 4*s, c + d*40*s, y + 12*s, 8*s) + ball(c + d*40*s, y + 12*s, 11*s) for d in (-1, 1))
    return [body + eyes, aerial]

def shapes(x, y, s, name, accent):
    a, end = word("Ghost Cable", x + 160*s, y + 160*s, 160*s)
    b, end = word("TV", end + 32*s, y + 160*s, 160*s)
    out = zip(mark(x, y, s) + [a, b], (name, accent, name, accent))
    return "".join(f'<path d="{d}" fill="{c}"/>' for d, c in out), end

# Two lines beside the ghost, for the corners of the app's screens.
def stacked(name, accent):
    a, e1 = word("Ghost", 156, 98, 106)
    b, e2 = word("Cable", 156, 188, 106)
    c, e2 = word("TV", e2 + 20, 188, 106)
    out = zip(mark(0, 0, 1) + [a + b, c], (name, accent, name, accent))
    return "".join(f'<path d="{d}" fill="{c}"/>' for d, c in out), max(e1, e2)

def save(name, w, h, body):
    open(os.path.join(HERE, name), "w").write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w:g} {h:g}">{body}</svg>\n')

LIGHT, GLOW, INK, LEAF = "#f4f1ff", "#7df0b4", "#1a1233", "#0b7a4b"
BG = ('<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#4b3a8c"/>'
      '<stop offset="1" stop-color="#120c26"/></linearGradient></defs><rect width="{0}" height="{1}" fill="url(#g)"/>')

body, end = shapes(0, 0, 1, LIGHT, GLOW)
W, H = round(end) + 2, 200
save("logo.svg", W, H, body)
body, end = stacked(LIGHT, GLOW)
save("logo_stacked.svg", round(end) + 2, H, body)
save("logo_stacked_on_light.svg", round(end) + 2, H, stacked(INK, LEAF)[0])
s = 960 / W
save("banner.svg", 1280, 720, BG.format(1280, 720) + shapes(160, 360 - 100*s, s, LIGHT, GLOW)[0])
s = 1.95
save("launcher.svg", 512, 512, BG.format(512, 512) + "".join(f'<path d="{d}" fill="{c}"/>' for d, c in zip(mark(256 - 65*s, 256 - 97*s, s), (LIGHT, GLOW))))
print("wordmark", W, "x", H)
