/* Show a PDF on screen and make the signed copy of a T183. Used by the app and by TaxKeep Pro. */
window.TKPdf = (function(){
  const base = () => window.TK_LIB || '', cdn = { 'pdf.min.js':'pdfjs-dist@3.11.174/build/pdf.min.js', 'pdf.worker.min.js':'pdfjs-dist@3.11.174/build/pdf.worker.min.js', 'pdf-lib.min.js':'pdf-lib@1.17.1/dist/pdf-lib.min.js' };
  const at = f => window.TK_ARTIFACT ? 'https://cdn.jsdelivr.net/npm/' + cdn[f] : base() + f;
  const load = (f, ok) => ok() ? Promise.resolve() : new Promise((r, j) => { const s = document.createElement('script'); s.src = at(f); s.onload = r; s.onerror = () => j(new Error('The PDF viewer didn\'t load.')); document.head.append(s); });
  // Draws every page into el. onTap(page, x, y) gets fractions of the page.
  async function show(bytes, el, onTap){
    await load('pdf.min.js', () => window.pdfjsLib); pdfjsLib.GlobalWorkerOptions.workerSrc = at('pdf.worker.min.js');
    const doc = await pdfjsLib.getDocument({ data:new Uint8Array(bytes), isEvalSupported:false /* PDFs come from other people: never let one run code */, enableXfa:false }).promise; el.textContent = '';
    const W = Math.max(280, el.clientWidth - 2), dpr = Math.min(2.5, window.devicePixelRatio || 1);
    for (let i = 1; i <= Math.min(doc.numPages, 40); i++){ const pg = await doc.getPage(i), v0 = pg.getViewport({ scale:1 }), v = pg.getViewport({ scale:W / v0.width * dpr }), box = document.createElement('div'), c = document.createElement('canvas'); box.className = 'pdfp'; box.style.cssText = 'position:relative;margin:0 0 8px;background:#fff;box-shadow:0 1px 5px #0003'; c.width = v.width; c.height = v.height; c.style.cssText = 'display:block;width:100%'; box.append(c); el.append(box); await pg.render({ canvasContext:c.getContext('2d'), viewport:v }).promise;
      if (onTap) box.onclick = e => { const r = box.getBoundingClientRect(); onTap(i - 1, (e.clientX - r.left) / r.width, (e.clientY - r.top) / r.height, box); }; }
    return doc.numPages;
  }
  const two = n => String(n).padStart(2, '0');
  // CRA's stamp format: year/month/day and hour/minute/second
  const stamp = t => { const d = new Date(t); return `${d.getFullYear()}/${two(d.getMonth() + 1)}/${two(d.getDate())} ${two(d.getHours())}:${two(d.getMinutes())}:${two(d.getSeconds())}`; };
  const clean = s => String(s ?? '').normalize('NFC').replace(/[^\x20-\x7E\xA0-\xFF]/g, '?');
  const hash = async b => [...new Uint8Array(await crypto.subtle.digest('SHA-256', b))].map(x => two(x.toString(16))).join('');
  async function sign(bytes, place, png, m){
    await load('pdf-lib.min.js', () => window.PDFLib); const { PDFDocument, StandardFonts, rgb, degrees } = PDFLib, src = await hash(bytes), doc = await PDFDocument.load(bytes), font = await doc.embedFont(StandardFonts.Helvetica), bold = await doc.embedFont(StandardFonts.HelveticaBold), img = await doc.embedPng(png);
    const p = doc.getPage(Math.min(doc.getPageCount() - 1, Math.max(0, (place && place.page) || 0))), { width:W, height:HH } = p.getSize(), w = W * ((place && place.w) || .3), h = w * img.height / img.width, x = Math.min(W - w, W * ((place && place.x) ?? .1)), y = Math.max(12, HH - HH * ((place && place.y) ?? .8) - h), tz = Intl.DateTimeFormat().resolvedOptions().timeZone || '';
    p.drawImage(img, { x, y, width:w, height:h }); p.drawText(clean(`Signed electronically ${stamp(m.at)}`), { x, y:y - 8, size:7, font, color:rgb(.1, .1, .1) });
    const c = doc.addPage([612, 792]); let yy = 730; const t = (s, o = {}) => { c.drawText(clean(s), { x:54, y:yy, size:o.s || 11, font:o.b ? bold : font, color:rgb(.07, .1, .09), maxWidth:504, lineHeight:15 }); yy -= o.g || 20; };
    t('Electronic signature record', { s:18, b:1, g:34 }); [['Form', m.form], ['Signed by', m.name], ['Account email', m.email], ['Date and time signed', `${stamp(m.at)} ${tz}`], ['Same time in UTC', new Date(m.at).toISOString()], ['Requested by', m.firm]].forEach(([a, b]) => { t(a, { b:1, s:10, g:14 }); t(b || '-', { g:24 }); });
    t('How it was signed', { b:1, s:10, g:16 }); t('The signer opened the form inside their own password-protected TaxKeep account, typed their full name, drew their signature and confirmed that they had read the form. The time was set by the server. The preparer recorded that they had checked the signer\'s identity before sending the form.', { g:70 });
    t('Fingerprint (SHA-256) of the form before signing', { b:1, s:10, g:14 }); t(src, { s:8, g:30 }); c.drawImage(img, { x:54, y:yy - 70, width:200, height:200 * img.height / img.width });
    return doc.save();
  }
  // A signature box: draw with a finger or mouse. png() returns null when empty.
  function pad(cv){ const g = cv.getContext('2d'); let on = false, n = 0; const size = () => { const r = cv.getBoundingClientRect(); cv.width = r.width * 2; cv.height = r.height * 2; g.scale(2, 2); g.lineWidth = 2.4; g.lineCap = g.lineJoin = 'round'; g.strokeStyle = '#10243f'; n = 0; }; size(); const at2 = e => { const r = cv.getBoundingClientRect(); return [e.clientX - r.left, e.clientY - r.top]; };
    cv.style.touchAction = 'none'; cv.onpointerdown = e => { on = true; try { cv.setPointerCapture(e.pointerId); } catch(x){} g.beginPath(); g.moveTo(...at2(e)); e.preventDefault(); }; cv.onpointermove = e => { if (on){ g.lineTo(...at2(e)); g.stroke(); n++; } }; cv.onpointerup = cv.onpointercancel = () => { on = false; };
    return { clear:size, png:() => n < 8 ? null : cv.toDataURL('image/png') }; }
  // Some tax software locks its PDFs; find out before sending, not when the client signs.
  async function check(bytes){ await load('pdf-lib.min.js', () => window.PDFLib); try { await PDFLib.PDFDocument.load(bytes); } catch(e){ throw new Error('This PDF is locked. Open it, choose Print, then Save as PDF, and use that copy.'); } }
  return { check, show, sign, pad, stamp };
})();
