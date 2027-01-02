/* TaxKeep sharing: connect to a preparer, send a package, answer requests, message, get the finished return.
   The preparer only ever gets what is sent here. Rules are enforced in the database (supabase/pro.sql). */
(function(){
  const c = () => TaxKeepCloud.client();
  const fr = e => { const m = String((e && e.message) || e || ''); return new Error(/find_firm|my_preparers|connect_firm|send_package|schema cache|Bucket not found/i.test(m) && /find the function|does not exist|schema cache|not found/i.test(m) ? 'Preparer sharing isn\'t switched on yet. (One database step is still to be done.)' : TaxKeepCloud.friendly(e)); };
  const ok = r => { if (r.error) throw fr(r.error); return r.data; };
  const rpc = async (f, a) => ok(await (await c()).rpc(f, a || {}));
  const SENT = 'taxkeep_shared'; const sent = e => { try { return (JSON.parse(localStorage.getItem(SENT) || '{}'))[e] || {}; } catch(x){ return {}; } };
  const saveSent = (e, v) => { try { const a = JSON.parse(localStorage.getItem(SENT) || '{}'); a[e] = v; localStorage.setItem(SENT, JSON.stringify(a)); } catch(x){} };
  async function up(e, id, file){ const s = (await c()).storage.from('shared'); ok(await s.upload(`${e}/client/${id}`, TaxKeepCloud.toBlob(file.dataUrl), { upsert:true, contentType:file.type || undefined })); }
  // files: [{id, size}] - only photos that are new or changed since the last send are uploaded
  async function send(e, data, files, getFile, onProgress){
    const m = sent(e), map = {}; let n = 0, missing = 0;
    for (const f of files){ if (m[f.id] !== f.size){ const x = await getFile(f.id).catch(() => null); if (x && x.dataUrl){ await up(e, f.id, x); m[f.id] = f.size; saveSent(e, m); } else { missing++; n++; continue; } } map[f.id] = f.size; onProgress && onProgress(++n, files.length); }
    const v = await rpc('send_package', { e, d:data, f:map });
    const gone = Object.keys(m).filter(id => !(id in map)); if (gone.length){ await (await c()).storage.from('shared').remove(gone.map(id => `${e}/client/${id}`)).catch(() => {}); gone.forEach(id => delete m[id]); }
    saveSent(e, m); return { version:v, missing };
  }
  async function detail(e){ const k = await c(); const q = (t, o, asc) => k.from(t).select('*').eq('engagement_id', e).order(o, { ascending:asc }).limit(200).then(ok);
    const [requests, messages, deliveries, activity] = await Promise.all([q('requests','created_at',true), q('messages','created_at',true), q('deliveries','created_at',false), q('activity','at',false)]); return { requests, messages, deliveries, activity }; }
  async function message(e, body, name){ ok(await (await c()).from('messages').insert({ engagement_id:e, side:'client', body, sender_name:name || '' })); }
  async function answer(e, r, text, file){ const fs = []; if (file){ const id = 'req_' + r.slice(0, 8) + '_' + Date.now().toString(36); await up(e, id, file); fs.push({ id, name:file.name || 'File', type:file.type || '' }); } await rpc('answer_request', { r, a:text || '', f:fs }); }
  async function download(path){ const r = await (await c()).storage.from('shared').download(path); return ok(r); }
  async function disconnect(e){ const s = (await c()).storage.from('shared');
    for (const dir of ['client','firm']) for (;;){ const l = ok(await s.list(`${e}/${dir}`, { limit:100 })); if (!l || !l.length) break; const gone = ok(await s.remove(l.map(o => `${e}/${dir}/${o.name}`))); if (!gone || !gone.length) break; }
    await rpc('disconnect_firm', { e }); saveSent(e, {}); }
  window.TaxKeepShare = { find:code => rpc('find_firm', { c:code }), connect:(code, name, y) => rpc('connect_firm', { c:code, my_name:name || '', tax_year:y }), list:() => rpc('my_preparers'), send, detail, message, answer, download, disconnect,
    read:e => rpc('read_messages', { e }), approve:(d, name) => rpc('approve_delivery', { d, full_name:name }) };
})();
