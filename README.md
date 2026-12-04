# IARE Campus Shuttle Seat Booking

Static HTML/CSS/JS front end on **Vercel**, backend on **Supabase** (Postgres).

```
Browser (Vercel, static/)  ──POST /rest/v1/rpc/<fn>──▶  Supabase Postgres functions ──▶ bookings table
```

## Backend (supabase/migrations/20261204000000_init.sql)
| Object | Purpose |
|---|---|
| `routes` table | Both shuttle routes: vehicle, first departure, seats, stops, minute offsets. Edit rows to change the schedule; trips are generated from it. |
| `bookings` table | One row per booking (`IARE1001`, ...). Cancelling sets `cancelled_at`, so history is kept. |
| `get_trips(p_date)` | Trips for a date with booked/remaining seats and passenger list (IDs masked). |
| `book_seat(...)` | Validates and books. Per-trip lock + unique index, so no overbooking and one seat per ID per trip. |
| `cancel_booking(p_booking_id, p_id)` | Cancels when the roll number / ID matches. |
| `get_history(p_id)` | Your full history with an ID, or the latest 50 events (masked) without one. |

Row Level Security is on and the tables are revoked from `anon`, so the website can only call the four functions above.
Same rules as the original Java version: 6 seats, 9:30-3:50 service, today + next 6 days, Asia/Kolkata time.

## Deploy

### 1. Supabase
1. Create a project at https://supabase.com/dashboard (region: Mumbai `ap-south-1` is closest).
2. Open **SQL Editor**, paste the whole of `supabase/migrations/20261204000000_init.sql`, click **Run**.
   (Or with the CLI: `supabase link --project-ref <ref>` then `supabase db push`.)
3. **Project Settings > API**: copy the **Project URL** and the **anon / publishable** key.
   Never use the `service_role` / secret key in the website.

### 2. Vercel
1. Push this folder to a GitHub repo.
2. https://vercel.com/new > import the repo. Framework preset: **Other** (settings come from `vercel.json`).
3. Add Environment Variables:
   - `SUPABASE_URL` = your Project URL
   - `SUPABASE_ANON_KEY` = your anon / publishable key
4. Deploy. The build step writes `static/config.js` from those variables.

### Run locally
Put your URL and key in `static/config.js`, then `npx serve static` and open the printed address.

## Original Java version
`src/` (Passenger/Student/Staff, Bookable, Shuttle, Booking, BookingService, ShuttleServer) is the original
self-hosted backend, kept for reference. It is not used by the Vercel deployment.

## Assumptions / limits
- No login: anyone who knows a roll number can see that person's history (with booking IDs) and cancel their bookings,
  as in the original. Add Supabase Auth if that matters.
- Stops and offsets are sample data in the `routes` table.
