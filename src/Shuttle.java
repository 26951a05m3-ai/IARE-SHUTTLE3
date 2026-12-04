import java.time.LocalTime;
import java.util.*;

/** One scheduled trip of one shuttle vehicle on one date. */
public class Shuttle implements Bookable {
    private final String tripId;
    private final String vehicle;
    private final String route;
    private final String date;
    private final LocalTime departureTime;
    private final int totalSeats;
    private final LinkedHashMap<String, LocalTime> stops = new LinkedHashMap<>();
    private final LinkedHashMap<String, Booking> bookings = new LinkedHashMap<>();

    public Shuttle(String tripId, String vehicle, String route, String date,
                   LocalTime departure, int totalSeats, String[] stopNames, int[] offsets) {
        this.tripId = tripId; this.vehicle = vehicle; this.route = route;
        this.date = date; this.departureTime = departure; this.totalSeats = totalSeats;
        for (int i = 0; i < stopNames.length; i++)
            stops.put(stopNames[i], departure.plusMinutes(offsets[i]));
    }

    // bookedSeats is always derived from the list, so the count can never drift.
    public synchronized int getBookedSeats() { return bookings.size(); }
    @Override public synchronized int remainingSeats() { return totalSeats - bookings.size(); }
    public synchronized boolean isFull() { return bookings.size() >= totalSeats; }

    public synchronized boolean hasPassenger(String passengerId) {
        for (Booking b : bookings.values())
            if (b.getPassenger().getId().equalsIgnoreCase(passengerId)) return true;
        return false;
    }

    @Override public synchronized boolean book(Booking b) {
        if (isFull() || hasPassenger(b.getPassenger().getId())) return false;
        bookings.put(b.getId(), b);
        return true;
    }

    @Override public synchronized boolean cancel(String bookingId) {
        return bookings.remove(bookingId) != null;
    }

    public synchronized List<Booking> getPassengerList() { return new ArrayList<>(bookings.values()); }
    public synchronized Booking getBooking(String id) { return bookings.get(id); }

    public String getTripId() { return tripId; }
    public String getVehicle() { return vehicle; }
    public String getRoute() { return route; }
    public String getDate() { return date; }
    public LocalTime getDepartureTime() { return departureTime; }
    public int getTotalSeats() { return totalSeats; }
    public Map<String, LocalTime> getStops() { return stops; }
}
