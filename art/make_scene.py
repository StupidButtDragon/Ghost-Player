"""Draws art/ghost_watching_tv.svg: the ghost from art/badge.png, plugged in and watching the guide on an old TV."""
import os, random
HERE = os.path.dirname(os.path.abspath(__file__))
random.seed(4)

BODY = ("M330,86 C392,78 440,122 446,186 C450,232 440,268 452,312 C458,338 474,356 492,366 C468,376 446,370 432,356 "
        "C432,392 440,418 458,438 C430,440 410,424 402,402 C388,446 352,478 306,496 C250,518 200,532 176,580 "
        "C164,540 176,506 202,478 C172,484 146,500 130,528 C124,484 146,446 186,424 C162,422 142,428 122,442 "
        "C134,404 166,384 206,376 C236,340 226,300 224,254 C218,160 262,94 330,86 Z")
FOLDS = ["M262,250 C256,320 268,366 226,420 C202,450 190,468 182,520", "M300,300 C306,372 280,420 240,452 C214,474 200,500 186,540",
         "M346,320 C350,384 318,430 270,466", "M390,300 C392,350 378,392 340,432", "M424,250 C424,300 430,330 446,350",
         "M250,170 C246,206 246,226 250,250"]
WISPS = ["M150,300 C172,292 184,272 186,246 C158,254 144,274 150,300Z", "M100,372 C124,372 142,358 150,336 C122,336 104,350 100,372Z",
         "M196,196 C208,188 214,172 212,156 C196,164 190,180 196,196Z", "M92,470 C104,466 112,454 112,440 C98,446 90,456 92,470Z",
         "M476,300 C492,294 500,280 500,264 C484,270 474,284 476,300Z", "M170,118 C180,112 186,100 184,88 C172,94 166,106 170,118Z"]
CABLES = ["M182,560 C190,640 330,664 470,640 C600,618 650,640 742,612", "M180,566 C210,684 400,676 520,654 C640,632 690,640 760,600",
          "M190,552 C236,628 400,640 560,622 C650,612 700,618 730,596", "M178,560 C220,712 470,694 600,662 C690,640 720,634 770,606"]

def cable(d, w=17):
    return (f'<path d="{d}" stroke="#020506" stroke-width="{w+4}"/><path d="{d}" stroke="#10191c" stroke-width="{w}"/>'
            f'<path d="{d}" stroke="#4a6468" stroke-width="{w*.22:.1f}" transform="translate(-1,-4)" opacity=".8"/>'
            f'<path d="{d}" stroke="#38e8e0" stroke-width="{w*.12:.1f}" transform="translate(1,6)" opacity=".45"/>')

def guide():
    out, y = [], 0
    for r in range(6):
        x = 58
        out.append(f'<rect x="0" y="{y}" width="50" height="27" rx="4" fill="#bffffa" opacity=".75"/>')
        while x < 290:
            w = min(random.choice([54, 76, 98, 124]), 296 - x)
            if w > 16: out.append(f'<rect x="{x}" y="{y}" width="{w}" height="27" rx="4" fill="{"#f2ffff" if (r, x) == (2, 58) else "#5ff0ea"}" opacity="{1 if (r, x) == (2, 58) else random.choice([.28, .4, .52])}"/>')
            x += w + 6
        y += 34
    return "".join(out)

svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 720">
<defs>
<radialGradient id="body" cx="350" cy="190" r="380" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="#d4fffb"/><stop offset=".3" stop-color="#7ff3ee"/><stop offset=".62" stop-color="#2fbfc2"/><stop offset="1" stop-color="#0e6f78"/></radialGradient>
<linearGradient id="metal" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#3d4c50"/><stop offset=".25" stop-color="#1b2427"/><stop offset=".7" stop-color="#0c1113"/><stop offset="1" stop-color="#2a3639"/></linearGradient>
<linearGradient id="inner" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#0a0f11"/><stop offset="1" stop-color="#1d282b"/></linearGradient>
<radialGradient id="screen" cx=".45" cy=".45" r=".75"><stop offset="0" stop-color="#14737a"/><stop offset=".7" stop-color="#073a41"/><stop offset="1" stop-color="#031a1e"/></radialGradient>
<radialGradient id="pool"><stop offset="0" stop-color="#2ff0e8" stop-opacity=".42"/><stop offset="1" stop-color="#2ff0e8" stop-opacity="0"/></radialGradient>
<filter id="b6" x="-40%" y="-40%" width="180%" height="180%"><feGaussianBlur stdDeviation="6"/></filter>
<filter id="b3" x="-40%" y="-40%" width="180%" height="180%"><feGaussianBlur stdDeviation="2.4"/></filter>
<filter id="b26" x="-60%" y="-60%" width="220%" height="220%"><feGaussianBlur stdDeviation="24"/></filter>
<clipPath id="c"><path d="{BODY}"/></clipPath>
</defs>
<ellipse cx="330" cy="330" rx="330" ry="330" fill="url(#pool)"/><ellipse cx="740" cy="360" rx="260" ry="300" fill="url(#pool)"/>
<ellipse cx="500" cy="664" rx="440" ry="44" fill="#000" opacity=".55" filter="url(#b6)"/>
<g fill="none" stroke-linecap="round">{"".join(cable(c) for c in CABLES[:2])}</g>

<g stroke-linecap="round"><path d="M730,214 L672,96" stroke="#5c7074" stroke-width="7"/><path d="M762,214 L846,82" stroke="#5c7074" stroke-width="7"/>
<g fill="#7ff3ee"><circle cx="672" cy="94" r="20" opacity=".5" filter="url(#b6)"/><circle cx="846" cy="80" r="20" opacity=".5" filter="url(#b6)"/><circle cx="672" cy="94" r="9"/><circle cx="846" cy="80" r="9"/></g></g>
<path d="M584,212 H904 L952,258 V552 L904,598 H584 L540,552 V258 Z" fill="url(#metal)" stroke="#5a7075" stroke-width="2.5"/>
<path d="M600,232 H890 L930,270 V540 L890,578 H600 L562,540 V270 Z" fill="url(#inner)" stroke="#000" stroke-width="2"/>
<g stroke="#38e8e0" fill="none"><path d="M600,232 H890 L930,270 V540 L890,578 H600 L562,540 V270 Z" stroke-width="7" opacity=".5" filter="url(#b6)"/><path d="M562,330 V270 L600,232 H664 M930,480 V540 L890,578 H820" stroke-width="2.5"/></g>
<path d="M620,598 L604,632 H650 L660,598 Z M830,598 L840,632 H886 L870,598 Z" fill="#141c1f" stroke="#45585c" stroke-width="2"/>
<rect x="582" y="256" width="328" height="244" rx="26" fill="url(#screen)" stroke="#010405" stroke-width="5"/>
<g transform="translate(598,280)">{guide()}</g>
<rect x="582" y="256" width="328" height="244" rx="26" fill="none" stroke="#6ff5ef" stroke-width="10" opacity=".35" filter="url(#b6)"/>
<path d="M596,276 C660,262 760,262 800,266 C730,300 640,330 592,400 Z" fill="#fff" opacity=".09"/>
<g><circle cx="620" cy="538" r="17" fill="#1b2528" stroke="#5b7175" stroke-width="2.5"/><path d="M620,538 L630,527" stroke="#7ff3ee" stroke-width="4" stroke-linecap="round"/><circle cx="668" cy="538" r="17" fill="#1b2528" stroke="#5b7175" stroke-width="2.5"/><path d="M668,538 L660,526" stroke="#7ff3ee" stroke-width="4" stroke-linecap="round"/>
<g stroke="#2c3a3e" stroke-width="5" stroke-linecap="round"><path d="M716,528 H850 M716,539 H850 M716,550 H850"/></g><circle cx="882" cy="538" r="11" fill="#7ff3ee" opacity=".6" filter="url(#b6)"/><circle cx="882" cy="538" r="5.5" fill="#d4fffb"/></g>

<path d="{BODY}" fill="#25e0da" opacity=".7" filter="url(#b26)"/>
<path d="{BODY}" fill="url(#body)"/>
<g clip-path="url(#c)"><path d="{BODY}" fill="none" stroke="#eaffff" stroke-width="20" opacity=".6" filter="url(#b6)"/>
<g fill="none" stroke-linecap="round"><g stroke="#0a7f88" stroke-width="16" opacity=".5" filter="url(#b6)">{"".join(f'<path d="{d}" transform="translate(12,6)"/>' for d in FOLDS)}</g><g stroke="#e2fffd" stroke-width="7" opacity=".8" filter="url(#b3)">{"".join(f'<path d="{d}"/>' for d in FOLDS)}</g></g></g>
<path d="{BODY}" fill="none" stroke="#c9fffb" stroke-width="2.5" opacity=".9"/>
<g fill="#021316"><ellipse cx="350" cy="172" rx="17" ry="25" transform="rotate(8 350 172)"/><ellipse cx="410" cy="176" rx="14" ry="23" transform="rotate(6 410 176)"/><ellipse cx="384" cy="232" rx="17" ry="22" transform="rotate(4 384 232)"/></g>
<g fill="#8ffaf5"><circle cx="355" cy="164" r="4.5"/><circle cx="414" cy="168" r="4"/></g>
<g fill="#5ff0ea"><g opacity=".7" filter="url(#b6)">{"".join(f'<path d="{w}"/>' for w in WISPS)}</g>{"".join(f'<path d="{w}"/>' for w in WISPS)}</g>

<g fill="none" stroke-linecap="round">{"".join(cable(c, 15) for c in CABLES[2:])}<path d="M182,566 C200,618 262,650 340,662" stroke="#7ff3ee" stroke-width="9" opacity=".8" filter="url(#b6)"/><path d="M182,566 C200,618 262,650 340,662" stroke="#bffffa" stroke-width="3"/></g>
<g transform="translate(410,640) rotate(-14)"><path d="M-214,-38 C-170,34 -90,10 0,0" stroke="#020506" stroke-width="20" fill="none"/><path d="M-214,-38 C-170,34 -90,10 0,0" stroke="#141d20" stroke-width="15" fill="none"/>
<path d="M-8,-12 H16 L26,-24 H72 L80,-18 V18 L72,24 H26 L16,12 H-8 Z" fill="#7d8f92" stroke="#1a2326" stroke-width="2.5"/><path d="M26,-24 H72 L80,-18 H20 Z" fill="#c3d2d4"/><path d="M34,-8 H66 M34,2 H66 M34,12 H66" stroke="#4d5e61" stroke-width="3"/>
<path d="M80,-13 H112 V-6 H80 Z M80,6 H112 V13 H80 Z" fill="#dfeaeb" stroke="#38484b" stroke-width="1.5"/></g>
</svg>'''
open(os.path.join(HERE, "ghost_watching_tv.svg"), "w").write(svg)
