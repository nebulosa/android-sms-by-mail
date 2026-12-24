#!/usr/bin/env python3
"""Turns the launcher icon's two drawables into one SVG with rounded corners.
From the top of the repo:
   D=app/res/drawable/ic_launcher
   python3 docs/images/icon.py ${D}_background.xml ${D}_foreground.xml > docs/images/icon.svg"""
import sys
import xml.etree.ElementTree as ET
A = '{http://schemas.android.com/apk/res/android}'
defs, body = [], []

def colour(c):
    c = c.lstrip('#')
    return ('#' + c[2:], int(c[:2], 16) / 255) if len(c) == 8 else ('#' + c, 1)

def walk(node):
    for n in node:
        if n.tag == 'group':
            sys.exit('icon.py: groups are not handled')
        if n.tag != 'path':
            continue
        attrs = f'd="{n.get(A + "pathData")}"'
        if n.get(A + 'fillType') == 'evenOdd':
            attrs += ' fill-rule="evenodd"'
        g = n.find('.//gradient')
        fill, alpha = 'none', 1
        if g is not None:
            i = f'g{len(defs)}'
            p = lambda k: g.get(A + k)
            stops = ''.join('<stop offset="%s" stop-color="%s" stop-opacity="%.3g"/>'
                            % (s.get(A + 'offset'), *colour(s.get(A + 'color'))) for s in g.findall('item'))
            if p('type') == 'radial':
                defs.append(f'<radialGradient id="{i}" gradientUnits="userSpaceOnUse" cx="{p("centerX")}" cy="{p("centerY")}" r="{p("gradientRadius")}">{stops}</radialGradient>')
            else:
                defs.append(f'<linearGradient id="{i}" gradientUnits="userSpaceOnUse" x1="{p("startX")}" y1="{p("startY")}" x2="{p("endX")}" y2="{p("endY")}">{stops}</linearGradient>')
            fill = f'url(#{i})'
        elif n.get(A + 'fillColor'):
            fill, alpha = colour(n.get(A + 'fillColor'))
        alpha *= float(n.get(A + 'fillAlpha', 1))
        attrs += f' fill="{fill}"' + (f' fill-opacity="{alpha:.3g}"' if alpha < 1 else '')
        if n.get(A + 'strokeColor'):
            attrs += f' stroke="{colour(n.get(A + "strokeColor"))[0]}" stroke-width="{n.get(A + "strokeWidth")}"'
        body.append(f'<path {attrs}/>')

for f in sys.argv[1:]:
    walk(ET.parse(f).getroot())
# The launcher shows the middle 72 of the 108 units; this keeps a little more of the page.
print('<svg xmlns="http://www.w3.org/2000/svg" viewBox="14 14 80 80" width="160" height="160">'
      '<defs><clipPath id="c"><rect x="14" y="14" width="80" height="80" rx="18"/></clipPath>' + ''.join(defs) +
      '</defs><g clip-path="url(#c)">' + ''.join(body) + '</g></svg>')
