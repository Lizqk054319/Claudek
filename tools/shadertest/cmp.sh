cd /home/claude/gltest && python3 shots.py | cut -c1-30 && cd out && python3 -c "
from PIL import Image
import os
for n in os.environ.get('ONLY','poludnie,zachod,noc,poranek,deszcz').split(','):
    a=Image.open(n+'_przed.png'); b=Image.open(n+'_po.png')
    c=Image.new('RGB',(1280,360)); c.paste(a.resize((640,360)),(0,0)); c.paste(b.resize((640,360)),(640,0)); c.save('cmp_'+n+'.jpg',quality=88)
"
