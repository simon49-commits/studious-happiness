/* TaxKeep mileage: one tap at the start of a shift, then every drive is measured and split by itself.
   Only distance and times are kept. Where you went never leaves the phone and isn't saved. */
window.TKDrive = (function(){
  const KEY = 'taxkeep_drive', STOP = 6 * 60e3; let id = null, cb = null, d = { on:false, cur:null, trips:[] };
  try { d = { ...d, ...JSON.parse(localStorage.getItem(KEY) || '{}') }; } catch(e){}
  const save = () => { try { localStorage.setItem(KEY, JSON.stringify(d)); } catch(e){} if (cb) cb(); };
  const P = () => window.Capacitor && Capacitor.Plugins && Capacitor.Plugins.BackgroundGeolocation;
  const m = (a, b) => { const R = 6371000, r = Math.PI / 180, x = (b.lat - a.lat) * r, y = (b.lon - a.lon) * r, h = Math.sin(x / 2) ** 2 + Math.cos(a.lat * r) * Math.cos(b.lat * r) * Math.sin(y / 2) ** 2; return 2 * R * Math.asin(Math.sqrt(h)); };
  let last = null; // the newest position, in memory only
  function close(){ const c = d.cur; d.cur = null; if (c && c.m >= 500) d.trips.push({ id:'t' + c.a.toString(36), a:c.a, b:c.b, km:Math.round(c.m / 100) / 10 }); }
  function point(l){
    const p = { lat:l.latitude, lon:l.longitude, t:l.time || Date.now() }; if (l.simulated || !(l.accuracy <= 60)) return;
    if (last && p.t <= last.t) return;
    if (d.cur && p.t - d.cur.b > STOP) close();                     // parked for a while: that drive is over
    if (last){ const dist = m(last, p), sec = (p.t - last.t) / 1000, v = dist / Math.max(1, sec);
      if (v > 60){ last = p; return; }                              // a GPS jump, not a car
      if (dist < 15) return;                                        // standing still; keep the old anchor so drift never adds up
      if (d.cur || v > 3){ if (!d.cur) d.cur = { a:last.t < p.t - STOP ? p.t : last.t, b:p.t, m:0 }; if (p.t - last.t < STOP * 2 || v > 3) d.cur.m += dist; if (v > 1.5) d.cur.b = p.t; } }
    last = p; save();
  }
  async function start(){ const g = P(); if (!g) throw new Error('Automatic mileage works in the installed Android app.');
    if (id) return; try { const n = Capacitor.Plugins.LocalNotifications; if (n) await n.requestPermissions(); } catch(e){}
    id = await g.addWatcher({ backgroundTitle:'TaxKeep is measuring your drives', backgroundMessage:'Open TaxKeep and tap Stop when your shift ends.', requestPermissions:true, stale:false, distanceFilter:25 }, (l, err) => { if (err){ if (err.code === 'NOT_AUTHORIZED'){ stop(); if (typeof toast === 'function') toast('Allow location for TaxKeep in Android settings to measure drives.'); } return; } if (l) point(l); });
    d.on = true; d.since = Date.now(); save(); }
  async function stop(){ const g = P(), i = id; id = null; last = null; close(); d.on = false; save(); if (g && i) await g.removeWatcher({ id:i }).catch(() => {}); }
  const take = t => { const x = d.trips.find(y => y.id === t); d.trips = d.trips.filter(y => y.id !== t); save(); return x; };
  return { start, stop, take, point, get on(){ return d.on; }, get live(){ return !!id; }, get trips(){ return d.trips; }, get km(){ return d.cur ? Math.round(d.cur.m / 100) / 10 : 0; }, listen:f => { cb = f; }, resume:() => { if (d.on && P() && !id) start().catch(() => {}); } };
})();
