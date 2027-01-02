// TaxKeep receipt-mail: Brevo sends each email that arrives at <your code>@<receipt domain> here.
// Secrets to set in Supabase > Edge Functions > Secrets: BREVO_KEY, HOOK_KEY. Turn OFF "Verify JWT" for this function.
// Nothing is trusted from the email except the code it was sent to. Photos and PDFs go to that person's private vault.
const env = (k: string) => Deno.env.get(k) || "";
const URL_ = env("SUPABASE_URL");
const KEY = (() => { try { return JSON.parse(env("SUPABASE_SECRET_KEYS")).default; } catch { return ""; } })() || env("SUPABASE_SERVICE_ROLE_KEY");
const BREVO = env("BREVO_API") || "https://api.brevo.com/v3";
const H = { apikey: KEY, ...(KEY.startsWith("sb_") ? {} : { authorization: `Bearer ${KEY}` }) } as Record<string, string>;
const OK_TYPES = /^(application\/pdf|image\/(jpeg|png|webp|gif))$/;
const same = (a: string, b: string) => { if (!a || a.length !== b.length) return false; let d = 0; for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i); return d === 0; };
const text = (s: unknown, n: number) => String(s ?? "").replace(/\u0000/g, "").slice(0, n);

async function one(m: any) {
  const to = [...(m.To || []), ...(m.Cc || []), ...(m.Recipients || [])].map((x: any) => String(x?.Address ?? x).toLowerCase());
  const codes = [...new Set(to.map((a) => a.split("@")[0]).filter((c) => /^[a-z0-9]{10}$/.test(c)))].slice(0, 2);
  for (const c of codes) {
    const r = await fetch(`${URL_}/rest/v1/rpc/mail_user`, { method: "POST", headers: { ...H, "content-type": "application/json" }, body: JSON.stringify({ c }) });
    if (!r.ok) throw new Error("lookup " + r.status);
    const uid = await r.json(); if (!uid) continue;
    const n = await fetch(`${URL_}/rest/v1/mail_in?user_id=eq.${uid}&select=id`, { headers: H }); if ((await n.json()).length >= 200) continue; // full: a runaway sender can't fill storage
    const files: unknown[] = [], id = crypto.randomUUID();
    for (const a of (m.Attachments || []).slice(0, 5)) {
      const type = String(a.ContentType || "").split(";")[0].toLowerCase(); if (!OK_TYPES.test(type) || Number(a.ContentLength) > 9e6 || !a.DownloadToken) continue;
      const f = await fetch(`${BREVO}/inbound/attachments/${encodeURIComponent(a.DownloadToken)}`, { headers: { "api-key": env("BREVO_KEY") } }); if (!f.ok) continue;
      const b = new Uint8Array(await f.arrayBuffer()); if (b.length > 9e6) continue;
      const path = `${uid}/mail_${id}_${files.length}`, u = await fetch(`${URL_}/storage/v1/object/vault/${path}`, { method: "POST", headers: { ...H, "content-type": type }, body: b });
      if (u.ok) files.push({ path, name: text(a.Name, 120), type });
    }
    const ins = await fetch(`${URL_}/rest/v1/mail_in?on_conflict=user_id,msg_id`, { method: "POST", headers: { ...H, "content-type": "application/json", prefer: "resolution=ignore-duplicates" },
      body: JSON.stringify({ id, user_id: uid, msg_id: text(m.MessageId, 300) || id, sender: text(m.From?.Name || m.From?.Address, 120), subject: text(m.Subject, 300), body: text(m.ExtractedMarkdownMessage || m.RawTextBody || String(m.RawHtmlBody || "").replace(/<(style|script)[\s\S]*?<\/\1>/gi, " ").replace(/<[^>]+>/g, " ").replace(/[ \t]+/g, " "), 12000), files }) });
    if (!ins.ok) throw new Error("save " + ins.status);
  }
}
Deno.serve({ port: Number(env("PORT")) || 8000 }, async (req) => {
  if (req.method !== "POST" || !same(new URL(req.url).searchParams.get("k") || "", env("HOOK_KEY"))) return new Response("no", { status: 401 });
  try { const b = await req.json(); for (const m of (b.items || [b]).slice(0, 20)) await one(m); return new Response("ok"); }
  catch (e) { console.error(String(e)); return new Response("try again", { status: 500 }); } // Brevo retries; msg_id stops doubles
});
