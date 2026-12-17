package micro.j22;

import kcheck.Check;

// Java pair of m22default: interface default method and a JRE default method (Comparator.reversed)
public class J22 {
    interface G { default Object get(Object x) { return x; } }

    static final class G1 implements G { }

    static final class G2 implements G { public Object get(Object x) { return x; } }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        G g1 = new G1();
        G g2 = new G2();
        Check.key("r1", g1.get(o1));
        Check.key("r2", g2.get(o2));
        java.util.ArrayList<String> l = new java.util.ArrayList<>();
        l.add("a"); l.add("b");
        java.util.Comparator<String> c = (a, b) -> a.compareTo(b);
        java.util.Collections.sort(l, c.reversed());
        System.out.println(l);
    }
}
