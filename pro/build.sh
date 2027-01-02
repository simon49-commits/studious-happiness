#!/bin/bash
# Builds TaxKeep Pro into one file you can host anywhere: docs/pro/index.html (live, served by GitHub Pages) and pro/dist/demo.html (sample firm only).
cd "$(dirname "$0")" && mkdir -p dist && python3 - <<'PY'
import re
h=open('index.html').read(); a,rest=h.split('<!--SCRIPTS-->'); s,b=rest.split('<!--/SCRIPTS-->')
def inline(live):
    out='<script>window.TK_LIB="lib/"</script>\n' if live else '<script>window.TK_ARTIFACT=true</script>\n'
    for p in re.findall(r'src="([^"]+)"',s):
        if not live and 'supabase' in p: continue
        out+='<script>\n'+open(p).read().replace('</script','<\\/script')+'\n</script>\n'
    return a+out+b
import os,shutil
os.makedirs('../docs/pro/lib',exist_ok=True)
for f in ['pdf.min.js','pdf.worker.min.js','pdf-lib.min.js','jspdf.umd.min.js','jspdf.plugin.autotable.min.js']: shutil.copy('../www/'+f,'../docs/pro/lib/'+f)
open('../docs/pro/index.html','w').write(inline(True).replace('<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Schibsted+Grotesk:wght@400;500;700;800&display=swap">','<link rel="icon" href="../logo.svg"><style>@font-face{font-family:"Schibsted Grotesk";src:url(../lib/sg.woff2) format("woff2");font-weight:400 900;font-display:swap}</style>')); open('dist/demo.html','w').write(inline(False))
PY
ls -la dist
