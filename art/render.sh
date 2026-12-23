#!/bin/sh
# Renders the app icons, banner and in-app logo from the SVGs in art/ (needs rsvg-convert and python3 with Pillow).
# The SVGs come from art/make_mark.py, art/make_logo.py and art/make_scene.py. The letters are outlines of the app's Inter, so no font is needed.
set -e
cd "$(dirname "$0")/.."
r() { rsvg-convert -w "$2" -h "$3" "art/$1.svg" -o "$4"; }
R=app/src/main/res
for d in mdpi:48 hdpi:72 xhdpi:96 xxhdpi:144 xxxhdpi:192; do r launcher ${d#*:} ${d#*:} $R/mipmap-${d%%:*}/ic_launcher.png; done
r banner 640 360 $R/drawable-xhdpi/banner.png
python3 -I art/svg2vd.py art/logo_name.svg $R/drawable/logo_name.xml  # the opening animation's lettering
W() { python3 -c "import sys; from PIL import Image; Image.open(sys.argv[1]).save(sys.argv[2], 'WEBP', quality=90, method=6)" "$1" "$2"; rm "$1"; }
for l in logo_stacked logo_stacked_on_light; do rsvg-convert -h 200 art/$l.svg -o /tmp/$l.png; W /tmp/$l.png $R/drawable-nodpi/$l.webp; done
rsvg-convert -w 512 art/mark.svg -o art/mark.png; cp art/mark.png /tmp/badge.png; W /tmp/badge.png $R/drawable-nodpi/badge.webp
rsvg-convert -w 1000 art/ghost_watching_tv.svg -o /tmp/scene.png; W /tmp/scene.png $R/drawable-nodpi/ghost_watching_tv.webp
