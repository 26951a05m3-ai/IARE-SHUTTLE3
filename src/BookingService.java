import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;

public class BookingService {
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    static final int SEATS = 6;                       // 6-seater electric shuttle
    static final LocalTime FIRST = LocalTime.of(9, 30);
    static final LocalTime COLLEGE_END = LocalTime.of(15, 50);

    // Edit these to match the real campus (offsets = minutes after departure)
    static final String[] ROUTE_A = {"Main Gate", "Admin Block", "Academic Blocks", "Library", "Canteen", "Hostels", "Sports Ground"};
    static final int[]    OFF_A   = {0, 3, 6, 9, 12, 16, 19};
    static final String[] ROUTE_B = {"Main Gate", "Sports Ground", "Hostels", "Canteen", "Library", "Academic Blocks", "Admin Block"};
    static final int[]    OFF_B   = {0, 3, 6, 10, 13, 16, 18};
    static final int LOOP_MINUTES = 20;

    private final Map<String, Shuttle> shuttles = new LinkedHashMap<>();   // key = date|tripId
    private final List<String[]> history = new ArrayList<>();
    private final Path historyFile;
    private int counter = 1000;

    public BookingService(Path dataDir) throws IOException {
        Files.createDirectories(dataDir);
        historyFile = dataDir.resolve("history.csv");
        if (Files.exists(historyFile)) replay();
    }

    // ---------- schedule ----------
    private void buildDay(String date) {
        if (shuttles.containsKey(date + "|S1-0930")) return;
        addTrips(date, "IARE-EV-1", "Route A: Clockwise Campus Loop", "S1", FIRST, ROUTE_A, OFF_A);
        addTrips(date, "IARE-EV-2", "Route B: Anticlockwise Campus Loop", "S2", FIRST.plusMinutes(15), ROUTE_B, OFF_B);
    }
    private void addTrips(String date, String vehicle, String route, String code,
                          LocalTime start, String[] stops, int[] off) {
        for (LocalTime t = start; !t.plusMinutes(LOOP_MINUTES).isAfter(COLLEGE_END); t = t.plusMinutes(30)) {
            String id = code + "-" + String.format("%02d%02d", t.getHour(), t.getMinute());
            shuttles.put(date + "|" + id, new Shuttle(id, vehicle, route, date, t, SEATS, stops, off));
        }
    }
    private Shuttle find(String date, String tripId) {
        buildDay(date);
        return shuttles.get(date + "|" + tripId);
    }

    // ---------- booking ----------
    public synchronized Booking book(String date, String tripId, String type, String name,
                                     String id, String board, String drop) {
        LocalDate d = parseDate(date);
        name = clean(name); id = clean(id).toUpperCase();
        if (!name.matches("[A-Za-z .]{2,40}")) throw new IllegalArgumentException("Enter a valid name (letters only, 2-40 characters).");
        if (!id.matches("[A-Z0-9]{5,15}")) throw new IllegalArgumentException("Enter a valid roll number / staff ID (5-15 letters or digits).");
        Shuttle s = find(d.toString(), tripId);
        if (s == null) throw new IllegalArgumentException("Selected trip does not exist.");
        if (d.equals(LocalDate.now(IST)) && !s.getDepartureTime().isAfter(LocalTime.now(IST)))
            throw new IllegalArgumentException("This shuttle has already departed. Choose a later time.");
        if (!s.getStops().containsKey(board) || !s.getStops().containsKey(drop))
            throw new IllegalArgumentException("Choose valid boarding and drop-off stops.");
        if (board.equals(drop)) throw new IllegalArgumentException("Boarding and drop-off stops must be different.");
        if (s.hasPassenger(id)) throw new IllegalArgumentException("You already have a seat on this trip.");
        if (s.isFull()) throw new IllegalArgumentException("Sorry, this shuttle is full (" + SEATS + "/" + SEATS + " seats booked).");

        Passenger p = "Staff".equalsIgnoreCase(type) ? new Staff(name, id) : new Student(name, id);
        Booking b = new Booking("IARE" + (++counter), p, d.toString(), tripId, board, drop, LocalDateTime.now(IST));
        if (!s.book(b)) throw new IllegalArgumentException("Booking failed. Please try again.");
        log("BOOK", b, s);
        return b;
    }

    public synchronized Booking cancel(String bookingId, String passengerId) {
        bookingId = clean(bookingId).toUpperCase(); passengerId = clean(passengerId).toUpperCase();
        for (Shuttle s : shuttles.values()) {
            Booking b = s.getBooking(bookingId);
            if (b != null) {
                if (!b.getPassenger().getId().equalsIgnoreCase(passengerId))
                    throw new IllegalArgumentException("Roll number / ID does not match this booking.");
                s.cancel(bookingId);
                log("CANCEL", b, s);
                return b;
            }
        }
        throw new IllegalArgumentException("Booking ID not found (or already cancelled).");
    }

    private LocalDate parseDate(String date) {
        try {
            LocalDate d = LocalDate.parse(date);
            LocalDate today = LocalDate.now(IST);
            if (d.isBefore(today) || d.isAfter(today.plusDays(6)))
                throw new IllegalArgumentException("You can book only for today and the next 6 days.");
            return d;
        } catch (java.time.format.DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException("Invalid date.");
        }
    }
    private static String clean(String s) { return s == null ? "" : s.replaceAll("[,\\r\\n]", " ").trim(); }

    // ---------- history (append-only CSV event log) ----------
    private void log(String action, Booking b, Shuttle s) {
        String[] e = {LocalDateTime.now(IST).withNano(0).toString(), action, b.getId(), b.getDate(), s.getTripId(),
                s.getVehicle(), s.getRoute(), s.getDepartureTime().toString(), b.getPassenger().getName(),
                b.getPassenger().getId(), b.getPassenger().getCategory(), b.getBoardingStop(), b.getDropStop()};
        history.add(e);
        try {
            Files.writeString(historyFile, String.join(",", e) + System.lineSeparator(),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) { System.err.println("Could not save history: " + ex.getMessage()); }
    }

    private void replay() throws IOException {
        for (String line : Files.readAllLines(historyFile)) {
            String[] e = line.split(",", -1);
            if (e.length != 13) continue;
            history.add(e);
            Shuttle s = find(e[3], e[4]);
            if (s == null) continue;
            int num = Integer.parseInt(e[2].replaceAll("\\D", "0"));
            counter = Math.max(counter, num);
            if (e[1].equals("BOOK")) {
                Passenger p = e[10].equals("Staff") ? new Staff(e[8], e[9]) : new Student(e[8], e[9]);
                s.book(new Booking(e[2], p, e[3], e[4], e[11], e[12], LocalDateTime.parse(e[0])));
            } else s.cancel(e[2]);
        }
    }

    // ---------- JSON views ----------
    private static String mask(String id) { return id.length() <= 3 ? id : "*******" + id.substring(id.length() - 3); }

    public synchronized String tripsJson(String date) {
        LocalDate d = parseDate(date);
        buildDay(d.toString());
        List<Shuttle> list = new ArrayList<>();
        for (Shuttle s : shuttles.values()) if (s.getDate().equals(d.toString())) list.add(s);
        list.sort(Comparator.comparing(Shuttle::getDepartureTime).thenComparing(Shuttle::getVehicle));
        boolean today = d.equals(LocalDate.now(IST));
        StringBuilder sb = new StringBuilder("{\"date\":" + Json.q(d.toString()) + ",\"trips\":[");
        for (int i = 0; i < list.size(); i++) {
            Shuttle s = list.get(i);
            boolean departed = today && !s.getDepartureTime().isAfter(LocalTime.now(IST));
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(Json.q(s.getTripId()))
              .append(",\"vehicle\":").append(Json.q(s.getVehicle()))
              .append(",\"route\":").append(Json.q(s.getRoute()))
              .append(",\"time\":").append(Json.q(s.getDepartureTime().toString()))
              .append(",\"total\":").append(s.getTotalSeats())
              .append(",\"booked\":").append(s.getBookedSeats())
              .append(",\"remaining\":").append(s.remainingSeats())
              .append(",\"departed\":").append(departed)
              .append(",\"stops\":").append(stopsJson(s))
              .append(",\"passengers\":[");
            List<Booking> ps = s.getPassengerList();
            for (int j = 0; j < ps.size(); j++) {
                Booking b = ps.get(j);
                if (j > 0) sb.append(',');
                sb.append("{\"name\":").append(Json.q(b.getPassenger().getName()))
                  .append(",\"id\":").append(Json.q(mask(b.getPassenger().getId())))
                  .append(",\"category\":").append(Json.q(b.getPassenger().getCategory()))
                  .append(",\"board\":").append(Json.q(b.getBoardingStop()))
                  .append(",\"drop\":").append(Json.q(b.getDropStop())).append('}');
            }
            sb.append("]}");
        }
        return sb.append("]}").toString();
    }

    private String stopsJson(Shuttle s) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<String, LocalTime> e : s.getStops().entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"name\":").append(Json.q(e.getKey())).append(",\"time\":").append(Json.q(e.getValue().toString())).append('}');
        }
        return sb.append(']').toString();
    }

    public synchronized String bookingJson(Booking b) {
        Shuttle s = find(b.getDate(), b.getTripId());
        return "{\"bookingId\":" + Json.q(b.getId()) + ",\"name\":" + Json.q(b.getPassenger().getName())
            + ",\"category\":" + Json.q(b.getPassenger().getCategory())
            + ",\"date\":" + Json.q(b.getDate()) + ",\"vehicle\":" + Json.q(s.getVehicle())
            + ",\"route\":" + Json.q(s.getRoute()) + ",\"departure\":" + Json.q(s.getDepartureTime().toString())
            + ",\"board\":" + Json.q(b.getBoardingStop()) + ",\"boardTime\":" + Json.q(s.getStops().get(b.getBoardingStop()).toString())
            + ",\"drop\":" + Json.q(b.getDropStop()) + ",\"dropTime\":" + Json.q(s.getStops().get(b.getDropStop()).toString())
            + ",\"remaining\":" + s.remainingSeats() + "}";
    }

    /** With an id: that person's full history. Without: the latest 50 events with masked IDs. */
    public synchronized String historyJson(String id) {
        boolean mine = id != null && !id.isBlank();
        StringBuilder sb = new StringBuilder("{\"mine\":" + mine + ",\"events\":[");
        int count = 0;
        for (int i = history.size() - 1; i >= 0 && count < 50; i--) {
            String[] e = history.get(i);
            if (mine && !e[9].equalsIgnoreCase(id.trim())) continue;
            if (count++ > 0) sb.append(',');
            sb.append("{\"time\":").append(Json.q(e[0])).append(",\"action\":").append(Json.q(e[1]))
              .append(",\"bookingId\":").append(Json.q(mine ? e[2] : ""))
              .append(",\"date\":").append(Json.q(e[3])).append(",\"vehicle\":").append(Json.q(e[5]))
              .append(",\"departure\":").append(Json.q(e[7])).append(",\"name\":").append(Json.q(e[8]))
              .append(",\"id\":").append(Json.q(mine ? e[9] : mask(e[9])))
              .append(",\"board\":").append(Json.q(e[11])).append(",\"drop\":").append(Json.q(e[12])).append('}');
        }
        return sb.append("]}").toString();
    }

    public String routesJson() {
        return "{\"seats\":" + SEATS + ",\"stops\":[" + String.join(",",
            Arrays.stream(ROUTE_A).map(Json::q).toArray(String[]::new)) + "]}";
    }
}
