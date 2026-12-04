const $ = s => document.querySelector(s);
let trips = [], selected = null;

// Supabase backend: every call goes to a Postgres function via /rest/v1/rpc/<name>.
const CFG = window.SHUTTLE_CONFIG || {};
async function rpc(fn, args = {}) {
  if (!CFG.supabaseUrl || !CFG.supabaseKey || CFG.supabaseUrl.includes("YOUR-PROJECT"))
    throw new Error("Backend not configured: set supabaseUrl and supabaseKey in config.js");
  let r;
  try {
    r = await fetch(`${CFG.supabaseUrl.replace(/\/$/, "")}/rest/v1/rpc/${fn}`, {
      method: "POST",
      headers: {"Content-Type": "application/json", "apikey": CFG.supabaseKey},
      body: JSON.stringify(args)
    });
  } catch { throw new Error("Cannot reach the server. Check your internet connection."); }
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(r.status === 400 && j.message ? j.message : "Something went wrong. Please try again.");
  return j;
}
const iso = d => new Intl.DateTimeFormat("en-CA", {timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit"}).format(d);
const fmt = t => { const [h, m] = t.split(":").map(Number); return `${((h + 11) % 12) + 1}:${String(m).padStart(2, "0")} ${h >= 12 ? "PM" : "AM"}`; };
const esc = s => String(s).replace(/[&<>"]/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;"}[c]));

function init() {
  const today = new Date(), max = new Date(today.getTime() + 6 * 86400000);
  const d = $("#date"); d.min = iso(today); d.max = iso(max); d.value = iso(today);
  d.onchange = () => { selected = null; loadTrips(); }; $("#routeSel").onchange = render; $("#timeSel").onchange = render;
  $("#bookBtn").onclick = book; $("#cancelBtn").onclick = cancelBooking; $("#hBtn").onclick = loadHistory;
  loadTrips(); loadHistory();
  setInterval(loadTrips, 15000);   // keep seat counts fresh for everyone
}

async function loadTrips() {
  try {
    const data = await rpc("get_trips", {p_date: $("#date").value});
    trips = data.trips;
    const cur = $("#timeSel").value;
    const times = [...new Set(trips.map(t => t.time))];
    $("#timeSel").innerHTML = '<option value="all">All times</option>' +
      times.map(t => `<option value="${t}">${fmt(t)}</option>`).join("");
    $("#timeSel").value = times.includes(cur) ? cur : "all";
    if (selected) selected = trips.find(t => t.id === selected.id) || null;
    render(); renderRoutes();
  } catch (e) { $("#trips").innerHTML = `<p class="msg err">${esc(e.message)}</p>`; }
}

function render() {
  const rs = $("#routeSel").value, ts = $("#timeSel").value;
  const list = trips.filter(t => (rs === "all" || t.vehicle === rs) && (ts === "all" || t.time === ts));
  $("#trips").innerHTML = list.map(t => {
    const full = t.remaining === 0, dis = full || t.departed;
    let seats = "";
    for (let i = 0; i < t.total; i++) seats += `<span class="seat ${i < t.booked ? "x" : ""}"></span>`;
    const pl = t.passengers.length
      ? `<div class="plist"><b>Passengers:</b><br>${t.passengers.map(p => `${esc(p.name)} <span class="muted">(${p.id})</span>`).join("<br>")}</div>` : "";
    return `<div class="trip ${t.vehicle.endsWith("2") ? "b" : ""} ${dis ? "dis" : ""} ${selected && selected.id === t.id ? "sel" : ""}" data-id="${t.id}">
      <span class="veh">${t.vehicle}</span><div class="time">${fmt(t.time)}</div>
      <div class="small muted">${esc(t.route)}</div>
      <div class="seats">${seats}</div>
      <div class="small"><b>${t.remaining}</b> of ${t.total} seats left${t.departed ? " · departed" : full ? " · FULL" : ""}</div>${pl}</div>`;
  }).join("") || "<p class='muted'>No trips match.</p>";
  document.querySelectorAll(".trip:not(.dis)").forEach(el => el.onclick = () => select(el.dataset.id));
  updateForm();
}

function select(id) { selected = trips.find(t => t.id === id); render(); $("#formCard").scrollIntoView({behavior: "smooth", block: "center"}); }

function updateForm() {
  if (!selected) { $("#selected").textContent = "Select a trip above."; $("#board").innerHTML = $("#drop").innerHTML = ""; return; }
  $("#selected").innerHTML = `<b>${selected.vehicle}</b> · ${fmt(selected.time)} · ${esc(selected.route)} · ${selected.remaining} seats left`;
  const b = $("#board").value, d = $("#drop").value;
  const opts = selected.stops.map(s => `<option value="${esc(s.name)}">${esc(s.name)} (${fmt(s.time)})</option>`).join("");
  $("#board").innerHTML = opts; $("#drop").innerHTML = opts;
  $("#board").value = b || selected.stops[0].name;
  $("#drop").value = d || selected.stops[1].name;
}

async function book() {
  const m = $("#msg"); m.className = "msg";
  if (!selected) { m.textContent = "Please select a trip first."; m.classList.add("err"); return; }
  try {
    const r = await rpc("book_seat", {
      p_date: $("#date").value, p_trip: selected.id, p_type: $("#type").value, p_name: $("#name").value,
      p_id: $("#pid").value, p_board: $("#board").value, p_drop: $("#drop").value
    });
    m.textContent = "Seat booked!"; m.classList.add("ok");
    $("#summaryBody").innerHTML = `<div class="ticket"><div class="big">${r.bookingId}</div>
      <p><b>${esc(r.name)}</b> (${r.category})</p>
      <p>📅 ${r.date}<br>🚌 ${r.vehicle} · ${esc(r.route)}<br>
      🕘 Departs ${fmt(r.departure)}<br>
      ⬆️ Board: ${esc(r.board)} at ${fmt(r.boardTime)}<br>⬇️ Drop: ${esc(r.drop)} at ${fmt(r.dropTime)}<br>
      💺 ${r.remaining} seats remaining on this trip</p></div>`;
    loadTrips(); loadHistory();
  } catch (e) { m.textContent = e.message; m.classList.add("err"); loadTrips(); }
}

async function cancelBooking() {
  const m = $("#cMsg"); m.className = "msg";
  try {
    const r = await rpc("cancel_booking", {p_booking_id: $("#cId").value, p_id: $("#cPid").value});
    m.textContent = r.message; m.classList.add("ok"); loadTrips(); loadHistory();
  } catch (e) { m.textContent = e.message; m.classList.add("err"); }
}

async function loadHistory() {
  const id = $("#hId").value.trim();
  try {
    const h = await rpc("get_history", {p_id: id});
    $("#hTable").innerHTML = "<tr><th>When</th><th>Action</th>" + (h.mine ? "<th>Booking ID</th>" : "") +
      "<th>Passenger</th><th>Date</th><th>Shuttle</th><th>Time</th><th>From → To</th></tr>" +
      (h.events.map(e => `<tr><td>${e.time.replace("T", " ")}</td>
        <td class="${e.action === "BOOK" ? "tag-b" : "tag-c"}">${e.action === "BOOK" ? "Booked" : "Cancelled"}</td>
        ${h.mine ? `<td>${e.bookingId}</td>` : ""}<td>${esc(e.name)} <span class="muted">(${esc(e.id)})</span></td>
        <td>${e.date}</td><td>${e.vehicle}</td><td>${fmt(e.departure)}</td><td>${esc(e.board)} → ${esc(e.drop)}</td></tr>`).join("")
        || `<tr><td colspan="8" class="muted">No history yet.</td></tr>`);
  } catch (e) { $("#hTable").innerHTML = `<tr><td>${esc(e.message)}</td></tr>`; }
}

function renderRoutes() {
  const mk = veh => {
    const t = trips.find(x => x.vehicle === veh); if (!t) return "";
    return `<div><h3>${veh} · ${esc(t.route)}</h3><table><tr><th>Stop</th><th>Minutes after departure</th></tr>` +
      t.stops.map(s => { const base = t.time.split(":").map(Number), cur = s.time.split(":").map(Number);
        return `<tr><td>${esc(s.name)}</td><td>+${(cur[0]*60+cur[1])-(base[0]*60+base[1])} min</td></tr>`; }).join("") +
      `</table><p class="small muted">Departures every 30 min · ${fmt(trips.filter(x => x.vehicle === veh)[0].time)} to ${fmt(trips.filter(x => x.vehicle === veh).slice(-1)[0].time)}</p></div>`;
  };
  $("#routeTables").innerHTML = mk("IARE-EV-1") + mk("IARE-EV-2");
}
init();
