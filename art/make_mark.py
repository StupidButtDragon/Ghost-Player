"""Draws art/mark.svg: the ghost watching TV, bold enough to read as a 48 px app icon. art/make_logo.py puts it in the logo, icon and banner."""
import os
HERE = os.path.dirname(os.path.abspath(__file__))

GHOST = ("M150,34 C226,34 272,92 274,170 C275,232 268,276 288,326 C294,342 306,352 318,358 C296,374 268,366 254,348 "
         "C250,378 230,398 204,404 C196,388 186,380 176,378 C168,404 146,420 118,420 C118,402 110,390 98,384 "
         "C84,396 62,398 44,386 C36,380 32,370 32,358 C36,300 26,240 26,170 C28,92 74,34 150,34 Z")
CABLE = "M118,396 C104,470 190,484 270,474 C330,466 356,462 366,410"
TV = (228, 208, 268, 214)  # x, y, w, h
x, y, w, h = TV
rows = [(0, (.20, .48, .20)), (1, (.38, .20, .30)), (2, (.24, .24, .40))]
sx, sy, sw, sh = x + 24, y + 24, w - 74, h - 48
guide = ""
for r, cols in rows:
    cx = sx + 14
    for i, c in enumerate(cols):
        cw = c * (sw - 28 - 16) / sum(cols)
        guide += f'<rect x="{cx:.1f}" y="{sy + 16 + r * 46}" width="{cw:.1f}" height="34" rx="6" fill="{"#ffffff" if (r, i) == (1, 0) else "#0b5b62"}" opacity="{1 if (r, i) == (1, 0) else .72}"/>'
        cx += cw + 8

svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">
<defs>
<radialGradient id="mg" cx="180" cy="130" r="330" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="#eafffd"/><stop offset=".35" stop-color="#8ff7f1"/><stop offset=".72" stop-color="#35cfd0"/><stop offset="1" stop-color="#128791"/></radialGradient>
<linearGradient id="mt" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#52666b"/><stop offset=".35" stop-color="#26343a"/><stop offset="1" stop-color="#131c20"/></linearGradient>
<linearGradient id="ms" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#a8fffa"/><stop offset="1" stop-color="#2cc9c9"/></linearGradient>
<filter id="mb" x="-40%" y="-40%" width="180%" height="180%"><feGaussianBlur stdDeviation="13"/></filter>
<filter id="mn" x="-40%" y="-40%" width="180%" height="180%"><feGaussianBlur stdDeviation="7"/></filter>
<clipPath id="mc"><path d="{GHOST}"/></clipPath>
</defs>
<path d="{GHOST}" fill="#25e0da" opacity=".55" filter="url(#mb)"/>
<g fill="none" stroke-linecap="round"><path d="{CABLE}" stroke="#06343a" stroke-width="25"/><path d="{CABLE}" stroke="#3fd9d7" stroke-width="13"/></g>
<path d="{GHOST}" fill="url(#mg)" stroke="#06343a" stroke-width="7" stroke-linejoin="round"/>
<g clip-path="url(#mc)"><path d="M60,140 C52,220 66,290 58,350" stroke="#ffffff" stroke-width="13" stroke-linecap="round" opacity=".55" fill="none"/>
<path d="{GHOST}" fill="none" stroke="#ffffff" stroke-width="16" opacity=".5" filter="url(#mn)"/></g>
<g stroke-linecap="round" fill="none"><path d="M352,214 L306,132 M376,214 L440,124" stroke="#06343a" stroke-width="19"/><path d="M352,214 L306,132 M376,214 L440,124" stroke="#6d868b" stroke-width="9"/></g>
<g fill="#8ff7f1" stroke="#06343a" stroke-width="5"><circle cx="306" cy="130" r="13"/><circle cx="440" cy="122" r="13"/></g>
<path d="M276,412 L262,446 M448,412 L462,446" stroke="#06343a" stroke-width="22" stroke-linecap="round"/><path d="M276,412 L262,446 M448,412 L462,446" stroke="#4a5d62" stroke-width="10" stroke-linecap="round"/>
<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="34" fill="url(#mt)" stroke="#06343a" stroke-width="7"/>
<rect x="{x + 6}" y="{y + 6}" width="{w - 12}" height="{h - 12}" rx="28" fill="none" stroke="#8ff7f1" stroke-width="3" opacity=".55"/>
<rect x="{sx}" y="{sy}" width="{sw}" height="{sh}" rx="22" fill="#5ff0ea" opacity=".9" filter="url(#mn)"/>
<rect x="{sx}" y="{sy}" width="{sw}" height="{sh}" rx="22" fill="url(#ms)" stroke="#06343a" stroke-width="5"/>
{guide}
<g fill="#8ff7f1"><circle cx="{x + w - 25}" cy="{y + 52}" r="11"/><circle cx="{x + w - 25}" cy="{y + 88}" r="11"/></g>
<g stroke="#7e969b" stroke-width="6" stroke-linecap="round"><path d="M{x + w - 34},{y + 126} H{x + w - 16} M{x + w - 34},{y + 142} H{x + w - 16} M{x + w - 34},{y + 158} H{x + w - 16}"/></g>
<g fill="#04191c"><ellipse cx="164" cy="148" rx="21" ry="31" transform="rotate(4 164 148)"/><ellipse cx="228" cy="152" rx="17" ry="29" transform="rotate(4 228 152)"/></g>
<g fill="#ffffff"><circle cx="172" cy="160" r="8"/><circle cx="235" cy="163" r="7"/></g>
<path d="M178,206 C188,222 206,222 214,207" stroke="#04191c" stroke-width="10" stroke-linecap="round" fill="none"/>
</svg>
'''
open(os.path.join(HERE, "mark.svg"), "w").write(svg)
