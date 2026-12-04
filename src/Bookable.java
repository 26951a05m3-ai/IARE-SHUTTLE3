public interface Bookable {
    boolean book(Booking booking);
    boolean cancel(String bookingId);
    int remainingSeats();
}
