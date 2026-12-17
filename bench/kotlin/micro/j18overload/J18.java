package micro.j18;

import kcheck.Check;

// Java pair of m18default: an overload supplies the default argument
public class J18 {
    static Object pick(Object a, Object b) { return a.hashCode() == b.hashCode() ? b : a; }

    static Object pick(Object a) { return pick(a, new Object()); } // @d:java.lang.Object

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Object r1 = pick(o1);
        Object r2 = pick(o2);
        Check.key("r1", r1);
        Check.key("r2", r2);
    }
}
