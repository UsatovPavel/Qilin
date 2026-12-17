package micro.j14;

import kcheck.Check;

// Java pair of m14object: a static field and a static method in place of object/companion
public class J14 {
    static Object last;

    static final class H { static Object make(Object x) { return x; } }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        last = o1;
        Check.key("last", last);
        Object m1 = H.make(o1);
        Object m2 = H.make(o2);
        Check.key("m1", m1);
        Check.key("m2", m2);
    }
}
