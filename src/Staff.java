public class Staff extends Passenger {
    public Staff(String name, String id) { super(name, id); }
    @Override public String getCategory() { return "Staff"; }
}
