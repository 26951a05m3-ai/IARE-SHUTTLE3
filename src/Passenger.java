public abstract class Passenger {
    private final String name;
    private final String id;

    public Passenger(String name, String id) {
        this.name = name;
        this.id = id;
    }
    public String getName() { return name; }
    public String getId() { return id; }
    public abstract String getCategory();          // overridden by subclasses
    public String describe() { return name + " (" + getCategory() + ")"; }
}
