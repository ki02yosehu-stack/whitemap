import sys
lang=sys.argv[1]
title={'ja':'白紙の地図','en':'WhiteMap'}[lang]
sub={'ja':'歩いた道だけが、地図になる。','en':'A blank map that fills in as you walk.'}[lang]
grid=''.join(f'<line x1="{x}" y1="0" x2="{x}" y2="500" stroke="#F0F0F0" stroke-width="1.5"/>' for x in range(0,1025,96))+''.join(f'<line x1="0" y1="{y}" x2="1024" y2="{y}" stroke="#F0F0F0" stroke-width="1.5"/>' for y in range(20,500,96))
roads=[
 ('M640,322 L1024,300','#000',7),
 ('M660,321 C680,250 640,190 700,190 C800,200 840,330 930,350 C980,360 1010,330 1024,320','#333',4.5),
 ('M760,316 L760,120 L900,40','#555',3),
 ('M690,320 L690,470 L820,470','#5A5A5A',3),
 ('M640,322 C625,380 650,420 610,470','#5A5A5A',3),
 ('M880,306 C900,360 940,400 980,410','#5A5A5A',3),
]
r=''.join(f'<path d="{d}" stroke="{c}" stroke-width="{w}" fill="none" stroke-linecap="round" stroke-linejoin="round"/>' for d,c,w in roads)
park='<ellipse cx="985" cy="440" rx="48" ry="34" stroke="#555" stroke-width="3" fill="none"/>'
dots='<circle cx="760" cy="316" r="7" fill="#222"/><circle cx="700" cy="190" r="7" fill="#222"/>'
html=f'''<!doctype html><html><head><meta charset="utf-8">
<link href="https://fonts.googleapis.com/css2?family=Noto+Sans+JP:wght@400;500&display=block" rel="stylesheet">
<style>body{{margin:0}} .t{{font-family:'Noto Sans JP',sans-serif}}</style></head><body>
<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="500" viewBox="0 0 1024 500">
<rect width="1024" height="500" fill="#FFFFFF"/>{grid}{r}{park}{dots}

<text x="72" y="250" class="t" font-size="{76 if lang=='ja' else 84}" font-weight="500" fill="#222">{title}</text>
<text x="76" y="310" class="t" font-size="{30 if lang=='ja' else 28}" fill="#666">{sub}</text>
</svg></body></html>'''
open(f'feature-{lang}.html','w').write(html)
