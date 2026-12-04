public class Student extends Passenger {
    public Student(String name, String id) { super(name, id); }
    @Override public String getCategory() { return "Student"; }
}
