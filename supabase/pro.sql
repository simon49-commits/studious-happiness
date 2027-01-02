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

-- ---------- version 2 tables and columns ----------
alter table public.engagements add column if not exists spouse_of uuid references public.engagements(id) on delete set null;
alter table public.engagements add column if not exists billed_at timestamptz;
alter table public.engagements add column if not exists pay_claimed_at timestamptz;
alter table public.deliveries add column if not exists kind text not null default 'return' check (kind in ('return','t183'));
alter table public.deliveries add column if not exists place jsonb;            -- where the signature goes: page, x, y, w (fractions of the page)
alter table public.deliveries add column if not exists signed_at timestamptz;  -- always the server's clock
alter table public.deliveries add column if not exists signed_name text;
alter table public.deliveries add column if not exists signed_path text;
alter table public.deliveries add column if not exists signed_hash text;
create table if not exists public.slots (            -- bookable times
  id uuid primary key default gen_random_uuid(), firm_id uuid not null references public.firms(id) on delete cascade,
  starts_at timestamptz not null, mins int not null default 30 check (mins between 5 and 480), place text not null default 'Office' check (char_length(place) <= 80),
  member uuid references auth.users(id) on delete set null, engagement_id uuid references public.engagements(id) on delete set null, booked_at timestamptz, reminded boolean not null default false,
  unique (firm_id, starts_at, member)
);
create table if not exists public.households (id uuid primary key default gen_random_uuid(), code text not null unique, created_at timestamptz not null default now());
create table if not exists public.household_members (
  household_id uuid not null references public.households(id) on delete cascade, user_id uuid not null unique references auth.users(id) on delete cascade,
  name text not null default '', joined_at timestamptz not null default now(), primary key (household_id, user_id)
);
create table if not exists public.household_receipts (   -- only receipts a person chose to share with their household
  household_id uuid not null references public.households(id) on delete cascade, id text not null check (char_length(id) < 60),
  data jsonb not null check (pg_column_size(data) < 20000), claim uuid, added_by uuid default auth.uid(), deleted boolean not null default false,
  updated_at timestamptz not null default now(), primary key (household_id, id)
);
create table if not exists public.mail_in (             -- receipts that arrived by email
  id uuid primary key default gen_random_uuid(), user_id uuid not null references auth.users(id) on delete cascade, msg_id text,
  sender text not null default '', subject text not null default '', body text not null default '', files jsonb not null default '[]'::jsonb, received_at timestamptz not null default now(), unique (user_id, msg_id)
);
create table if not exists public.people (              -- per-person settings
  user_id uuid primary key references auth.users(id) on delete cascade, mail_code text not null unique, alerts boolean not null default true
);
create table if not exists public.alerts (id bigint generated always as identity primary key, user_id uuid not null references auth.users(id) on delete cascade, engagement_id uuid references public.engagements(id) on delete cascade, kind text not null, created_at timestamptz not null default now(), sent_at timestamptz);
create index if not exists alerts_due on public.alerts (sent_at, created_at);
create table if not exists public.app_config (key text primary key, value text not null);   -- site address, receipt email domain (nothing secret)

-- ---------- helpers ----------
-- Two-step sign-in: once someone turns it on (or their firm requires it), a password alone opens nothing.
create or replace function public.mfa_on() returns boolean language sql stable security definer set search_path = '' as
$$ select exists (select 1 from auth.mfa_factors x where x.user_id = auth.uid() and x.status::text = 'verified') $$;
create or replace function public.mfa_ok(f uuid) returns boolean language sql stable security definer set search_path = '' as
$$ select coalesce(nullif(current_setting('request.jwt.claims', true), '')::jsonb ->> 'aal', 'aal1') = 'aal2'
   or not (public.mfa_on() or coalesce((select (settings->>'mfa')::boolean from public.firms where id = f), false)) $$;
create or replace function public.in_house(h uuid) returns boolean language sql stable security definer set search_path = '' as
$$ select exists (select 1 from public.household_members m where m.household_id = h and m.user_id = auth.uid()) $$;
create or replace function public.can_put_signed(p text) returns boolean language sql stable security definer set search_path = '' as
$$ select exists (select 1 from public.deliveries d join public.engagements g on g.id = d.engagement_id where p = g.id::text || '/signed/' || d.id::text || '.pdf' and g.client_id = auth.uid() and d.kind = 't183' and d.signed_at is not null and d.signed_path is null) $$;
create or replace function public.alert_to(u uuid, e uuid, k text) returns void language sql security definer set search_path = '' as
$$ insert into public.alerts (user_id, engagement_id, kind) select u, e, k where u is not null and u is distinct from auth.uid() $$;
create or replace function public.alert_firm(e uuid, k text) returns void language sql security definer set search_path = '' as
$$ select public.alert_to(coalesce(g.assigned_to, f.owner), e, k) from public.engagements g join public.firms f on f.id = g.firm_id where g.id = e $$;
create or replace function public.alert_client(e uuid, k text) returns void language sql security definer set search_path = '' as
$$ select public.alert_to(g.client_id, e, k) from public.engagements g where g.id = e $$;
create or replace function public.is_firm(f uuid) returns boolean language sql stable security definer set search_path = '' as
$$ select exists (select 1 from public.firm_members m where m.firm_id = f and m.user_id = auth.uid()) and public.mfa_ok(f) $$;
create or replace function public.is_eng_firm(e uuid) returns boolean language sql stable security definer set search_path = '' as
$$ select exists (select 1 from public.engagements g join public.firm_members m on m.firm_id = g.firm_id where g.id = e and m.user_id = auth.uid() and public.mfa_ok(g.firm_id)) $$;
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
alter table public.slots enable row level security; alter table public.households enable row level security; alter table public.household_members enable row level security; alter table public.household_receipts enable row level security;
alter table public.mail_in enable row level security; alter table public.people enable row level security; alter table public.alerts enable row level security; alter table public.app_config enable row level security;
revoke all on public.slots, public.households, public.household_members, public.household_receipts, public.mail_in, public.people, public.alerts, public.app_config from anon, authenticated;
grant select on public.slots, public.households, public.household_members, public.household_receipts, public.mail_in, public.people, public.app_config to authenticated;
grant insert (firm_id, starts_at, mins, place, member), update (mins, place, member), delete on public.slots to authenticated;
grant update (alerts) on public.people to authenticated; grant delete on public.mail_in to authenticated;
alter table public.firms enable row level security;        alter table public.firm_members enable row level security;
alter table public.engagements enable row level security;  alter table public.packages enable row level security;
alter table public.requests enable row level security;     alter table public.messages enable row level security;
alter table public.deliveries enable row level security;   alter table public.activity enable row level security;
revoke all on public.firms, public.firm_members, public.engagements, public.packages, public.requests, public.messages, public.deliveries, public.activity from anon, authenticated;

grant select on public.firms, public.firm_members, public.engagements, public.packages, public.requests, public.messages, public.deliveries, public.activity to authenticated;
grant update (name, settings) on public.firms to authenticated;
grant delete on public.firm_members, public.engagements, public.requests, public.deliveries to authenticated;
grant insert (firm_id, client_name, client_email, phone, year, status, assigned_to, fee, tags, due, self_employed, notes, work) on public.engagements to authenticated;
grant update (client_name, client_email, phone, status, assigned_to, fee, paid, billed_at, pay_claimed_at, tags, due, self_employed, notes, work) on public.engagements to authenticated;
grant insert (engagement_id, label, detail) on public.requests to authenticated;
grant update (label, detail, status) on public.requests to authenticated;
grant insert (engagement_id, side, sender_name, body) on public.messages to authenticated;
grant insert (engagement_id, name, path, note, kind, place) on public.deliveries to authenticated;

do $$ declare r record; begin
  for r in select policyname, tablename from pg_policies where schemaname = 'public' and policyname like 'pro:%' loop
    execute format('drop policy %I on public.%I', r.policyname, r.tablename); end loop;
  for r in select policyname from pg_policies where schemaname = 'storage' and tablename = 'objects' and policyname like 'pro:%' loop
    execute format('drop policy %I on storage.objects', r.policyname); end loop;
end $$;
create policy "pro: firm read"    on public.firms for select to authenticated using (public.is_firm(id));
create policy "pro: firm update"  on public.firms for update to authenticated using (owner = auth.uid() and public.mfa_ok(id)) with check (owner = auth.uid());
create policy "pro: team read"    on public.firm_members for select to authenticated using (public.is_firm(firm_id));
create policy "pro: team remove"  on public.firm_members for delete to authenticated using (role <> 'owner' and (user_id = auth.uid() or (public.mfa_ok(firm_id) and exists (select 1 from public.firms f where f.id = firm_id and f.owner = auth.uid()))));
create policy "pro: file read"    on public.engagements for select to authenticated using (public.is_firm(firm_id));
create policy "pro: file add"     on public.engagements for insert to authenticated with check (public.is_firm(firm_id));
create policy "pro: file update"  on public.engagements for update to authenticated using (public.is_firm(firm_id)) with check (public.is_firm(firm_id));
create policy "pro: file delete"  on public.engagements for delete to authenticated using (public.mfa_ok(firm_id) and exists (select 1 from public.firms f where f.id = firm_id and f.owner = auth.uid()));
create policy "pro: packages read" on public.packages for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));
create policy "pro: requests read" on public.requests for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));
create policy "pro: requests add"  on public.requests for insert to authenticated with check (public.is_eng_firm(engagement_id));
create policy "pro: requests edit" on public.requests for update to authenticated using (public.is_eng_firm(engagement_id)) with check (public.is_eng_firm(engagement_id));
create policy "pro: requests del"  on public.requests for delete to authenticated using (public.is_eng_firm(engagement_id));
create policy "pro: messages read" on public.messages for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));
create policy "pro: messages add"  on public.messages for insert to authenticated with check ((side = 'firm' and public.is_eng_firm(engagement_id)) or (side = 'client' and public.is_eng_client(engagement_id)));
create policy "pro: deliver read"  on public.deliveries for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));
create policy "pro: deliver add"   on public.deliveries for insert to authenticated with check (public.is_eng_firm(engagement_id) and path like engagement_id::text || '/firm/%');
create policy "pro: deliver del"   on public.deliveries for delete to authenticated using (public.is_eng_firm(engagement_id) and approved_at is null and signed_at is null);
create policy "pro: activity read" on public.activity for select to authenticated using (public.is_eng_firm(engagement_id) or public.is_eng_client(engagement_id));

create policy "pro: slots read"    on public.slots for select to authenticated using (public.is_firm(firm_id));
create policy "pro: slots add"     on public.slots for insert to authenticated with check (public.is_firm(firm_id));
create policy "pro: slots edit"    on public.slots for update to authenticated using (public.is_firm(firm_id)) with check (public.is_firm(firm_id));
create policy "pro: slots delete"  on public.slots for delete to authenticated using (public.is_firm(firm_id));
create policy "pro: house read"    on public.households for select to authenticated using (public.in_house(id));
create policy "pro: house people"  on public.household_members for select to authenticated using (public.in_house(household_id));
create policy "pro: house receipts" on public.household_receipts for select to authenticated using (public.in_house(household_id));
create policy "pro: mail read"     on public.mail_in for select to authenticated using (user_id = auth.uid());
create policy "pro: mail delete"   on public.mail_in for delete to authenticated using (user_id = auth.uid());
create policy "pro: me read"       on public.people for select to authenticated using (user_id = auth.uid());
create policy "pro: me update"     on public.people for update to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy "pro: config read"   on public.app_config for select to authenticated using (true);

-- ---------- firm actions ----------
-- What stands between this person and their firm: nothing, a code, or setting up two-step sign-in.
create or replace function public.my_access() returns table (firm_name text, need text) language sql stable security definer set search_path = '' as $$
  select f.name, case when public.mfa_ok(f.id) then '' when public.mfa_on() then 'code' else 'setup' end from public.firm_members m join public.firms f on f.id = m.firm_id where m.user_id = auth.uid() $$;
create or replace function public.link_spouse(a uuid, b uuid) returns void language plpgsql security definer set search_path = '' as $$
begin
  if not public.is_eng_firm(a) then raise exception 'Not your client.'; end if;
  update public.engagements set spouse_of = null where spouse_of = a or id = (select spouse_of from public.engagements where id = a);
  if b is null then update public.engagements set spouse_of = null where id = a; return; end if;
  if a = b or not public.is_eng_firm(b) or not exists (select 1 from public.engagements x join public.engagements y on x.firm_id = y.firm_id and x.year = y.year where x.id = a and y.id = b) then raise exception 'Pick another client from the same year.'; end if;
  update public.engagements set spouse_of = null where spouse_of = b;
  update public.engagements set spouse_of = case when id = a then b else a end where id in (a, b); end $$;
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
  update public.firms set team_code = c where owner = auth.uid() and public.mfa_ok(id); if not found then raise exception 'Only the firm owner can do that.'; end if; return c; end $$;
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
drop function if exists public.my_preparers();
create function public.my_preparers() returns table (id uuid, firm_name text, year int, status text, last_package timestamptz, preparer text, unread int, open_requests int, to_approve int, to_sign int, fee numeric, paid boolean, pay_claimed_at timestamptz, pay jsonb, booking jsonb, can_book boolean)
language sql stable security definer set search_path = '' as $$
  select g.id, f.name, g.year, g.status, g.last_package, (select m.name from public.firm_members m where m.firm_id = g.firm_id and m.user_id = g.assigned_to),
    (select count(*)::int from public.messages x where x.engagement_id = g.id and x.side = 'firm' and x.read_at is null),
    (select count(*)::int from public.requests x where x.engagement_id = g.id and x.status = 'open'),
    (select count(*)::int from public.deliveries x where x.engagement_id = g.id and x.kind = 'return' and x.approved_at is null),
    (select count(*)::int from public.deliveries x where x.engagement_id = g.id and x.kind = 't183' and x.signed_path is null),
    case when g.billed_at is not null then g.fee end, g.paid, g.pay_claimed_at, case when g.billed_at is not null then f.settings->'pay' end,
    (select jsonb_build_object('id', s.id, 'at', s.starts_at, 'mins', s.mins, 'place', s.place) from public.slots s where s.engagement_id = g.id and s.starts_at > now() order by s.starts_at limit 1),
    exists (select 1 from public.slots s where s.firm_id = g.firm_id and s.engagement_id is null and s.starts_at > now() + interval '2 hours')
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
  perform public.log_it(e, nm, case when v = 1 then 'sent the tax package' else 'sent an updated package' end); perform public.alert_firm(e, 'package'); return v; end $$;
create or replace function public.answer_request(r uuid, a text, f jsonb) returns void language plpgsql security definer set search_path = '' as $$
declare e uuid; l text; begin
  select engagement_id, label into e, l from public.requests where id = r;
  if e is null or not public.is_eng_client(e) then raise exception 'Not your request.'; end if;
  update public.requests set status = 'answered', answer = left(coalesce(a, ''), 3999), files = coalesce(f, '[]'::jsonb), answered_at = now() where id = r;
  perform public.log_it(e, (select client_name from public.engagements where id = e), 'answered: ' || l); perform public.alert_firm(e, 'answer'); end $$;
create or replace function public.read_messages(e uuid) returns void language plpgsql security definer set search_path = '' as $$
begin if public.is_eng_client(e) then update public.messages set read_at = now() where engagement_id = e and side = 'firm' and read_at is null; end if; end $$;
create or replace function public.approve_delivery(d uuid, full_name text) returns void language plpgsql security definer set search_path = '' as $$
declare e uuid; begin
  select engagement_id into e from public.deliveries where id = d and kind = 'return';
  if e is null or not public.is_eng_client(e) then raise exception 'Not your return.'; end if;
  if char_length(trim(coalesce(full_name, ''))) < 2 then raise exception 'Type your full name.'; end if;
  update public.deliveries set approved_at = now(), approved_name = left(trim(full_name), 120) where id = d and approved_at is null;
  perform public.log_it(e, trim(full_name), 'reviewed the return and said it looks right'); perform public.alert_firm(e, 'approved'); end $$;
create or replace function public.disconnect_firm(e uuid) returns void language plpgsql security definer set search_path = '' as $$
begin if not public.is_eng_client(e) then raise exception 'You''re not connected to this preparer.'; end if;
  update public.engagements set client_id = null where id = e; end $$;

-- T183: the firm must have ticked "identity checked" before it can ask; the time is the server's; the signed copy can't be replaced or deleted by either side.
create or replace function public.sign_t183(d uuid, full_name text) returns timestamptz language plpgsql security definer set search_path = '' as $$
declare e uuid; t timestamptz; begin
  select engagement_id, signed_at into e, t from public.deliveries where id = d and kind = 't183' for update;
  if e is null or not public.is_eng_client(e) then raise exception 'Not your form.'; end if;
  if t is not null then return t; end if;
  if char_length(trim(coalesce(full_name, ''))) < 3 then raise exception 'Type your full name.'; end if;
  t := date_trunc('second', now()); update public.deliveries set signed_at = t, signed_name = left(trim(full_name), 120) where id = d; return t; end $$;
create or replace function public.attach_t183(d uuid, hash text) returns void language plpgsql security definer set search_path = '' as $$
declare e uuid; p text; n text; begin
  select engagement_id, engagement_id::text || '/signed/' || id::text || '.pdf', signed_name into e, p, n from public.deliveries where id = d and kind = 't183' and signed_at is not null and signed_path is null for update;
  if e is null or not public.is_eng_client(e) then raise exception 'Not your form.'; end if;
  if not exists (select 1 from storage.objects o where o.bucket_id = 'shared' and o.name = p) then raise exception 'The signed form didn''t upload. Try again.'; end if;
  update public.deliveries set signed_path = p, signed_hash = left(hash, 64) where id = d;
  perform public.log_it(e, n, 'signed Form T183'); perform public.alert_firm(e, 'signed'); end $$;
create or replace function public.claim_paid(e uuid) returns void language plpgsql security definer set search_path = '' as $$
begin update public.engagements set pay_claimed_at = now() where id = e and client_id = auth.uid() and billed_at is not null and not paid; if not found then raise exception 'Nothing to pay here.'; end if;
  perform public.log_it(e, (select client_name from public.engagements where id = e), 'said the fee is paid'); perform public.alert_firm(e, 'paid'); end $$;
create or replace function public.open_slots(e uuid) returns table (id uuid, starts_at timestamptz, mins int, place text, who text) language sql stable security definer set search_path = '' as $$
  select s.id, s.starts_at, s.mins, s.place, (select m.name from public.firm_members m where m.firm_id = s.firm_id and m.user_id = s.member) from public.slots s join public.engagements g on g.firm_id = s.firm_id
  where g.id = e and g.client_id = auth.uid() and s.engagement_id is null and s.starts_at > now() + interval '2 hours' order by s.starts_at limit 200 $$;
create or replace function public.book_slot(e uuid, s uuid) returns void language plpgsql security definer set search_path = '' as $$
begin
  if not public.is_eng_client(e) then raise exception 'You''re not connected to this preparer.'; end if;
  update public.slots x set engagement_id = e, booked_at = now(), reminded = false from public.engagements g where x.id = s and g.id = e and x.firm_id = g.firm_id and x.engagement_id is null and x.starts_at > now();
  if not found then raise exception 'Someone just took that time. Pick another.'; end if;
  update public.slots set engagement_id = null, booked_at = null where engagement_id = e and id <> s and starts_at > now();
  perform public.log_it(e, (select client_name from public.engagements where id = e), 'booked a time'); perform public.alert_firm(e, 'booking'); end $$;
create or replace function public.cancel_slot(e uuid) returns void language plpgsql security definer set search_path = '' as $$
begin if not public.is_eng_client(e) then raise exception 'You''re not connected to this preparer.'; end if;
  update public.slots set engagement_id = null, booked_at = null where engagement_id = e and starts_at > now(); if found then perform public.log_it(e, (select client_name from public.engagements where id = e), 'cancelled their booking'); perform public.alert_firm(e, 'booking'); end if; end $$;

-- ---------- households: two people adding receipts together ----------
create or replace function public.make_household(my_name text) returns text language plpgsql security definer set search_path = '' as $$
declare h uuid; c text; begin
  if auth.uid() is null then raise exception 'Sign in first.'; end if;
  select x.code into c from public.households x join public.household_members m on m.household_id = x.id where m.user_id = auth.uid(); if c is not null then return c; end if;
  c := public.new_code(9); insert into public.households (code) values (c) returning id into h; insert into public.household_members values (h, auth.uid(), left(trim(coalesce(my_name, '')), 60)); return c; end $$;
create or replace function public.join_household(c text, my_name text) returns void language plpgsql security definer set search_path = '' as $$
declare h uuid; begin
  if auth.uid() is null then raise exception 'Sign in first.'; end if;
  if exists (select 1 from public.household_members where user_id = auth.uid()) then raise exception 'You''re already sharing. Stop sharing first.'; end if;
  select id into h from public.households where code = upper(trim(c)) for update; if h is null then raise exception 'That code didn''t match.'; end if;
  if (select count(*) from public.household_members where household_id = h) >= 2 then raise exception 'That household already has two people.'; end if;
  insert into public.household_members values (h, auth.uid(), left(trim(coalesce(my_name, '')), 60)); update public.households set code = public.new_code(9) where id = h; end $$;
create or replace function public.leave_household() returns void language plpgsql security definer set search_path = '' as $$
declare h uuid; begin select household_id into h from public.household_members where user_id = auth.uid(); if h is null then return; end if;
  delete from public.household_members where user_id = auth.uid(); if not exists (select 1 from public.household_members where household_id = h) then delete from public.households where id = h; end if; end $$;
create or replace function public.put_family(rid text, d jsonb, who uuid, gone boolean) returns void language plpgsql security definer set search_path = '' as $$
declare h uuid; begin select household_id into h from public.household_members where user_id = auth.uid(); if h is null then raise exception 'You''re not sharing receipts.'; end if;
  if who is not null and not exists (select 1 from public.household_members where household_id = h and user_id = who) then raise exception 'That person isn''t in your household.'; end if;
  insert into public.household_receipts (household_id, id, data, claim, added_by, deleted) values (h, rid, case when gone then '{}'::jsonb else d end, coalesce(who, auth.uid()), auth.uid(), gone)
  on conflict (household_id, id) do update set data = excluded.data, claim = excluded.claim, deleted = excluded.deleted, updated_at = clock_timestamp(); end $$;
create or replace function public.my_settings() returns table (alerts boolean, mail_address text, site text) language plpgsql security definer set search_path = '' as $$
begin if auth.uid() is null then raise exception 'Sign in first.'; end if;
  insert into public.people (user_id, mail_code) values (auth.uid(), lower(public.new_code(10))) on conflict (user_id) do nothing;
  return query select p.alerts, (select p.mail_code || '@' || c.value from public.app_config c where c.key = 'mail_domain'), (select c.value from public.app_config c where c.key = 'site') from public.people p where p.user_id = auth.uid(); end $$;

-- ---------- automatic housekeeping ----------
-- When a client disconnects (or deletes their account) everything they shared goes too, except a signed T183: CRA makes the firm keep that for six years.
create or replace function public.on_unlink() returns trigger language plpgsql security definer set search_path = '' as $$
begin if old.client_id is not null and new.client_id is null then
  delete from public.packages where engagement_id = old.id; delete from public.messages where engagement_id = old.id; delete from public.requests where engagement_id = old.id; delete from public.deliveries where engagement_id = old.id and signed_path is null;
  update public.slots set engagement_id = null, booked_at = null where engagement_id = old.id and starts_at > now();
  insert into public.activity (engagement_id, who, what) values (old.id, old.client_name, 'disconnected and removed their records');
end if; return new; end $$;
drop trigger if exists pro_unlink on public.engagements; create trigger pro_unlink after update of client_id on public.engagements for each row execute function public.on_unlink();
create or replace function public.on_firm_event() returns trigger language plpgsql security definer set search_path = '' as $$
declare w text := coalesce(public.my_firm_name(new.engagement_id), 'Preparer'); begin
  if tg_table_name = 'requests' then perform public.log_it(new.engagement_id, w, 'asked for: ' || (to_jsonb(new)->>'label')); perform public.alert_client(new.engagement_id, 'request');
  elsif tg_table_name = 'deliveries' then perform public.log_it(new.engagement_id, w, case when to_jsonb(new)->>'kind' = 't183' then 'sent Form T183 to sign' else 'sent the finished return' end); perform public.alert_client(new.engagement_id, to_jsonb(new)->>'kind');
  else update public.engagements set last_activity = now() where id = new.engagement_id;
    if to_jsonb(new)->>'side' = 'firm' then perform public.alert_client(new.engagement_id, 'message'); else perform public.alert_firm(new.engagement_id, 'message'); end if; end if; return new; end $$;
drop trigger if exists pro_req on public.requests; create trigger pro_req after insert on public.requests for each row execute function public.on_firm_event();
drop trigger if exists pro_del on public.deliveries; create trigger pro_del after insert on public.deliveries for each row execute function public.on_firm_event();
drop trigger if exists pro_msg on public.messages; create trigger pro_msg after insert on public.messages for each row execute function public.on_firm_event();
-- Staff can only be assigned inside their own firm.
create or replace function public.check_assign() returns trigger language plpgsql security definer set search_path = '' as $$
begin if new.assigned_to is not null and not exists (select 1 from public.firm_members where firm_id = new.firm_id and user_id = new.assigned_to) then raise exception 'That person isn''t on your team.'; end if; return new; end $$;
drop trigger if exists pro_assign on public.engagements; create trigger pro_assign before insert or update of assigned_to on public.engagements for each row execute function public.check_assign();

create or replace function public.check_t183() returns trigger language plpgsql security definer set search_path = '' as $$
begin if new.kind = 't183' and not coalesce((select (work->'finish'->>'id')::boolean from public.engagements where id = new.engagement_id), false) then raise exception 'Tick "Identity checked" first. CRA expects it before you accept an e-signature.'; end if; return new; end $$;
drop trigger if exists pro_t183 on public.deliveries; create trigger pro_t183 before insert on public.deliveries for each row execute function public.check_t183();
create or replace function public.keep_t183() returns trigger language plpgsql security definer set search_path = '' as $$
begin if exists (select 1 from public.deliveries where engagement_id = old.id and signed_path is not null and signed_at > now() - interval '6 years') then raise exception 'This client has a signed T183. CRA requires you to keep it for six years, so the file can''t be deleted yet.'; end if; return old; end $$;
drop trigger if exists pro_keep on public.engagements; create trigger pro_keep before delete on public.engagements for each row execute function public.keep_t183();
create or replace function public.on_bill() returns trigger language plpgsql security definer set search_path = '' as $$
begin if new.billed_at is not null and old.billed_at is null then perform public.alert_client(new.id, 'bill'); perform public.log_it(new.id, public.my_firm_name(new.id), 'sent the fee'); end if; return new; end $$;
drop trigger if exists pro_bill on public.engagements; create trigger pro_bill after update of billed_at on public.engagements for each row execute function public.on_bill();

-- ---------- email alerts: one short email at most every 10 minutes, with no names or tax details in it ----------
create or replace function public.send_alerts() returns int language plpgsql security definer set search_path = '' as $$
declare k text; fromaddr text; site text; r record; n int := 0; lines text; begin
  insert into public.alerts (user_id, engagement_id, kind) select g.client_id, g.id, 'tomorrow' from public.slots s join public.engagements g on g.id = s.engagement_id where g.client_id is not null and not s.reminded and s.starts_at between now() and now() + interval '24 hours';
  update public.slots set reminded = true where engagement_id is not null and not reminded and starts_at between now() and now() + interval '24 hours';
  begin select decrypted_secret into k from vault.decrypted_secrets where name = 'brevo_key'; select decrypted_secret into fromaddr from vault.decrypted_secrets where name = 'brevo_sender'; exception when others then return 0; end;
  if k is null or fromaddr is null then delete from public.alerts where created_at < now() - interval '1 day'; return 0; end if;
  select value into site from public.app_config where key = 'site';
  for r in select a.user_id, u.email, array_agg(distinct a.kind) kinds, max(a.id) upto, bool_or(exists (select 1 from public.firm_members m where m.user_id = a.user_id)) pro
    from public.alerts a join auth.users u on u.id = a.user_id left join public.people p on p.user_id = a.user_id
    where a.sent_at is null and a.created_at < now() - interval '1 minute' and coalesce(p.alerts, true)
      and not exists (select 1 from public.alerts z where z.user_id = a.user_id and z.sent_at > now() - interval '10 minutes')
      and not (a.kind = 'message' and not exists (select 1 from public.messages m where m.engagement_id = a.engagement_id and m.sender <> a.user_id and m.read_at is null))
    group by a.user_id, u.email limit 50 loop
    select string_agg('<li>' || case x when 'message' then 'You have a new message' when 'request' then 'Your preparer asked for something' when 'return' then 'Your finished return is ready to look over' when 't183' then 'A form is waiting for your signature' when 'bill' then 'Your preparer sent their fee' when 'tomorrow' then 'You have a booking in the next 24 hours'
      when 'package' then 'A client sent a package' when 'answer' then 'A client answered a request' when 'approved' then 'A client said their return looks right' when 'signed' then 'A client signed their T183' when 'paid' then 'A client says they paid' when 'booking' then 'A client booked or cancelled a time' else 'Something new' end || '</li>', '') into lines from unnest(r.kinds) x;
    perform net.http_post(url := 'https://api.brevo.com/v3/smtp/email', headers := jsonb_build_object('api-key', k, 'content-type', 'application/json', 'accept', 'application/json'),
      body := jsonb_build_object('sender', jsonb_build_object('name', 'TaxKeep', 'email', fromaddr), 'to', jsonb_build_array(jsonb_build_object('email', r.email)), 'subject', 'Something new in TaxKeep',
        'htmlContent', '<div style="font-family:sans-serif;max-width:480px"><p>Hi,</p><ul>' || lines || '</ul><p>' || case when r.pro and site is not null then '<a href="' || site || 'pro/">Open TaxKeep Pro</a>' else 'Open the TaxKeep app to see it.' end || '</p><p style="color:#666;font-size:13px">For your privacy we leave the details out of email. You can turn these off in TaxKeep, under My preparer or Settings.</p></div>'));
    update public.alerts set sent_at = now() where user_id = r.user_id and sent_at is null and id <= r.upto; n := n + 1;
  end loop;
  delete from public.alerts where created_at < now() - interval '30 days' or (sent_at is null and created_at < now() - interval '2 days'); return n; end $$;
do $$ begin create extension if not exists pg_net; exception when others then raise notice 'pg_net: %', sqlerrm; end $$;
do $$ begin create extension if not exists pg_cron; exception when others then raise notice 'pg_cron: %', sqlerrm; end $$;
do $$ begin perform cron.schedule('taxkeep-alerts', '*/2 * * * *', 'select public.send_alerts()'); exception when others then raise notice 'cron: %', sqlerrm; end $$;
insert into public.app_config values ('site', 'https://simon49-commits.github.io/studious-happiness/') on conflict (key) do nothing;
-- Used only by the receipt-mail function, with the project's secret key.
create or replace function public.mail_user(c text) returns uuid language sql stable security definer set search_path = '' as $$ select user_id from public.people where mail_code = lower(trim(c)) $$;

-- Functions: signed-in people only; internal ones not callable at all.
do $$ declare fn text; begin
  foreach fn in array array['is_firm(uuid)','is_eng_firm(uuid)','is_eng_client(uuid)','path_eng(text)','new_code(int)','log_it(uuid,text,text)','my_firm_name(uuid)','create_firm(text,text)','join_firm(text,text)','new_team_code()','make_invite(uuid)','log_view(uuid)','find_firm(text)','connect_firm(text,text,int)','my_preparers()','send_package(uuid,jsonb,jsonb)','answer_request(uuid,text,jsonb)','read_messages(uuid)','approve_delivery(uuid,text)','disconnect_firm(uuid)','on_unlink()','on_firm_event()','check_assign()','mfa_on()','mfa_ok(uuid)','in_house(uuid)','can_put_signed(text)','alert_to(uuid,uuid,text)','alert_firm(uuid,text)','alert_client(uuid,text)','my_access()','link_spouse(uuid,uuid)','sign_t183(uuid,text)','attach_t183(uuid,text)','claim_paid(uuid)','open_slots(uuid)','book_slot(uuid,uuid)','cancel_slot(uuid)','make_household(text)','join_household(text,text)','leave_household()','put_family(text,jsonb,uuid,boolean)','my_settings()','check_t183()','keep_t183()','on_bill()','send_alerts()','mail_user(text)'] loop
    execute 'revoke all on function public.' || fn || ' from public, anon, authenticated';
    if fn not in ('new_code(int)','log_it(uuid,text,text)','my_firm_name(uuid)','on_unlink()','on_firm_event()','check_assign()','alert_to(uuid,uuid,text)','alert_firm(uuid,text)','alert_client(uuid,text)','check_t183()','keep_t183()','on_bill()','send_alerts()','mail_user(text)') then execute 'grant execute on function public.' || fn || ' to authenticated'; end if;
  end loop;
  begin execute 'grant execute on function public.mail_user(text) to service_role'; execute 'grant insert, select on public.mail_in to service_role'; exception when others then null; end; end $$;

-- ---------- shared files: <engagement id>/client/... and <engagement id>/firm/... ----------
insert into storage.buckets (id, name, public, file_size_limit) values ('shared', 'shared', false, 15728640)
on conflict (id) do update set public = false, file_size_limit = 15728640;
create policy "pro: shared read"   on storage.objects for select to authenticated using (bucket_id = 'shared' and (public.is_eng_firm(public.path_eng(name)) or public.is_eng_client(public.path_eng(name))));
create policy "pro: shared add"    on storage.objects for insert to authenticated with check (bucket_id = 'shared' and ((split_part(name, '/', 2) = 'client' and public.is_eng_client(public.path_eng(name))) or (split_part(name, '/', 2) = 'firm' and public.is_eng_firm(public.path_eng(name))) or public.can_put_signed(name)));
create policy "pro: shared change" on storage.objects for update to authenticated using (bucket_id = 'shared' and ((split_part(name, '/', 2) = 'client' and public.is_eng_client(public.path_eng(name))) or (split_part(name, '/', 2) = 'firm' and public.is_eng_firm(public.path_eng(name)))))
  with check (bucket_id = 'shared' and ((split_part(name, '/', 2) = 'client' and public.is_eng_client(public.path_eng(name))) or (split_part(name, '/', 2) = 'firm' and public.is_eng_firm(public.path_eng(name)))));
create policy "pro: shared delete" on storage.objects for delete to authenticated using (bucket_id = 'shared' and split_part(name, '/', 2) <> 'signed' and (public.is_eng_client(public.path_eng(name)) or public.is_eng_firm(public.path_eng(name))));
-- Household receipt photos: <household id>/<receipt id>
insert into storage.buckets (id, name, public, file_size_limit) values ('family', 'family', false, 10485760) on conflict (id) do update set public = false, file_size_limit = 10485760;
create policy "pro: family read"   on storage.objects for select to authenticated using (bucket_id = 'family' and public.in_house(public.path_eng(name)));
create policy "pro: family add"    on storage.objects for insert to authenticated with check (bucket_id = 'family' and public.in_house(public.path_eng(name)));
create policy "pro: family change" on storage.objects for update to authenticated using (bucket_id = 'family' and public.in_house(public.path_eng(name))) with check (bucket_id = 'family' and public.in_house(public.path_eng(name)));
create policy "pro: family delete" on storage.objects for delete to authenticated using (bucket_id = 'family' and public.in_house(public.path_eng(name)));
notify pgrst, 'reload schema';
