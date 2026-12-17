package micro.j03;

import kcheck.Check;
import java.util.function.Supplier;

// Java pair of m03samjava
public class J03 {
    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Supplier<Object> s1 = () -> o1;
        Supplier<Object> s2 = () -> o2;
        Check.key("g1", s1.get());
        Check.key("g2", s2.get());
        java.util.ArrayList<String> l = new java.util.ArrayList<>();
        l.add("b"); l.add("a"); l.add("c");
        java.util.Collections.sort(l, (x, y) -> x.compareTo(y));
        System.out.println(l);
    }
}
