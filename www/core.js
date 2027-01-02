/* TaxKeep core: the worksheet, estimate, check-up and package logic shared by the client app and TaxKeep Pro.
   Everything works on one plain object, "d" (the year's records), so both sides always get the same answer. */
(function(){
  const F = window.TaxKeepForms, E = window.TaxKeepEstimate;
  const num = v => { const x = parseFloat(v); return isFinite(x) ? x : 0; };
  const sum = a => a.reduce((t, v) => t + num(v), 0);
  const cad = v => new Intl.NumberFormat('en-CA', { style:'currency', currency:'CAD', maximumFractionDigits: Math.abs(v) >= 1000 ? 0 : 2 }).format(v || 0);
  const box = (s, b) => num((s.boxes || {})[b]);
  const slipsOf = (d, y) => (d.slips || []).filter(s => Number(s.year) === (y || d.year));
  const recOf = d => (d.receipts || []).filter(r => String(r.date || '').startsWith(String(d.year)));
  const incOf = d => (d.income || []).filter(x => x.year === d.year);
  const isSelf = d => { const k = (d.profile || {}).kinds || {}; return !!(k.gig || k.business || (d.profile || {}).selfEmployed); };
  const nm = s => `${F.short(s.type)}${s.issuer ? ' from ' + s.issuer : ''}`;
  const LABELS = { medical:'Medical & dental', donations:'Donations', childcare:'Childcare', moving:'Moving', tuition:'Tuition & education', disability:'Disability-related', accessibility:'Home accessibility', dues:'Union & professional dues', employment:'Employment expenses', rent:'Rent / property tax', otherp:'Other personal',
    b_inventory:'Inventory / goods for resale', b_wages:'Wages & payroll', b_adv:'Advertising', b_meals:'Meals & entertainment', b_office:'Office expenses', b_supplies:'Supplies', b_fees:'Legal & accounting fees', b_rent:'Business rent', b_repairs:'Repairs & maintenance', b_phone:'Phone, internet & utilities', b_bank:'Bank & card fees', b_freight:'Delivery & freight', b_licence:'Licences & memberships', b_travel:'Travel', b_vehicle:'Vehicle (fuel, repairs, insurance)', b_home:'Business-use-of-home', b_ins:'Insurance', b_other:'Other business' };
  const catLabel = c => LABELS[c] || 'Other';

  function sections(d){
    return F.build({ year:d.year, slips:d.slips || [], receipts:d.receipts || [], income:d.income || [], contribs:d.contribs || [], selfEmployed:isSelf(d), province:(d.profile || {}).province,
      totalKm:d.totalKm || {}, mileage:d.mileage || [], catLabel, gst: isSelf(d) ? d.gst : null, homeOffice:d.homeOffice, inventory:(d.inventory || {})[d.year] });
  }
  function inputs(d, secs){
    secs = secs || sections(d);
    const ys = slipsOf(d), ss = (t, b) => sum(ys.filter(s => s.type === t).map(s => (s.boxes || {})[b])), hasS = (...t) => ys.some(s => t.includes(s.type));
    const row = (id, line) => { const sc = secs.find(x => x.id === id), r = sc && (sc.rows || []).find(x => x.line === line); return r ? num(r.amount) : 0; };
    const yi = incOf(d), logged = t => sum(yi.filter(x => x.type === t).map(x => x.amount));
    const lim = (d.room || {}).rrspLimit, rrspLimit = lim !== '' && lim != null ? num(lim) : Infinity, noa = d.noa && d.noa.forYear === d.year ? d.noa : {};
    return { year:d.year, province:(d.profile || {}).province, selfNet: secs.some(x => x.id === 't2125') ? row('t2125', '9946') : ss('T4A','020') + ss('T4A','048'),
      emp:{ income: hasS('T4') ? ss('T4','14') : logged('employment'), cpp:ss('T4','16'), cpp2:ss('T4','16A'), ei:ss('T4','18') },
      other:{ pension:ss('T4A','016') + ss('T4A','024'), oas:ss('T4AOAS','18'), cppBen:ss('T4AP','20'), ei:ss('T4E','14') + (hasS('T4E','T4AP','T4AOAS','T4A') ? 0 : logged('benefits')),
        interest:ss('T5','13') + (hasS('T5','T3') ? 0 : logged('invest')), eligDivTaxable:ss('T5','25') + ss('T3','50'), otherDivTaxable:ss('T5','11') + ss('T3','32'),
        capGains:ss('T5','18') + ss('T3','21'), rrspIncome:ss('T4RSP','16') + ss('T4RSP','22'), other:ss('T4A','018') + ss('T4A','028') + ss('T3','26') + logged('other'),
        scholarship: hasS('T2202') ? 0 : Math.max(0, ss('T4A','105') - 500), rental:logged('rental'), wcb:ss('T5007','10'), social:ss('T5007','11') },
      deductions:{ rpp:row('deductions','20700'), rrsp:Math.min(row('deductions','20800'), rrspLimit), fhsa:row('deductions','20805'), dues:row('deductions','21200'),
        childcare:row('deductions','21400'), moving:row('deductions','21900'), employmentExp:row('deductions','22900') },
      credits:{ medical:row('credits','33099'), donations:row('credits','34900'), tuition:row('credits','32300'), tuitionCarry:num(noa.tuitionCarry), accessibility:row('credits','31285') },
      taxPaid: sum(((secs.find(x => x.id === 'tax') || {}).rows || []).map(r => r.amount)) };
  }
  function spouseClaims(d, kind, net){
    const h = d.household || {}; if (!h.spouse || h.spouseNet === '' || h.spouseNet == null) return false;
    if (kind === 'medical'){ if (h.medicalBy === 'me') return false; if (h.medicalBy === 'spouse') return true; }
    return num(h.spouseNet) < net; // medical (auto) and child care go to the lower-income spouse
  }
  // tweak: { rrsp, fhsa, income, self, medical, donations } added on top of the real records (the what-if planner)
  function estimate(d, secs, tweak){
    const x = inputs(d, secs), t = tweak || {};
    x.deductions.rrsp += num(t.rrsp); x.deductions.fhsa += num(t.fhsa); x.emp.income += num(t.income); x.selfNet += num(t.self); x.credits.donations += num(t.donations); x.credits.medical += num(t.medical); x.deductions.childcare += num(t.childcare); x.taxPaid += num(t.tax);
    let e = E.estimate(x); const moved = [];
    if (x.credits.medical && spouseClaims(d, 'medical', e.net)){ moved.push(['Medical expenses', x.credits.medical]); x.credits.medical = 0; }
    if (x.deductions.childcare && spouseClaims(d, 'childcare', e.net)){ moved.push(['Child care', x.deductions.childcare]); x.deductions.childcare = 0; }
    if (moved.length) e = E.estimate(x);
    e.moved = moved; e.inputs = x; e.empty = e.income <= 0; // no income yet: a refund of all tax deducted would be misleading
    return e;
  }

  /* ---- Check-up: mistakes and missing things, worst first. go = where to fix it in the app; firm = only useful to a preparer. ---- */
  function checks(d, opt){
    const early = new Date() < new Date(d.year + 1, 2, 1); // slips aren't due until the end of February
    const out = [], add = (level, t, b, go, x) => out.push({ level, t, b, go, ...(x || {}) });
    const ys = slipsOf(d), rs = recOf(d), yi = incOf(d), ps = E.P[d.year] || E.P[2027], t4 = ys.filter(s => s.type === 'T4');
    t4.forEach(s => {
      const inc = box(s,'14'), cpp = box(s,'16'), ei = box(s,'18'), tax = box(s,'22');
      if (!inc){ add('bad', `${nm(s)}: box 14 is empty`, 'Add the employment income, or every total is wrong.', 'slip:' + s.id); return; }
      const maxC = (ps.cpp.ympe - ps.cpp.exempt) * ps.cpp.rate, maxE = ps.ei.mie * ps.ei.rate, wantE = Math.min(inc, ps.ei.mie) * ps.ei.rate, wantC = Math.max(0, Math.min(inc, ps.cpp.ympe) - ps.cpp.exempt) * ps.cpp.rate;
      if (cpp > maxC + 1) add('bad', `${nm(s)}: box 16 is over the yearly CPP maximum`, `${cad(cpp)} entered, but the most anyone pays is ${cad(maxC)}. Check it against the slip.`, 'slip:' + s.id);
      else if (cpp && wantC && cpp < wantC * .7) add('warn', `${nm(s)}: box 16 looks low`, `${cad(inc)} of pay usually means about ${cad(wantC)} of CPP. Check for a misread number.`, 'slip:' + s.id, { firm:true });
      if (ei > maxE + 1) add('bad', `${nm(s)}: box 18 is over the yearly EI maximum`, `${cad(ei)} entered, but the most anyone pays is ${cad(maxE)}. Check it against the slip.`, 'slip:' + s.id);
      else if (ei && (ei > wantE * 1.1 + 5 || ei < wantE * .8)) add('warn', `${nm(s)}: box 18 doesn't match the pay`, `${cad(inc)} of pay usually means about ${cad(wantE)} of EI.`, 'slip:' + s.id, { firm:true });
      if (tax > inc * .5) add('bad', `${nm(s)}: box 22 is more than half the pay`, 'The boxes may be swapped or misread. Check them against the slip.', 'slip:' + s.id);
      else if (!tax && inc > 25000) add('warn', `${nm(s)}: no tax deducted`, `Box 22 is empty on ${cad(inc)} of pay. Add it if the slip shows one.`, 'slip:' + s.id);
    });
    if (t4.length > 1){ const c = sum(t4.map(s => box(s,'16'))), m = (ps.cpp.ympe - ps.cpp.exempt) * ps.cpp.rate, e = sum(t4.map(s => box(s,'18'))), me = ps.ei.mie * ps.ei.rate;
      if (c > m + 1) add('info', `CPP overpaid by about ${cad(c - m)}`, 'With more than one job you can pay too much CPP. It comes back on the return (line 44800).', 'slips');
      if (e > me + 1) add('info', `EI overpaid by about ${cad(e - me)}`, 'It comes back on the return (line 45000).', 'slips'); }
    // duplicates
    const key = s => `${s.type}|${String(s.issuer || '').toLowerCase().replace(/[^a-z0-9]/g, '').slice(0, 8)}|${Object.values(s.boxes || {}).map(num).sort((a, b) => b - a)[0] || 0}`;
    const seen = {}; ys.forEach(s => { const k = key(s); if (seen[k] && Object.values(s.boxes || {}).some(v => num(v))) add('bad', `${nm(s)} may be in twice`, 'Two slips have the same payer and amount. Delete one if it\'s a copy.', 'slip:' + s.id); seen[k] = 1; });
    const rk = {}, dups = []; rs.forEach(r => { const k = `${r.date}|${num(r.amount).toFixed(2)}|${String(r.vendor || '').toLowerCase().slice(0, 8)}`; if (rk[k] && num(r.amount)) dups.push(r); rk[k] = 1; });
    if (dups.length) add('warn', dups.length === 1 ? `${dups[0].vendor || 'A receipt'} (${cad(num(dups[0].amount))}) may be in twice` : `${dups.length} receipts may be in twice`, 'Same store, date and amount. Delete any copies.', 'open:' + dups[0].id);
    const zero = rs.filter(r => !num(r.amount)); if (zero.length) add('warn', `${zero.length} receipt${zero.length > 1 ? 's have' : ' has'} no amount`, 'They count as $0 until you add it.', 'open:' + zero[0].id);
    const np = rs.filter(r => !r.hasFile && ['medical','donations','childcare','moving','employment'].includes(r.category));
    if (np.length) add('warn', `${np.length} claim${np.length > 1 ? 's have' : ' has'} no photo`, `${cad(sum(np.map(r => r.amount)))} of medical, donation or similar costs. CRA can ask to see each one.`, 'receipts');
    // missing compared with last year
    const last = (d.slips || []).filter(s => Number(s.year) === d.year - 1).concat(((d.prior || {}).slips) || []), norm = s => String(s.issuer || '').toLowerCase().replace(/[^a-z0-9]/g, '').slice(0, 6);
    const done = new Set(); last.filter(s => ['T4','T4A','T5','T3','T4AP','T4AOAS','T2202'].includes(s.type)).forEach(s => { const k = s.type + norm(s); if (done.has(k)) return; done.add(k);
      if (!ys.some(c => c.type === s.type && (norm(c) === norm(s) || !norm(s)))) add(early ? 'info' : 'warn', `Last year you had a ${nm(s)}`, `There isn't one for ${d.year} yet. Add it when it comes, or ignore this if it stopped.`, 'slips'); });
    // logged without a slip, or both
    const lg = t => yi.filter(x => x.type === t);
    if (lg('employment').length && !t4.length) add('info', 'Job income is logged, but there\'s no T4 yet', 'The T4 replaces what you logged once you add it.', 'slips');
    if (lg('employment').length && t4.length) add('info', 'Job income is both logged and on a T4', 'The estimate uses the T4. Nothing is counted twice.', 'income', { firm:true });
    if (lg('invest').length && !ys.some(s => ['T5','T3'].includes(s.type)) && sum(lg('invest').map(x => x.amount)) >= 50) add('info', 'Investment income is logged, but there\'s no T5 or T3', 'Payers send one for $50 or more of interest.', 'slips');
    // limits
    const secs = sections(d), row = (id, line) => { const sc = secs.find(x => x.id === id), r = sc && (sc.rows || []).find(x => x.line === line); return r ? num(r.amount) : 0; };
    const rr = d.room || {}, used = row('deductions','20800'); if (rr.rrspLimit !== '' && rr.rrspLimit != null && used > num(rr.rrspLimit)) add(used > num(rr.rrspLimit) + 2000 ? 'bad' : 'warn', `RRSP is ${cad(used - num(rr.rrspLimit))} over the limit`, used > num(rr.rrspLimit) + 2000 ? 'CRA charges 1% a month on anything more than $2,000 over.' : 'Still inside the $2,000 buffer. Don\'t add more.', 'accounts');
    const e = estimate(d, secs), med = e.inputs.credits.medical;
    if (!e.empty && med && med < e.medThreshold.fed) add('info', `Medical costs are ${cad(e.medThreshold.fed - med)} short of counting`, `Only the part over ${cad(e.medThreshold.fed)} (3% of net income) lowers federal tax. Look for missed prescriptions, dental, glasses and premiums.`, 'receipts');
    // self-employed
    if (isSelf(d)){
      const self = lg('self'), rev = sum(self.map(x => x.amount)), txt = self.map(x => x.client || '').join('|'), ride = /\buber\b(?! ?eats)|lyft|taxi|ride ?share/i.test(txt), reg = (d.gst || {}).registered;
      if (!reg && ride) add('bad', 'Rideshare income without a GST/HST number', 'Rideshare drivers must register from the first fare.', 'income');
      else if (!reg && rev > 30000) add('bad', `${cad(rev)} of business income without a GST/HST number`, 'Over $30,000 in four quarters means registering for GST/HST.', 'income');
      if (reg && rev && !sum(self.map(x => x.gst))) add('warn', 'No GST/HST collected is entered', 'You\'re registered, so sales should show the GST/HST you charged.', 'income');
      const veh = rs.filter(r => r.category === 'b_vehicle'); if (veh.length && !num((d.totalKm || {})[d.year])) add('warn', 'Vehicle costs with no kilometres', `${cad(sum(veh.map(r => r.amount)))} can't be split between business and personal until you enter the year's total km and a trip log.`, 'income');
      const inv = (d.inventory || {})[d.year] || {}; if (rs.some(r => r.category === 'b_inventory') && !num(inv.close)) add('warn', 'Closing inventory isn\'t entered', 'Cost of goods sold is too high until you add the stock on hand at December 31.', 'income');
      if (!self.length) add('warn', 'No business income entered', 'Add what you were paid, or import it from your bank or gig app.', 'income');
    }
    if (d.homeOffice && d.homeOffice.kind !== 'self' && num(d.homeOffice.area)) add('info', 'Home office needs a signed T2200', 'The employer has to fill it in and sign it before this can be claimed.', 'work', { firm:true });
    if (rs.some(r => r.category === 'childcare')) add('info', 'Child care needs the provider\'s SIN or business number', 'It goes on Form T778.', 'receipts', { firm:true });
    if ((d.household || {}).spouse && ((d.household || {}).spouseNet === '' || d.household.spouseNet == null)) add('info', 'Spouse\'s net income isn\'t entered', 'It decides who should claim medical and child care.', 'about');
    (d.docs || []).filter(x => !x.done && F.DOC_SLIPS[x.key]).forEach(x => add(early ? 'info' : 'warn', `Still to come: ${x.label}`, early ? 'Most slips arrive by the end of February.' : 'You said you\'d have one this year.', 'slips', { doc:true }));
    const ord = { bad:0, warn:1, info:2 }; let r = out.sort((a, b) => ord[a.level] - ord[b.level]); if (!(opt && opt.firm)) r = r.filter(x => !x.firm); return r;
  }
  // 0-100: how ready the file is
  const score = list => Math.max(5, 100 - list.reduce((t, c) => t + (c.level === 'bad' ? 18 : c.level === 'warn' ? 8 : 0), 0));

  /* ---- Package the client sends to a preparer: one tax year, nothing else ---- */
  function pack(s, receipts, docs){
    const y = s.profile.year, pick = (o, k) => o && o[k] != null ? { [k]: o[k] } : {};
    return JSON.parse(JSON.stringify({ v:1, year:y, profile:{ name:s.profile.name, province:s.profile.province, selfEmployed:!!s.profile.selfEmployed, kinds:s.profile.kinds || {}, businessName:s.profile.businessName || '' },
      household:s.household || {}, slips:(s.slips || []).filter(x => Number(x.year) === y), prior:{ slips:(s.slips || []).filter(x => Number(x.year) === y - 1).map(x => ({ type:x.type, issuer:x.issuer })) },
      receipts:receipts.filter(r => String(r.date || '').startsWith(String(y))), income:(s.income || []).filter(x => x.year === y), mileage:(s.mileage || []).filter(x => x.year === y), contribs:((s.room || {}).contribs || []).filter(x => x.year === y),
      totalKm:pick(s.totalKm, y), inventory:pick(s.inventory, y), gst:s.gst || {}, homeOffice:s.homeOffice || null, noa:s.noa && s.noa.forYear === y ? s.noa : null, room:{ rrspLimit:(s.room || {}).rrspLimit }, docs:docs || [] }));
  }
  // What changed between two versions of a package
  function changes(a, b){
    const out = [], cmp = (k, one, many, name) => { const A = Object.fromEntries((a[k] || []).map(x => [x.id, JSON.stringify(x)])), B = b[k] || []; const ids = new Set(B.map(x => x.id));
      const n = B.filter(x => !(x.id in A)), c = B.filter(x => x.id in A && A[x.id] !== JSON.stringify(x)), g = (a[k] || []).filter(x => !ids.has(x.id));
      const l = (arr, w) => arr.length && out.push(`${arr.length} ${arr.length > 1 ? many : one} ${w}: ${arr.slice(0, 3).map(name).join(', ')}${arr.length > 3 ? '…' : ''}`); l(n, 'added'); l(c, 'changed'); l(g, 'removed'); };
    cmp('slips', 'slip', 'slips', nm); cmp('receipts', 'receipt', 'receipts', r => `${r.vendor || 'Receipt'} ${cad(num(r.amount))}`); cmp('income', 'income entry', 'income entries', x => `${x.client || 'Income'} ${cad(num(x.amount))}`);
    return out;
  }
  /* ---- this year beside last year, line by line ---- */
  function lines(d){ const o = {}; sections(d).filter(s => ['income','deductions','credits','tax','t2125'].includes(s.id)).forEach(s => (s.rows || []).forEach(r => { if (r.line === 'Quick') return; const k = s.id === 'tax' ? 'tax' : s.id + r.line + (/^\d+$/.test(r.line) ? '' : r.label); const x = o[k] = o[k] || { line:r.line, label: s.id === 'tax' ? 'Income tax deducted' : r.label, v:0 }; x.v += num(r.amount); })); return o; }
  function compare(prev, cur){ const A = lines(prev), B = lines(cur), out = []; new Set([...Object.keys(A), ...Object.keys(B)]).forEach(k => { const was = A[k] ? A[k].v : 0, now = B[k] ? B[k].v : 0, d = now - was; if (!was && !now) return; const x = B[k] || A[k]; out.push({ line:x.line, label:x.label, was, now, d, big: !was || !now ? Math.max(was, now) >= 100 : Math.abs(d) >= 200 && Math.abs(d) / Math.abs(was) >= .25 }); }); return out.sort((a, b) => b.big - a.big || Math.abs(b.d) - Math.abs(a.d)); }
  /* ---- two spouses: who should claim the shared amounts. Child care goes to the lower income (the rule); medical and donations go wherever the couple pays least. ---- */
  function couple(a, b){
    const plain = d => ({ ...d, household:{} }), A = plain(a), B = plain(b), sa = sections(A), sb = sections(B), ia = inputs(A, sa), ib = inputs(B, sb), e0 = estimate(A, sa), f0 = estimate(B, sb);
    const M = [ia.credits.medical, ib.credits.medical], G = [ia.credits.donations, ib.credits.donations], K = [ia.deductions.childcare, ib.deductions.childcare], low = e0.net <= f0.net ? 0 : 1;
    const go = (m, g) => { const t = [{ medical:0, donations:0, childcare:0 }, { medical:0, donations:0, childcare:0 }], mv = (k, V, to) => { if (to == null) return; t[to][k] += V[1 - to]; t[1 - to][k] -= V[1 - to]; }; mv('medical', M, m); mv('donations', G, g); mv('childcare', K, K[0] + K[1] ? low : null); const e = estimate(A, sa, t[0]), f = estimate(B, sb, t[1]); return { m, g, e, f, sum:e.result + f.result }; };
    const now = go(null, null); let best = now; [null, 0, 1].forEach(m => [null, 0, 1].forEach(g => { if (m != null && !(M[0] + M[1]) || g != null && !(G[0] + G[1])) return; const r = go(m, g); if (r.sum > best.sum + .5) best = r; }));
    return { now, best, save:Math.round((best.sum - now.sum) * 100) / 100, low, medical:M[0] + M[1], donations:G[0] + G[1], childcare:K[0] + K[1], childcareMoves:K[1 - low] > 0 };
  }
  window.TaxKeepCore = { compare, couple, num, sum, cad, sections, inputs, estimate, spouseClaims, checks, score, pack, changes, isSelf, slipsOf, recOf, incOf, catLabel, LABELS, slipName:nm };
})();
