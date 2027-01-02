/* TaxKeep refund estimate: federal + provincial/territorial tax (everywhere except Quebec) for 2026 and 2027, federal + Manitoba for 2025.
   Brackets, basic amounts, surtax, CPP and EI: CRA T4127 (122nd to 124th editions, full-year figures). Dividend, donation and medical figures: KPMG Tax Facts 2026 and TaxTips.
   An estimate for planning only: ignores refundable credits (CWB, provincial credits), AMT, OAS clawback, carryforwards other than tuition. */
(function(){
  const I = Infinity;
  const P = {
    2027: { fed:{ br:[[60044,.14],[120088,.205],[186157,.26],[265203,.29],[I,.33]], low:.14, bpaMax:16879, bpaMin:15214, bpaFrom:186157, bpaTo:265203, cea:1540, medMax:2965 },
            cpp:{ ympe:76700, yampe:87400, exempt:3500, rate:.0575 }, ei:{ rate:.0164, mie:70800 } },
    2026: { fed:{ br:[[58523,.14],[117045,.205],[181440,.26],[258482,.29],[I,.33]], low:.14, bpaMax:16452, bpaMin:14829, bpaFrom:181440, bpaTo:258482, cea:1501, medMax:2890 },
            cpp:{ ympe:74600, yampe:85000, exempt:3500, rate:.0595 }, ei:{ rate:.0163, mie:68900 } },
    2025: { fed:{ br:[[57375,.145],[114750,.205],[177882,.26],[253414,.29],[I,.33]], low:.145, bpaMax:16129, bpaMin:14538, bpaFrom:177882, bpaTo:253414, cea:1471, medMax:2834 },
            cpp:{ ympe:71300, yampe:81200, exempt:3500, rate:.0595 }, ei:{ rate:.0164, mie:65700 } } };
  const NAMES = { AB:'Alberta', BC:'British Columbia', MB:'Manitoba', NB:'New Brunswick', NL:'Newfoundland and Labrador', NS:'Nova Scotia', NT:'Northwest Territories', NU:'Nunavut', ON:'Ontario', PE:'Prince Edward Island', QC:'Quebec', SK:'Saskatchewan', YT:'Yukon' };
  // br: [up to, rate]; bpa basic amount; med medical threshold; don [first $200, over $200]; div [eligible, other] credit on the taxable amount.
  const PROV = {
    2026: {
      AB:{ br:[[61200,.08],[154259,.10],[185111,.12],[246813,.13],[370220,.14],[I,.15]], bpa:22769, med:2942, don:[.60,.21], div:[.0812,.0218] },
      BC:{ br:[[50363,.056],[100728,.077],[115648,.105],[140430,.1229],[190405,.147],[265545,.168],[I,.205]], bpa:13216, med:2748, don:[.056,.168], div:[.12,.0196], red:{ max:690, from:25570, rate:.0356 } },
      MB:{ br:[[47000,.108],[100000,.1275],[I,.174]], bpa:15780, bpaOut:[200000,400000], med:1728, don:[.108,.174], div:[.08,.007835] },
      NB:{ br:[[52333,.094],[104666,.14],[193861,.16],[I,.195]], bpa:13664, med:2854, don:[.094,.1795], div:[.14,.0275] },
      NL:{ br:[[44678,.087],[89354,.145],[159528,.158],[223340,.178],[285319,.198],[570638,.208],[1141275,.213],[I,.218]], bpa:13094, med:2437, don:[.087,.218], div:[.063,.032] },
      NS:{ br:[[30995,.0879],[61991,.1495],[97417,.1667],[157124,.175],[I,.21]], bpa:11932, med:1637, don:[.0879,.21], div:[.0885,.015] },
      NT:{ br:[[53003,.059],[106009,.086],[172346,.122],[I,.1405]], bpa:18198, med:2890, don:[.059,.1405], div:[.115,.06] },
      NU:{ br:[[55801,.04],[111602,.07],[181439,.09],[I,.115]], bpa:19659, med:2890, don:[.04,.115], div:[.0551,.0261] },
      ON:{ br:[[53891,.0505],[107785,.0915],[150000,.1116],[220000,.1216],[I,.1316]], bpa:12989, med:2940, don:[.0505,.1116], div:[.10,.029863], surtax:[[5818,.20],[7446,.36]], onRed:300, ohp:true },
      PE:{ br:[[33928,.095],[65820,.1347],[106890,.166],[142520,.1762],[200000,.19],[I,.20]], bpa:15000, med:1678, don:[.095,.20], div:[.105,.013] },
      SK:{ br:[[54532,.105],[155805,.125],[I,.145]], bpa:20381, med:2735, don:[.105,.145], div:[.11,.02519] },
      YT:{ br:[[58523,.064],[117045,.09],[181440,.109],[500000,.128],[I,.15]], bpa:'fed', cea:true, med:2890, don:[.064,.128], div:[.1202,.0067] } } };
  // 2027: new brackets and basic amounts (T4127, January 2027). Medical thresholds are indexed by about 2%; Ontario's other-dividend credit drops to 1.99%.
  const B27 = { AB:[[62424,157344,188813,251750,377625],23225], BC:[[50363,100728,115648,140430,190405,265545],13216], MB:[[47000,100000],15780], NB:[[53693,107388,198902],14019],
    NL:[[46152,92303,164792,230710,294734,589469,1178938],15495], NS:[[32080,64160,100827,162624],12350], NT:[[54381,108765,176827],18672], NU:[[57252,114503,186156],20170],
    ON:[[55023,110049,150000,220000],13261], PE:[[33928,65820,106890,142520,200000],15000], SK:[[55950,159856],21411], YT:[[60044,120088,186157,500000],'fed'] };
  PROV[2027] = {};
  Object.keys(B27).forEach(k => { const o = PROV[2026][k], [th, bpa] = B27[k];
    PROV[2027][k] = { ...o, br: o.br.map((b, i) => [i < th.length ? th[i] : I, b[1]]), bpa, med: k === 'MB' || k === 'BC' || k === 'PE' ? o.med : Math.round(o.med * 1.02) }; });
  Object.assign(PROV[2027].ON, { surtax:[[5940,.20],[7603,.36]], onRed:306, div:[.10,.0199] });
  PROV[2025] = { MB: PROV[2026].MB }; // earlier years: Manitoba only (its figures have been frozen since 2024)
  const MB = PROV[2026].MB;
  // Ontario Health Premium by taxable income
  const ohp = t => t <= 20000 ? 0 : t <= 36000 ? Math.min(300, .06 * (t - 20000)) : t <= 48000 ? Math.min(450, 300 + .06 * (t - 36000)) : t <= 72000 ? Math.min(600, 450 + .25 * (t - 48000)) : t <= 200000 ? Math.min(750, 600 + .25 * (t - 72000)) : Math.min(900, 750 + .25 * (t - 200000));
  const n = v => { const x = parseFloat(v); return isFinite(x) ? x : 0; };
  const r2 = v => Math.round(v * 100) / 100;
  const bracketTax = (inc, br) => { let t = 0, lo = 0; for (const [hi, rate] of br){ if (inc > lo) t += (Math.min(inc, hi) - lo) * rate; lo = hi; } return t; };

  function estimate(x){
    const yr = P[x.year] ? x.year : (x.year > 2027 ? 2027 : 2025), p = P[yr], F = p.fed, T = (PROV[yr] || {})[x.province] || null;
    const R = p.cpp.rate, base = R - .01; // base CPP earns a credit; the 1% enhancement is a deduction
    const e = x.emp, o = x.other, d = x.deductions, c = x.credits;
    const steps = [];
    // CPP on self-employment (Schedule 8, simplified): 11.9% base+first enhancement, 8% CPP2.
    const empPens = e.cpp > 0 ? e.cpp / p.cpp.rate + p.cpp.exempt : 0;
    const se = Math.max(0, x.selfNet);
    const sePens = Math.max(0, Math.min(empPens + se, p.cpp.ympe) - Math.max(empPens, p.cpp.exempt));
    const seCpp = sePens * p.cpp.rate * 2;
    const seCpp2 = Math.max(0, Math.min(empPens + se, p.cpp.yampe) - Math.max(empPens, p.cpp.ympe)) * .08;
    const seBaseHalf = seCpp * (base / (R * 2));

    // Total income
    const div = n(o.eligDivTaxable) + n(o.otherDivTaxable);
    const income = n(e.income) + n(o.pension) + n(o.oas) + n(o.cppBen) + n(o.ei) + n(o.interest) + div + n(o.capGains) * .5
      + n(o.rrspIncome) + n(o.other) + n(o.scholarship) + n(o.rental) + n(o.wcb) + n(o.social) + x.selfNet;
    steps.push(['Total income (line 15000)', income]);
    // Deductions → net income
    const cppEnh = n(e.cpp) * (.01 / R) + n(e.cpp2) + seCpp * (.01 / R) + seCpp2;
    const ded = n(d.rpp) + n(d.rrsp) + n(d.fhsa) + n(d.dues) + n(d.childcare) + n(d.moving) + n(d.employmentExp) + seBaseHalf + cppEnh;
    const net = Math.max(0, income - ded);
    steps.push(['Deductions', -ded]);
    steps.push(['Net income (line 23600)', net]);
    const taxable = Math.max(0, net - n(o.wcb) - n(o.social));
    steps.push(['Taxable income (line 26000)', taxable]);

    // Federal
    const bpa = net <= F.bpaFrom ? F.bpaMax : net >= F.bpaTo ? F.bpaMin : F.bpaMax - (F.bpaMax - F.bpaMin) * (net - F.bpaFrom) / (F.bpaTo - F.bpaFrom);
    const cppBaseCredit = n(e.cpp) * (base / R) + seBaseHalf;
    const eiCredit = Math.min(n(e.ei), p.ei.rate * p.ei.mie);
    const cea = Math.min(F.cea, n(e.income));
    const medFed = Math.max(0, n(c.medical) - Math.min(F.medMax, net * .03));
    const tuition = n(c.tuition) + n(c.tuitionCarry);
    const access = Math.min(20000, n(c.accessibility));
    const fedAmounts = bpa + cppBaseCredit + eiCredit + cea + medFed + tuition + access;
    const don = n(c.donations);
    const fedDon = Math.min(200, don) * F.low + Math.max(0, don - 200) * .29;
    const fedDtc = n(o.eligDivTaxable) * .150198 + n(o.otherDivTaxable) * .090301;
    const fedGross = bracketTax(taxable, F.br);
    const fedTax = Math.max(0, fedGross - fedAmounts * F.low - fedDon - fedDtc);
    steps.push(['Federal tax', fedTax]);

    // Provincial
    let provTax = null;
    if (T){
      const low = T.br[0][1];
      const pb = T.bpa === 'fed' ? bpa : !T.bpaOut ? T.bpa : net <= T.bpaOut[0] ? T.bpa : net >= T.bpaOut[1] ? 0 : T.bpa * (T.bpaOut[1] - net) / (T.bpaOut[1] - T.bpaOut[0]);
      const med = Math.max(0, n(c.medical) - Math.min(T.med, net * .03));
      const credits = (pb + cppBaseCredit + eiCredit + med + (T.cea ? cea : 0)) * low + Math.min(200, don) * T.don[0] + Math.max(0, don - 200) * T.don[1];
      const dtc = n(o.eligDivTaxable) * T.div[0] + n(o.otherDivTaxable) * T.div[1];
      provTax = Math.max(0, bracketTax(taxable, T.br) - credits);
      if (T.surtax) provTax += T.surtax.reduce((t, [over, r]) => t + Math.max(0, provTax - over) * r, 0); // Ontario: before the dividend credit
      provTax = Math.max(0, provTax - dtc);
      if (T.onRed) provTax = Math.max(0, provTax - Math.max(0, T.onRed * 2 - provTax));
      if (T.red) provTax = Math.max(0, provTax - Math.max(0, T.red.max - Math.max(0, net - T.red.from) * T.red.rate));
      if (T.ohp) provTax += ohp(taxable);
      steps.push([`${NAMES[x.province]} tax`, provTax]);
    }
    if (seCpp + seCpp2 > 0) steps.push(['CPP on self-employment (Schedule 8)', seCpp + seCpp2]);
    const total = fedTax + (provTax || 0) + seCpp + seCpp2;
    const paid = n(x.taxPaid);
    steps.push(['Income tax already deducted (line 43700)', paid ? -paid : 0]);
    const result = paid - total; // positive = refund
    return { year: yr, yearNote: yr !== x.year ? `Uses ${yr} rates` : '', steps: steps.map(([l, v]) => [l, r2(v)]),
      income: r2(income), net: r2(net), taxable: r2(taxable), fedTax: r2(fedTax), provTax: provTax == null ? null : r2(provTax), seCpp: r2(seCpp + seCpp2),
      total: r2(total), paid: r2(paid), result: r2(result), provIncluded: provTax != null,
      provName: NAMES[x.province] || '',
      marginal: F.br.find(b => taxable < b[0])[1] + (T ? T.br.find(b => taxable < b[0])[1] : 0),
      medThreshold: { fed: r2(Math.min(F.medMax, net * .03)) } };
  }
  // Medical claim comparison between spouses: claim goes on the return with the lower threshold.
  function medicalThreshold(year, net){ const F = (P[year] || P[2027]).fed; return { fed: Math.min(F.medMax, n(net) * .03), low: F.low }; }
  window.TaxKeepEstimate = { estimate, medicalThreshold, MB, P, PROV, NAMES };
})();
