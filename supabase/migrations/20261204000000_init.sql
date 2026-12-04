-- IARE Campus Shuttle: Supabase backend
-- Replaces the Java BookingService. All rules run inside Postgres functions,
-- so the browser (using the public anon key) can only call these functions
-- and can never read or write the tables directly.

-- ---------------------------------------------------------------------------
-- Routes (edit rows in the Supabase Table Editor to match the real campus)
-- ---------------------------------------------------------------------------
create table public.routes (
  code             text primary key,               -- prefix of trip ids, e.g. S1
  vehicle          text not null unique,           -- e.g. IARE-EV-1
  name             text not null,
  first_departure  time not null,
  service_end      time not null default '15:50',  -- a loop must finish by this time
  loop_minutes     int  not null default 20,
  every_minutes    int  not null default 30,
  seats            int  not null default 6 check (seats > 0),
  stops            text[] not null,
  offsets          int[]  not null,                -- minutes after departure, one per stop
  check (cardinality(stops) = cardinality(offsets) and cardinality(stops) >= 2)
);

insert into public.routes (code, vehicle, name, first_departure, stops, offsets) values
  ('S1', 'IARE-EV-1', 'Route A: Clockwise Campus Loop', '09:30',
   array['Main Gate','Admin Block','Academic Blocks','Library','Canteen','Hostels','Sports Ground'],
   array[0,3,6,9,12,16,19]),
  ('S2', 'IARE-EV-2', 'Route B: Anticlockwise Campus Loop', '09:45',
   array['Main Gate','Sports Ground','Hostels','Canteen','Library','Academic Blocks','Admin Block'],
   array[0,3,6,10,13,16,18]);

-- ---------------------------------------------------------------------------
-- Bookings (one row per booking; cancelling sets cancelled_at)
-- ---------------------------------------------------------------------------
create sequence public.booking_seq start 1001;

create table public.bookings (
  id              text primary key default ('IARE' || nextval('public.booking_seq')),
  trip_date       date not null,
  trip_id         text not null,
  vehicle         text not null,
  route_name      text not null,
  departure       time not null,
  passenger_name  text not null,
  passenger_id    text not null,
  category        text not null check (category in ('Student','Staff')),
  board           text not null,
  drop_stop       text not null,
  created_at      timestamptz not null default now(),
  cancelled_at    timestamptz
);

-- One active seat per person per trip, enforced by the database itself.
create unique index bookings_one_seat_per_person
  on public.bookings (trip_date, trip_id, passenger_id) where cancelled_at is null;
create index bookings_by_trip      on public.bookings (trip_date, trip_id) where cancelled_at is null;
create index bookings_by_passenger on public.bookings (passenger_id);
create index bookings_created      on public.bookings (created_at desc);
create index bookings_cancelled    on public.bookings (cancelled_at desc) where cancelled_at is not null;

-- Lock the tables: no direct access from the browser.
alter table public.routes   enable row level security;
alter table public.bookings enable row level security;
revoke all on public.routes, public.bookings from anon, authenticated;
revoke all on sequence public.booking_seq from anon, authenticated;

-- ---------------------------------------------------------------------------
-- Internal helpers (not callable from the browser)
-- ---------------------------------------------------------------------------
create function public._ist_now() returns timestamp
language sql stable as $$ select now() at time zone 'Asia/Kolkata' $$;

create function public._fail(msg text) returns void
language plpgsql as $$ begin raise exception '%', msg using errcode = 'P0001'; end $$;

-- Parses and range-checks a date: today .. today+6 (IST).
create function public._check_date(p_date text) returns date
language plpgsql stable as $$
declare d date; today date := public._ist_now()::date;
begin
  begin
    d := p_date::date;
  exception when others then
    perform public._fail('Invalid date.');
  end;
  if d is null then perform public._fail('Invalid date.'); end if;
  if d < today or d > today + 6 then
    perform public._fail('You can book only for today and the next 6 days.');
  end if;
  return d;
end $$;

-- All trips of one day, generated from the routes table.
create function public._schedule(p_date date)
returns table (trip_id text, vehicle text, route_name text, departure time,
               seats int, stops text[], offsets int[])
language sql stable as $$
  select r.code || '-' || to_char(t, 'HH24MI'), r.vehicle, r.name, t::time,
         r.seats, r.stops, r.offsets
  from public.routes r
  cross join lateral generate_series(
      p_date + r.first_departure,
      p_date + r.service_end - make_interval(mins => r.loop_minutes),
      make_interval(mins => r.every_minutes)) t
$$;

create function public._mask(id text) returns text
language sql immutable as $$
  select case when length(id) <= 3 then id else '*******' || right(id, 3) end
$$;

create function public._clean(s text) returns text
language sql immutable as $$ select btrim(regexp_replace(coalesce(s, ''), '[,\r\n]', ' ', 'g')) $$;

create function public._hhmm(t time) returns text
language sql immutable as $$ select to_char(t, 'HH24:MI') $$;

create function public._stops_json(dep time, stops text[], offsets int[]) returns jsonb
language sql immutable as $$
  select coalesce(jsonb_agg(jsonb_build_object(
           'name', s, 'time', public._hhmm(dep + make_interval(mins => o))) order by i), '[]')
  from unnest(stops, offsets) with ordinality as x(s, o, i)
$$;

-- ---------------------------------------------------------------------------
-- Public API (called from the website via /rest/v1/rpc/<name>)
-- ---------------------------------------------------------------------------

-- GET trips for a date, with seats and masked passenger list.
create function public.get_trips(p_date text) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare d date := _check_date(p_date);
        now_ist timestamp := _ist_now();
begin
  return jsonb_build_object('date', d::text, 'trips', coalesce((
    select jsonb_agg(jsonb_build_object(
             'id', s.trip_id, 'vehicle', s.vehicle, 'route', s.route_name,
             'time', _hhmm(s.departure), 'total', s.seats,
             'booked', coalesce(p.n, 0), 'remaining', s.seats - coalesce(p.n, 0),
             'departed', d = now_ist::date and s.departure <= now_ist::time,
             'stops', _stops_json(s.departure, s.stops, s.offsets),
             'passengers', coalesce(p.list, '[]'))
           order by s.departure, s.vehicle)
    from _schedule(d) s
    left join lateral (
      select count(*)::int n,
             jsonb_agg(jsonb_build_object('name', b.passenger_name, 'id', _mask(b.passenger_id),
                       'category', b.category, 'board', b.board, 'drop', b.drop_stop)
                       order by b.created_at) list
      from bookings b
      where b.trip_date = d and b.trip_id = s.trip_id and b.cancelled_at is null) p on true
  ), '[]'));
end $$;

-- Book one seat. Serialised per trip, so two people can never take the last seat.
create function public.book_seat(p_date text, p_trip text, p_type text, p_name text,
                                 p_id text, p_board text, p_drop text) returns jsonb
language plpgsql volatile security definer set search_path = public as $$
declare
  d date := _check_date(p_date);
  v_name text := _clean(p_name);
  v_id   text := upper(_clean(p_id));
  s record; n int; b bookings; bi int; di int;
  now_ist timestamp := _ist_now();
begin
  if v_name !~ '^[A-Za-z .]{2,40}$' then
    perform _fail('Enter a valid name (letters only, 2-40 characters).'); end if;
  if v_id !~ '^[A-Z0-9]{5,15}$' then
    perform _fail('Enter a valid roll number / staff ID (5-15 letters or digits).'); end if;

  select * into s from _schedule(d) x where x.trip_id = p_trip;
  if not found then perform _fail('Selected trip does not exist.'); end if;
  if d = now_ist::date and s.departure <= now_ist::time then
    perform _fail('This shuttle has already departed. Choose a later time.'); end if;

  bi := array_position(s.stops, p_board);
  di := array_position(s.stops, p_drop);
  if bi is null or di is null then perform _fail('Choose valid boarding and drop-off stops.'); end if;
  if bi = di then perform _fail('Boarding and drop-off stops must be different.'); end if;

  -- Only one booking transaction per trip at a time.
  perform pg_advisory_xact_lock(hashtext(d::text || '|' || p_trip));

  if exists (select 1 from bookings where trip_date = d and trip_id = p_trip
             and passenger_id = v_id and cancelled_at is null) then
    perform _fail('You already have a seat on this trip.'); end if;

  select count(*) into n from bookings where trip_date = d and trip_id = p_trip and cancelled_at is null;
  if n >= s.seats then
    perform _fail(format('Sorry, this shuttle is full (%s/%s seats booked).', s.seats, s.seats)); end if;

  insert into bookings (trip_date, trip_id, vehicle, route_name, departure, passenger_name,
                        passenger_id, category, board, drop_stop)
  values (d, p_trip, s.vehicle, s.route_name, s.departure, v_name, v_id,
          case when lower(p_type) = 'staff' then 'Staff' else 'Student' end, p_board, p_drop)
  returning * into b;

  return jsonb_build_object(
    'bookingId', b.id, 'name', b.passenger_name, 'category', b.category, 'date', d::text,
    'vehicle', s.vehicle, 'route', s.route_name, 'departure', _hhmm(s.departure),
    'board', p_board, 'boardTime', _hhmm(s.departure + make_interval(mins => s.offsets[bi])),
    'drop',  p_drop,  'dropTime',  _hhmm(s.departure + make_interval(mins => s.offsets[di])),
    'remaining', s.seats - n - 1);
end $$;

-- Cancel a booking; the roll number / ID must match.
create function public.cancel_booking(p_booking_id text, p_id text) returns jsonb
language plpgsql volatile security definer set search_path = public as $$
declare v_bid text := upper(_clean(p_booking_id));
        v_id  text := upper(_clean(p_id));
        b bookings;
begin
  select * into b from bookings where id = v_bid and cancelled_at is null for update;
  if not found then perform _fail('Booking ID not found (or already cancelled).'); end if;
  if b.passenger_id <> v_id then perform _fail('Roll number / ID does not match this booking.'); end if;
  update bookings set cancelled_at = now() where id = v_bid;
  return jsonb_build_object('message', format('Booking %s cancelled. Your seat is free again.', v_bid));
end $$;

-- With an ID: that person's last 50 events. Without: latest 50 events, IDs masked.
create function public.get_history(p_id text default null) returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare v_id text := upper(_clean(p_id));
        mine boolean := v_id <> '';
begin
  return jsonb_build_object('mine', mine, 'events', coalesce((
    select jsonb_agg(jsonb_build_object(
             'time', to_char(e.ev_at at time zone 'Asia/Kolkata', 'YYYY-MM-DD"T"HH24:MI:SS'),
             'action', e.action,
             'bookingId', case when mine then e.id else '' end,
             'date', e.trip_date::text, 'vehicle', e.vehicle, 'departure', _hhmm(e.departure),
             'name', e.passenger_name,
             'id', case when mine then e.passenger_id else _mask(e.passenger_id) end,
             'board', e.board, 'drop', e.drop_stop) order by e.ev_at desc, e.action desc)
    from (
      select * from (
        select created_at ev_at, 'BOOK' action, b.* from bookings b
        where not mine or b.passenger_id = v_id
        order by created_at desc limit 50) bk
      union all
      select * from (
        select cancelled_at ev_at, 'CANCEL' action, b.* from bookings b
        where cancelled_at is not null and (not mine or b.passenger_id = v_id)
        order by cancelled_at desc limit 50) cx
      order by ev_at desc limit 50) e
  ), '[]'));
end $$;

-- Only the four public functions are callable by website visitors.
revoke execute on all functions in schema public from public, anon, authenticated;
grant execute on function public.get_trips(text)                                        to anon, authenticated;
grant execute on function public.book_seat(text, text, text, text, text, text, text)   to anon, authenticated;
grant execute on function public.cancel_booking(text, text)                             to anon, authenticated;
grant execute on function public.get_history(text)                                      to anon, authenticated;
