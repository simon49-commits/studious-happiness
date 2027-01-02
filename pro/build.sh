#!/bin/bash
# Builds TaxKeep Pro into one file you can host anywhere: pro/dist/index.html (live) and pro/dist/demo.html (sample firm only).
cd "$(dirname "$0")" && mkdir -p dist && python3 - <<'PY'
import re
h=open('index.html').read(); a,rest=h.split('<!--SCRIPTS-->'); s,b=rest.split('<!--/SCRIPTS-->')
def inline(live):
    out='' if live else '<script>window.TK_ARTIFACT=true</script>\n'
    for p in re.findall(r'src="([^"]+)"',s):
        if not live and 'supabase' in p: continue
        out+='<script>\n'+open(p).read().replace('</script','<\\/script')+'\n</script>\n'
    return a+out+b
open('dist/index.html','w').write(inline(True)); open('dist/demo.html','w').write(inline(False))
PY
ls -la dist
