package k3.j17;

import kcheck.Check;
// Java pair of m17lazy: two lazily initialised fields written by hand
public class J17 {
    static class L {
        private final Object o1, o2;
        private Object p, q;
        L(Object o1, Object o2) { this.o1 = o1; this.o2 = o2; }
        Object getP() { if (p == null) p = o1; return p; }
        Object getQ() { if (q == null) q = o2; return q; }
    }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        L l = new L(o1, o2);
        Check.key("p", l.getP());
        Check.key("q", l.getQ());
    }
}
