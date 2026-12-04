import java.time.LocalDateTime;

public class Booking {
    private final String id;
    private final Passenger passenger;
    private final String date;
    private final String tripId;
    private final String boardingStop;
    private final String dropStop;
    private final LocalDateTime createdAt;

    public Booking(String id, Passenger p, String date, String tripId,
                   String boardingStop, String dropStop, LocalDateTime createdAt) {
        this.id = id; this.passenger = p; this.date = date; this.tripId = tripId;
        this.boardingStop = boardingStop; this.dropStop = dropStop; this.createdAt = createdAt;
    }
    public String getId() { return id; }
    public Passenger getPassenger() { return passenger; }
    public String getDate() { return date; }
    public String getTripId() { return tripId; }
    public String getBoardingStop() { return boardingStop; }
    public String getDropStop() { return dropStop; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
