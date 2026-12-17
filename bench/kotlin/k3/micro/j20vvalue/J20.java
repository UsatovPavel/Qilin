package k3.j20;
// K3 (KD19): copy of the K1 program with every probe on a named local

import kcheck.Check;
// Java pair of m20value: a final wrapper class allocated at each use
public class J20 {
    static final class W { final Object v; W(Object v) { this.v = v; } }

    static Object id(Object x) { return x; }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Object b1 = id(new W(o1));
        Object b2 = id(new W(o2));
        Object v1 = ((W) b1).v;
        Check.key("v1", v1);
        Object v2 = ((W) b2).v;
        Check.key("v2", v2);
    }
}
