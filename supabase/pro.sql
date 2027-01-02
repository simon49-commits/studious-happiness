-- TaxKeep Pro: lets a client share their tax package with a preparer or firm.
-- Run once in Supabase > SQL Editor > New query > Run, AFTER setup.sql. Safe to run again.
--
-- The rules, enforced by the database itself:
--   * A firm sees only what a client chose to send it. It never sees a client's backup.
--   * A client sees only their own file, never the firm's private notes, fees or other clients.
--   * The client can disconnect at any time. Their packages, messages and requests are then deleted.

create table if not exists public.firms (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(name) between 2 and 80),
  owner uuid not null references auth.users(id) on delete restrict,
  code text not null unique,        -- clients type this to connect
  team_code text not null unique,   -- staff type this to join the firm
  settings jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);
create table if not exists public.firm_members (
  firm_id uuid not null references public.firms(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null default 'preparer' check (role in ('owner','preparer')),
  name text not null default '', email text not null default '',
  joined_at timestamptz not null default now(),
  primary key (firm_id, user_id)
);
create table if not exists public.engagements (      -- one client, one tax year
  id uuid primary key default gen_random_uuid(),
  firm_id uuid not null references public.firms(id) on delete cascade,
  client_id uuid references auth.users(id) on delete set null,
  invite text unique,                                -- single-use code for a client the firm added itself
  client_name text not null check (char_length(client_name) between 1 and 120),
  client_email text not null default '', phone text not null default '',
  year int not null check (year between 2015 and 2100),
  status text not null default 'invited' check (status in ('invited','waiting','ready','preparing','review','approval','filed')),
  assigned_to uuid references auth.users(id) on delete set null,
  fee numeric(10,2) not null default 0, paid boolean not null default false,
  tags text[] not null default '{}', due date, self_employed boolean not null default false,
  notes text not null default '', work jsonb not null default '{}'::jsonb,   -- private to the firm
  last_package timestamptz, last_activity timestamptz not null default now(), created_at timestamptz not null default now()
);
create unique index if not exists engagements_client_year on public.engagements (firm_id, client_id, year) where client_id is not null;
create index if not exists engagements_firm on public.engagements (firm_id, year);
create index if not exists engagements_client on public.engagements (client_id);
create table if not exists public.packages (         -- what the client sent, every version kept
  id uuid primary key default gen_random_uuid(),
  engagement_id uuid not null references public.engagements(id) on delete cascade,
  version int not null default 1, data jsonb not null check (pg_column_size(data) < 4000000),
  files jsonb not null default '{}'::jsonb, sent_at timestamptz not null default now()
);
create index if not exists packages_eng on public.packages (engagement_id, version desc);
create table if not exists public.requests (
  id uuid primary key default gen_random_uuid(),
  engagement_id uuid not null references public.engagements(id) on delete cascade,
  label text not null check (char_length(label) between 1 and 300), detail text not null default '' check (char_length(detail) < 2000),
  status text not null default 'open' check (status in ('open','answered','done')),
  answer text not null default '' check (char_length(answer) < 4000), files jsonb not null default '[]'::jsonb,
  created_at timestamptz not null default now(), answered_at timestamptz
);
create index if not exists requests_eng on public.requests (engagement_id);
create table if not exists public.messages (
  id uuid primary key default gen_random_uuid(),
  engagement_id uuid not null references public.engagements(id) on delete cascade,
  side text not null check (side in ('client','firm')), sender uuid not null default auth.uid(), sender_name text not null default '',
  body text not null check (char_length(body) between 1 and 4000),
  created_at timestamptz not null default now(), read_at timestamptz
);
create index if not exists messages_eng on public.messages (engagement_id, created_at);
create table if not exists public.deliveries (       -- finished returns the firm sends back
  id uuid primary key default gen_random_uuid(),
  engagement_id uuid not null references public.engagements(id) on delete cascade,
  name text not null, path text not null, note text not null default '',
  created_at timestamptz not null default now(), approved_at timestamptz, approved_name text
);
create index if not exists deliveries_eng on public.deliveries (engagement_id);
create table if not exists public.activity (         -- the client can see who opened their file and when
  id bigint generated always as identity primary key,
  engagement_id uuid not null references public.engagements(id) on delete cascade,
  who text not null default '', what text not null, at timestamptz not null default now()
);
create index if not exists activity_eng on public.activity (engagement_id, at desc);

-- ---------- helpers ----------
create or replace function public.is_firm(f uuid) returns boolean language sql stable security definer set search_path = '' as
$$ select exists (select 1 from public.firm_members m where m.firm_id = f and m.user_id = auth.uid()) $$;
create or replace function public.is_eng_firm(e uuid) returns boolean language sql stable security definer set search_path = '' as
$$ select exists (select 1 from public.engagements g join public.firm_members m on m.firm_id = g.firm_id where g.id = e and m.user_id = auth.uid()) $$;
create or replace function public.is_eng_client(e uuid) returns boolean language sql stable security definer set search_path = '' as
$$ select exists (select 1 from public.engagements g where g.id = e and g.client_id = auth.uid()) $$;
create or replace function public.path_eng(p text) returns uuid language plpgsql immutable set search_path = '' as
$$ begin return split_part(p, '/', 1)::uuid; exception when others then return null; end $$;
create or replace function public.new_code(n int) returns text language sql volatile set search_path = '' as
$$ select string_agg(substr('ABCDEFGHJKMNPQRSTUVWXYZ23456789', 1 + get_byte(u.b, i) % 31, 1), '')
   from (select decode(replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''), 'hex') as b) u, generate_series(7, 7 + n) i where i <> 8 and i <= 7 + n $$;
create or replace function public.log_it(e uuid, w text, t text) returns void language sql security definer set search_path = '' as
$$ insert into public.activity (engagement_id, who, what) values (e, w, t); update public.engagements set last_activity = now() where id = e; $$;
create or replace function public.my_firm_name(e uuid) returns text language sql stable security definer set search_path = '' as
$$ select coalesce(nullif(m.name, ''), 'Preparer') from public.engagements g join public.firm_members m on m.firm_id = g.firm_id and m.user_id = auth.uid() where g.id = e $$;

-- ---------- who can do what ----------
alter table public.firms enable row level security;        alter table public.firm_members enable row level security;
alter table public.engagements enable row level security;  alter table public.packages enable row level security;
alter table public.requests enable row level security;     alter table public.messages enable row level security;
alter table public.deliveries enable row level security;   alter table public.activity enable row level security;
revoke all on public.firms, public.firm_members, public.engagements, public.packages, public.requests, public.messages, public.deliveries, public.activity from anon, authenticated;

grant select on public.firms, public.firm_members, public.engagements, public.packages, public.requests, public.messages, public.deliveries, public.activity to authenticated;
grant update (name, settings) on public.firms to authenticated;
grant delete on public.firm_members, public.engagements, public.requests, public.deliveries to authenticated;
grant insert (firm_id, client_name, client_email, phone, year, status, assigned_to, fee, tags, due, self_employed, notes, work) on public.engagements to authenticated;
grant update (client_name, client_email, phone, status, assigned_to, fee, paid, tags, due, self_employed, notes, work) on public.engagements to authenticated;
grant insert (engagement_id, label, detail) on public.requests to authenticated;
grant update (label, detail, status) on public.requests to authenticated;
grant insert (engagement_id, side, sender_name, body) on public.messages to authenticated;
grant insert (engagement_id, name, path, note) on public.deliveries to authenticated;

do $$ declare r record; begin
  for r in select policyname, tablename from pg_policies where schemaname = 'public' and policyname like 'pro:%' loop
    execute format('drop policy %I on public.%I', r.policyname, r.tablename); end loop;
  for r in select policyname from pg_policies where schemaname = 'storage' and tablename = 'objects' and policyname like 'pro:%' loop
    execute format('drop policy %I on storage.objects', r.policyname); end loop;
end $$;
create policy "pro: firm read"    on public.firms for select to authenticated using (public.is_firm(id));
create policy "pro: firm update"  on public.firms for update to authenticated using (owner = auth.uid()) with check (owner = auth.uid());
create policy "pro: team read"    on public.firm_members for select to authenticated using (public.is_firm(firm_id));
create policy "pro: team remove"  on public.firm_members for delete to authenticated using (role <> 'owner' and (user_id = auth.uid() or exists (select 1 from public.firms f where f.id = firm_id and f.owner = auth.uid())));
create policy "pro: file read"    on public.engagements for select to authenticated using (public.is_firm(firm_id));
create policy "pro: file add"     on public.engagements for insert to authenticated with check (public.is_firm(firm_id));
create policy "pro: file update"  on public.engagements for update to authenticated using (public.is_firm(firm_id)) with check (public.is_firm(firm_id));
create policy "pro: file delete"  on public.engagements for delete to authenticated using (exists (select 1 from public.firms f where f.id = firm_id and f.owner = auth.uid()));
create policy "pro: packages read" on public.packages for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));
create policy "pro: requests read" on public.requests for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));
create policy "pro: requests add"  on public.requests for insert to authenticated with check (public.is_eng_firm(engagement_id));
create policy "pro: requests edit" on public.requests for update to authenticated using (public.is_eng_firm(engagement_id)) with check (public.is_eng_firm(engagement_id));
create policy "pro: requests del"  on public.requests for delete to authenticated using (public.is_eng_firm(engagement_id));
create policy "pro: messages read" on public.messages for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));
create policy "pro: messages add"  on public.messages for insert to authenticated with check ((side = 'firm' and public.is_eng_firm(engagement_id)) or (side = 'client' and public.is_eng_client(engagement_id)));
create policy "pro: deliver read"  on public.deliveries for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));
create policy "pro: deliver add"   on public.deliveries for insert to authenticated with check (public.is_eng_firm(engagement_id) and path like engagement_id::text || '/firm/%');
create policy "pro: deliver del"   on public.deliveries for delete to authenticated using (public.is_eng_firm(engagement_id) and approved_at is null);
create policy "pro: activity read" on public.activity for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));

-- ---------- firm actions ----------
create or replace function public.create_firm(firm_name text, my_name text) returns uuid language plpgsql security definer set search_path = '' as $$
declare f uuid; begin
  if auth.uid() is null then raise exception 'Sign in first.'; end if;
  if exists (select 1 from public.firm_members where user_id = auth.uid()) then raise exception 'You already belong to a firm.'; end if;
  insert into public.firms (name, owner, code, team_code) values (trim(firm_name), auth.uid(), public.new_code(6), public.new_code(10)) returning id into f;
  insert into public.firm_members (firm_id, user_id, role, name, email) values (f, auth.uid(), 'owner', left(trim(my_name), 80), coalesce((select email from auth.users where id = auth.uid()), ''));
  return f; end $$;
create or replace function public.join_firm(team text, my_name text) returns uuid language plpgsql security definer set search_path = '' as $$
declare f uuid; begin
  if auth.uid() is null then raise exception 'Sign in first.'; end if;
  if exists (select 1 from public.firm_members where user_id = auth.uid()) then raise exception 'You already belong to a firm.'; end if;
  select id into f from public.firms where team_code = upper(trim(team));
  if f is null then raise exception 'That team code isn''t right.'; end if;
  insert into public.firm_members (firm_id, user_id, name, email) values (f, auth.uid(), left(trim(my_name), 80), coalesce((select email from auth.users where id = auth.uid()), ''));
  return f; end $$;
create or replace function public.new_team_code() returns text language plpgsql security definer set search_path = '' as $$
declare c text := public.new_code(10); begin
  update public.firms set team_code = c where owner = auth.uid(); if not found then raise exception 'Only the firm owner can do that.'; end if; return c; end $$;
create or replace function public.make_invite(e uuid) returns text language plpgsql security definer set search_path = '' as $$
declare c text; begin
  if not public.is_eng_firm(e) then raise exception 'Not your client.'; end if;
  select invite into c from public.engagements where id = e and client_id is null;
  if c is null then c := public.new_code(9); update public.engagements set invite = c where id = e and client_id is null; if not found then raise exception 'This client is already connected.'; end if; end if;
  return c; end $$;
create or replace function public.log_view(e uuid) returns void language plpgsql security definer set search_path = '' as $$
declare w text; begin
  if not public.is_eng_firm(e) then return; end if; w := public.my_firm_name(e);
  if not exists (select 1 from public.activity where engagement_id = e and what = 'opened the file' and who = w and at > now() - interval '1 hour') then
    insert into public.activity (engagement_id, who, what) values (e, w, 'opened the file'); end if;
  update public.messages set read_at = now() where engagement_id = e and side = 'client' and read_at is null; end $$;

-- ---------- client actions ----------
create or replace function public.find_firm(c text) returns table (firm_name text, client_name text, tax_year int) language sql stable security definer set search_path = '' as $$
  select f.name, null::text, null::int from public.firms f where auth.uid() is not null and f.code = upper(trim(c))
  union all select f.name, g.client_name, g.year from public.engagements g join public.firms f on f.id = g.firm_id where auth.uid() is not null and g.invite = upper(trim(c)) and g.client_id is null $$;
create or replace function public.connect_firm(c text, my_name text, tax_year int) returns uuid language plpgsql security definer set search_path = '' as $$
declare f uuid; e uuid; old uuid; nm text := left(coalesce(nullif(trim(my_name), ''), 'Client'), 120); mail text; begin
  if auth.uid() is null then raise exception 'Sign in first.'; end if;
  select coalesce(email, '') into mail from auth.users where id = auth.uid();
  select g.id, g.firm_id into e, f from public.engagements g where g.invite = upper(trim(c)) and g.client_id is null for update;
  if e is not null then
    if (select g.year from public.engagements g where g.id = e) <> tax_year then raise exception 'That code is for tax year %. Change the year at the top of TaxKeep first.', (select g.year from public.engagements g where g.id = e); end if;
    select g.id into old from public.engagements g where g.firm_id = f and g.client_id = auth.uid() and g.year = tax_year;
    if old is not null then return old; end if;
    update public.engagements set client_id = auth.uid(), invite = null, status = case when status = 'invited' then 'waiting' else status end,
      client_email = case when client_email = '' then mail else client_email end where id = e;
  else
    select id into f from public.firms where code = upper(trim(c));
    if f is null then raise exception 'We couldn''t find that code. Check it with your preparer.'; end if;
    select g.id into e from public.engagements g where g.firm_id = f and g.client_id = auth.uid() and g.year = tax_year;
    if e is not null then return e; end if;
    insert into public.engagements (firm_id, client_id, client_name, client_email, year, status) values (f, auth.uid(), nm, mail, tax_year, 'waiting') returning id into e;
  end if;
  perform public.log_it(e, nm, 'connected'); return e; end $$;
create or replace function public.my_preparers() returns table (id uuid, firm_name text, year int, status text, last_package timestamptz, preparer text, unread int, open_requests int, to_approve int)
language sql stable security definer set search_path = '' as $$
  select g.id, f.name, g.year, g.status, g.last_package, (select m.name from public.firm_members m where m.firm_id = g.firm_id and m.user_id = g.assigned_to),
    (select count(*)::int from public.messages x where x.engagement_id = g.id and x.side = 'firm' and x.read_at is null),
    (select count(*)::int from public.requests x where x.engagement_id = g.id and x.status = 'open'),
    (select count(*)::int from public.deliveries x where x.engagement_id = g.id and x.approved_at is null)
  from public.engagements g join public.firms f on f.id = g.firm_id where g.client_id = auth.uid() order by g.year desc $$;
create or replace function public.send_package(e uuid, d jsonb, f jsonb) returns int language plpgsql security definer set search_path = '' as $$
declare v int; nm text; begin
  if not public.is_eng_client(e) then raise exception 'You''re not connected to this preparer.'; end if;
  select client_name into nm from public.engagements where id = e for update;
  select coalesce(max(version), 0) + 1 into v from public.packages where engagement_id = e;
  insert into public.packages (engagement_id, version, data, files) values (e, v, d, coalesce(f, '{}'::jsonb));
  delete from public.packages where engagement_id = e and version <= v - 10;
  update public.engagements set last_package = now(), self_employed = coalesce((d->'profile'->>'selfEmployed')::boolean, false),
    status = case when status in ('invited','waiting') then 'ready' else status end where id = e;
  perform public.log_it(e, nm, case when v = 1 then 'sent the tax package' else 'sent an updated package' end); return v; end $$;
create or replace function public.answer_request(r uuid, a text, f jsonb) returns void language plpgsql security definer set search_path = '' as $$
declare e uuid; l text; begin
  select engagement_id, label into e, l from public.requests where id = r;
  if e is null or not public.is_eng_client(e) then raise exception 'Not your request.'; end if;
  update public.requests set status = 'answered', answer = left(coalesce(a, ''), 3999), files = coalesce(f, '[]'::jsonb), answered_at = now() where id = r;
  perform public.log_it(e, (select client_name from public.engagements where id = e), 'answered: ' || l); end $$;
create or replace function public.read_messages(e uuid) returns void language plpgsql security definer set search_path = '' as $$
begin if public.is_eng_client(e) then update public.messages set read_at = now() where engagement_id = e and side = 'firm' and read_at is null; end if; end $$;
create or replace function public.approve_delivery(d uuid, full_name text) returns void language plpgsql security definer set search_path = '' as $$
declare e uuid; begin
  select engagement_id into e from public.deliveries where id = d;
  if e is null or not public.is_eng_client(e) then raise exception 'Not your return.'; end if;
  if char_length(trim(coalesce(full_name, ''))) < 2 then raise exception 'Type your full name.'; end if;
  update public.deliveries set approved_at = now(), approved_name = left(trim(full_name), 120) where id = d and approved_at is null;
  perform public.log_it(e, trim(full_name), 'reviewed the return and said it looks right'); end $$;
create or replace function public.disconnect_firm(e uuid) returns void language plpgsql security definer set search_path = '' as $$
begin if not public.is_eng_client(e) then raise exception 'You''re not connected to this preparer.'; end if;
  update public.engagements set client_id = null where id = e; end $$;

-- ---------- automatic housekeeping ----------
-- When a client disconnects (or deletes their account) everything they shared goes too.
create or replace function public.on_unlink() returns trigger language plpgsql security definer set search_path = '' as $$
begin if old.client_id is not null and new.client_id is null then
  delete from public.packages where engagement_id = old.id; delete from public.messages where engagement_id = old.id; delete from public.requests where engagement_id = old.id; delete from public.deliveries where engagement_id = old.id;
  insert into public.activity (engagement_id, who, what) values (old.id, old.client_name, 'disconnected and removed their records');
end if; return new; end $$;
drop trigger if exists pro_unlink on public.engagements; create trigger pro_unlink after update of client_id on public.engagements for each row execute function public.on_unlink();
create or replace function public.on_firm_event() returns trigger language plpgsql security definer set search_path = '' as $$
declare w text := coalesce(public.my_firm_name(new.engagement_id), 'Preparer'); begin
  if tg_table_name = 'requests' then perform public.log_it(new.engagement_id, w, 'asked for: ' || (to_jsonb(new)->>'label'));
  elsif tg_table_name = 'deliveries' then perform public.log_it(new.engagement_id, w, 'sent the finished return'); 
  else update public.engagements set last_activity = now() where id = new.engagement_id; end if; return new; end $$;
drop trigger if exists pro_req on public.requests; create trigger pro_req after insert on public.requests for each row execute function public.on_firm_event();
drop trigger if exists pro_del on public.deliveries; create trigger pro_del after insert on public.deliveries for each row execute function public.on_firm_event();
drop trigger if exists pro_msg on public.messages; create trigger pro_msg after insert on public.messages for each row execute function public.on_firm_event();
-- Staff can only be assigned inside their own firm.
create or replace function public.check_assign() returns trigger language plpgsql security definer set search_path = '' as $$
begin if new.assigned_to is not null and not exists (select 1 from public.firm_members where firm_id = new.firm_id and user_id = new.assigned_to) then raise exception 'That person isn''t on your team.'; end if; return new; end $$;
drop trigger if exists pro_assign on public.engagements; create trigger pro_assign before insert or update of assigned_to on public.engagements for each row execute function public.check_assign();

-- Functions: signed-in people only; internal ones not callable at all.
do $$ declare fn text; begin
  foreach fn in array array['is_firm(uuid)','is_eng_firm(uuid)','is_eng_client(uuid)','path_eng(text)','new_code(int)','log_it(uuid,text,text)','my_firm_name(uuid)','create_firm(text,text)','join_firm(text,text)','new_team_code()','make_invite(uuid)','log_view(uuid)','find_firm(text)','connect_firm(text,text,int)','my_preparers()','send_package(uuid,jsonb,jsonb)','answer_request(uuid,text,jsonb)','read_messages(uuid)','approve_delivery(uuid,text)','disconnect_firm(uuid)','on_unlink()','on_firm_event()','check_assign()'] loop
    execute 'revoke all on function public.' || fn || ' from public, anon, authenticated';
    if fn not in ('new_code(int)','log_it(uuid,text,text)','my_firm_name(uuid)','on_unlink()','on_firm_event()','check_assign()') then execute 'grant execute on function public.' || fn || ' to authenticated'; end if;
  end loop; end $$;

-- ---------- shared files: <engagement id>/client/... and <engagement id>/firm/... ----------
insert into storage.buckets (id, name, public, file_size_limit) values ('shared', 'shared', false, 15728640)
on conflict (id) do update set public = false, file_size_limit = 15728640;
create policy "pro: shared read"   on storage.objects for select to authenticated using (bucket_id = 'shared' and (public.is_eng_firm(public.path_eng(name)) or public.is_eng_client(public.path_eng(name))));
create policy "pro: shared add"    on storage.objects for insert to authenticated with check (bucket_id = 'shared' and ((split_part(name, '/', 2) = 'client' and public.is_eng_client(public.path_eng(name))) or (split_part(name, '/', 2) = 'firm' and public.is_eng_firm(public.path_eng(name)))));
create policy "pro: shared change" on storage.objects for update to authenticated using (bucket_id = 'shared' and ((split_part(name, '/', 2) = 'client' and public.is_eng_client(public.path_eng(name))) or (split_part(name, '/', 2) = 'firm' and public.is_eng_firm(public.path_eng(name)))))
  with check (bucket_id = 'shared' and ((split_part(name, '/', 2) = 'client' and public.is_eng_client(public.path_eng(name))) or (split_part(name, '/', 2) = 'firm' and public.is_eng_firm(public.path_eng(name)))));
create policy "pro: shared delete" on storage.objects for delete to authenticated using (bucket_id = 'shared' and (public.is_eng_client(public.path_eng(name)) or public.is_eng_firm(public.path_eng(name))));
notify pgrst, 'reload schema';
