/* TaxKeep Pro data layer. Two back ends with the same functions: the real one (Supabase, rules in supabase/pro.sql) and the sample firm, which never leaves the browser. */
(function(){
  const sb = () => TaxKeepCloud.client();
  const bad = e => { const m = String((e && e.message) || e); return new Error(/schema cache|does not exist|could not find the/i.test(m) ? 'TaxKeep Pro\'s database step hasn\'t been run yet.' : TaxKeepCloud.friendly(e)); };
  const ok = r => { if (r.error) throw bad(r.error); return r.data; };
  async function all(q){ const out = []; for (let i = 0; ; i += 1000){ const d = ok(await q().range(i, i + 999)); out.push(...d); if (d.length < 1000) return out; } }
  const live = {
    kind:'live', uid:null,
    async start(){ await TaxKeepCloud.init(); const u = TaxKeepCloud.user(); this.uid = u && u.id; return u; },
    signIn: (e, p) => TaxKeepCloud.signIn(e, p), signUp: (e, p) => TaxKeepCloud.signUp(e, p), signOut: () => TaxKeepCloud.signOut(), reset: e => TaxKeepCloud.resetPassword(e),
    createFirm: async (n, me) => ok(await (await sb()).rpc('create_firm', { firm_name:n, my_name:me })), joinFirm: async (t, me) => ok(await (await sb()).rpc('join_firm', { team:t, my_name:me })),
    async load(){
      const c = await sb(); this.uid = TaxKeepCloud.user().id; const firms = ok(await c.from('firms').select('*')); if (!firms.length) return null; const firm = firms[0];
      const [members, files, um, rq, dl] = await Promise.all([ c.from('firm_members').select('*').eq('firm_id', firm.id).order('joined_at').then(ok), all(() => c.from('engagements').select('*').eq('firm_id', firm.id).order('id')),
        all(() => c.from('messages').select('engagement_id').eq('side', 'client').is('read_at', null).order('id')), all(() => c.from('requests').select('engagement_id,status').in('status', ['open','answered']).order('id')), all(() => c.from('deliveries').select('engagement_id,approved_at').order('id')) ]);
      const by = (a, f) => a.reduce((m, x) => { if (!f || f(x)) m[x.engagement_id] = (m[x.engagement_id] || 0) + 1; return m; }, {});
      const U = by(um), O = by(rq, x => x.status === 'open'), A = by(rq, x => x.status === 'answered'), P = by(dl, x => !x.approved_at), K = by(dl, x => x.approved_at);
      files.forEach(f => Object.assign(f, { fee:+f.fee, unread:U[f.id] || 0, open:O[f.id] || 0, answered:A[f.id] || 0, waitApprove:P[f.id] || 0, approved:K[f.id] || 0 }));
      return { firm, members, files, me:this.uid };
    },
    async pkg(id, n){ return ok(await (await sb()).from('packages').select('version,data,files,sent_at').eq('engagement_id', id).order('version', { ascending:false }).limit(n || 2)); },
    async open(id){ const c = await sb(), q = (t, asc) => c.from(t).select('*').eq('engagement_id', id).order(t === 'activity' ? 'at' : 'created_at', { ascending:asc }).limit(300).then(ok);
      const [packages, requests, messages, deliveries, activity] = await Promise.all([this.pkg(id, 2), q('requests', true), q('messages', true), q('deliveries', false), q('activity', false)]); c.rpc('log_view', { e:id }).then(() => {}); return { packages, requests, messages, deliveries, activity }; },
    async update(id, p){ const r = ok(await (await sb()).from('engagements').update(p).eq('id', id).select('id')); if (!r.length) throw new Error('That change wasn\'t allowed.'); },
    async work(id, p){ const c = await sb(), cur = ok(await c.from('engagements').select('work').eq('id', id).single()).work || {}; for (const k in p) cur[k] = p[k] && typeof p[k] === 'object' && !Array.isArray(p[k]) ? { ...(cur[k] || {}), ...p[k] } : p[k]; await this.update(id, { work:cur }); return cur; },
    async add(rows){ return ok(await (await sb()).from('engagements').insert(rows).select('*')); },
    async remove(id){ const s = (await sb()).storage.from('shared'); for (const d of ['client','firm']) for (;;){ const l = ok(await s.list(`${id}/${d}`, { limit:100 })); if (!l.length) break; const g = ok(await s.remove(l.map(o => `${id}/${d}/${o.name}`))); if (!g.length) break; }
      const r = ok(await (await sb()).from('engagements').delete().eq('id', id).select('id')); if (!r.length) throw new Error('Only the firm owner can delete a client.'); },
    invite: async id => ok(await (await sb()).rpc('make_invite', { e:id })),
    request: async (id, label, detail) => ok(await (await sb()).from('requests').insert({ engagement_id:id, label, detail:detail || '' })),
    reqStatus: async (rid, status) => ok(await (await sb()).from('requests').update({ status }).eq('id', rid)), reqDelete: async rid => ok(await (await sb()).from('requests').delete().eq('id', rid)),
    say: async (id, body, name) => ok(await (await sb()).from('messages').insert({ engagement_id:id, side:'firm', body, sender_name:name })),
    async deliver(id, file, note){ const safe = file.name.replace(/[^\w.\- ]+/g, '_').slice(-80), path = `${id}/firm/${Date.now().toString(36)}_${safe}`, c = await sb(); ok(await c.storage.from('shared').upload(path, file, { contentType:file.type || 'application/pdf' })); ok(await c.from('deliveries').insert({ engagement_id:id, name:file.name.slice(0, 120), path, note:note || '' })); },
    async undeliver(x){ const c = await sb(); ok(await c.from('deliveries').delete().eq('id', x.id)); await c.storage.from('shared').remove([x.path]); },
    async fileUrl(id, fid){ const b = ok(await (await sb()).storage.from('shared').download(`${id}/client/${fid}`)); return { url:URL.createObjectURL(b), type:b.type }; },
    async pathUrl(p){ const b = ok(await (await sb()).storage.from('shared').download(p)); return { url:URL.createObjectURL(b), type:b.type, blob:b }; },
    firmSave: async (id, p) => ok(await (await sb()).from('firms').update(p).eq('id', id)), newTeam: async () => ok(await (await sb()).rpc('new_team_code')),
    kick: async (f, u) => ok(await (await sb()).from('firm_members').delete().eq('firm_id', f).eq('user_id', u)),
  };
  let D = null; const now = () => new Date().toISOString(), cp = o => JSON.parse(JSON.stringify(o)), F = id => D.files.find(f => f.id === id), act = (id, w, what) => { D.detail[id].activity.unshift({ who:w, what, at:now() }); F(id).last_activity = now(); };
  const demo = {
    kind:'demo', uid:'you', async start(){ D = TKDemo(); return { id:'you', email:'you@example.com' }; }, signOut: async () => {},
    async load(){ D.files.forEach(f => { const d = D.detail[f.id]; Object.assign(f, { unread:d.messages.filter(m => m.side === 'client' && !m.read_at).length, open:d.requests.filter(r => r.status === 'open').length, answered:d.requests.filter(r => r.status === 'answered').length, waitApprove:d.deliveries.filter(x => !x.approved_at).length, approved:d.deliveries.filter(x => x.approved_at).length }); }); return cp({ firm:D.firm, members:D.members, files:D.files, me:'you' }); },
    async pkg(id, n){ return cp(D.detail[id].packages.slice(0, n || 2)); },
    async open(id){ D.detail[id].messages.forEach(m => { if (m.side === 'client') m.read_at = m.read_at || now(); }); return cp(D.detail[id]); },
    async update(id, p){ Object.assign(F(id), p); }, async work(id, p){ const w = F(id).work; for (const k in p) w[k] = p[k] && typeof p[k] === 'object' && !Array.isArray(p[k]) ? { ...(w[k] || {}), ...p[k] } : p[k]; return cp(w); },
    async add(rows){ return [].concat(rows).map(r => { const f = { client_email:'', phone:'', assigned_to:null, fee:0, paid:false, tags:[], due:null, self_employed:false, notes:'', work:{}, client_id:null, invite:null, last_package:null, status:'invited', created_at:now(), last_activity:now(), ...r, id:'demo' + (D.files.length + 1) + Math.random().toString(36).slice(2, 5) }; D.files.push(f); D.detail[f.id] = { packages:[], requests:[], messages:[], deliveries:[], activity:[] }; return cp(f); }); },
    async remove(id){ D.files = D.files.filter(f => f.id !== id); }, async invite(id){ const f = F(id); f.invite = f.invite || 'DEMO' + Math.floor(1000 + Math.random() * 9000) + 'X'; return f.invite; },
    async request(id, label, detail){ D.detail[id].requests.push({ id:'q' + Math.random().toString(36).slice(2), label, detail:detail || '', status:'open', answer:'', files:[], created_at:now() }); act(id, 'You', 'asked for: ' + label); },
    async reqStatus(rid, s){ Object.values(D.detail).forEach(d => d.requests.forEach(r => { if (r.id === rid) r.status = s; })); }, async reqDelete(rid){ Object.values(D.detail).forEach(d => { d.requests = d.requests.filter(r => r.id !== rid); }); },
    async say(id, body, name){ D.detail[id].messages.push({ id:'m' + Math.random(), side:'firm', sender_name:name, body, created_at:now(), read_at:null }); F(id).last_activity = now(); },
    async deliver(id, file, note){ D.detail[id].deliveries.unshift({ id:'d' + Math.random(), name:file.name, path:URL.createObjectURL(file), note:note || '', created_at:now(), approved_at:null }); act(id, 'You', 'sent the finished return'); }, async undeliver(x){ Object.values(D.detail).forEach(d => { d.deliveries = d.deliveries.filter(y => y.id !== x.id); }); },
    async fileUrl(id, fid){ for (const p of D.detail[id].packages){ const u = D && window.TKDemo && D.picture(p.data, fid); if (u) return { url:u, type:'image/svg+xml' }; } throw new Error('No picture'); },
    async pathUrl(p){ if (p === 'demo') throw new Error('The sample returns don\'t have a real PDF.'); return { url:p, type:'application/pdf' }; },
    async firmSave(id, p){ Object.assign(D.firm, p); }, async newTeam(){ return D.firm.team_code = 'TEAM' + Math.random().toString(36).slice(2, 8).toUpperCase(); }, async kick(f, u){ D.members = D.members.filter(m => m.user_id !== u); D.files.forEach(x => { if (x.assigned_to === u) x.assigned_to = null; }); },
  };
  window.TKData = { live, demo };
})();
