/* TaxKeep sharing: connect to a preparer, send a package, answer requests, message, get the finished return.
   The preparer only ever gets what is sent here. Rules are enforced in the database (supabase/pro.sql). */
(function(){
  const c = () => TaxKeepCloud.client();
  const fr = e => { const m = String((e && e.message) || e || ''); return new Error(/find_firm|my_preparers|my_settings|households|connect_firm|send_package|schema cache|Bucket not found/i.test(m) && /find the function|does not exist|schema cache|not found/i.test(m) ? 'Preparer sharing isn\'t switched on yet. (One database step is still to be done.)' : TaxKeepCloud.friendly(e)); };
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
    for (const dir of ['client','firm']) /* a signed T183 stays with the firm, as CRA requires */ for (;;){ const l = ok(await s.list(`${e}/${dir}`, { limit:100 })); if (!l || !l.length) break; const gone = ok(await s.remove(l.map(o => `${e}/${dir}/${o.name}`))); if (!gone || !gone.length) break; }
    await rpc('disconnect_firm', { e }); saveSent(e, {}); }
  // Sign a T183: the time comes from the server, then the signed copy is locked.
  async function signT183(x, e, name, make){ const at = await rpc('sign_t183', { d:x.id, full_name:name }), bytes = await make(at); const h = [...new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))].map(b => b.toString(16).padStart(2, '0')).join('');
    const up2 = await (await c()).storage.from('shared').upload(`${e}/signed/${x.id}.pdf`, new Blob([bytes], { type:'application/pdf' }), { contentType:'application/pdf' }); if (up2.error && !/exists|duplicate/i.test(up2.error.message)) throw fr(up2.error); await rpc('attach_t183', { d:x.id, hash:h }); return at; }
  /* ---- household ---- */
  const house = async () => { const k = await c(), h = ok(await k.from('households').select('id,code').maybeSingle()); if (!h) return null; return { ...h, people:ok(await k.from('household_members').select('user_id,name')) }; };
  const famRows = async since => { let q = (await c()).from('household_receipts').select('*').order('updated_at').limit(1000); if (since) q = q.gt('updated_at', since); return ok(await q); };
  async function famPut(h, r, file, who, gone){ const k = await c(); if (gone) await k.storage.from('family').remove([`${h}/${r.id}`]).catch(() => {}); else if (file && file.dataUrl) ok(await k.storage.from('family').upload(`${h}/${r.id}`, TaxKeepCloud.toBlob(file.dataUrl), { upsert:true, contentType:file.type || undefined })); const { fam, ...d } = r; await rpc('put_family', { rid:r.id, d, who:who || null, gone:!!gone }); }
  const famFile = async (h, id) => { const b = ok(await (await c()).storage.from('family').download(`${h}/${id}`)); return { name:id, type:b.type, dataUrl:await TaxKeepCloud.toDataUrl(b) }; };
  /* ---- receipts by email ---- */
  const mail = async () => ok(await (await c()).from('mail_in').select('*').order('received_at', { ascending:false }).limit(50));
  const mailFile = async path => { const b = ok(await (await c()).storage.from('vault').download(path)); return { name:path.split('/').pop(), type:b.type, dataUrl:await TaxKeepCloud.toDataUrl(b) }; };
  async function mailDone(x){ const k = await c(); if ((x.files || []).length) await k.storage.from('vault').remove(x.files.map(f => f.path)).catch(() => {}); ok(await k.from('mail_in').delete().eq('id', x.id)); }
  const settings = async () => (await rpc('my_settings'))[0], setAlerts = async on => ok(await (await c()).from('people').update({ alerts:on }).eq('user_id', TaxKeepCloud.user().id));
  window.TaxKeepShare = { signT183, house, famRows, famPut, famFile, makeHouse:n => rpc('make_household', { my_name:n || '' }), joinHouse:(k, n) => rpc('join_household', { c:k, my_name:n || '' }), leaveHouse:() => rpc('leave_household'), mail, mailFile, mailDone, settings, setAlerts,
    slots:e => rpc('open_slots', { e }), book:(e, s) => rpc('book_slot', { e, s }), unbook:e => rpc('cancel_slot', { e }), paid:e => rpc('claim_paid', { e }), find:code => rpc('find_firm', { c:code }), connect:(code, name, y) => rpc('connect_firm', { c:code, my_name:name || '', tax_year:y }), list:() => rpc('my_preparers'), send, detail, message, answer, download, disconnect,
    read:e => rpc('read_messages', { e }), approve:(d, name) => rpc('approve_delivery', { d, full_name:name }) };
})();
