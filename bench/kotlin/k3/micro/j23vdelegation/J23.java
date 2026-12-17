package micro.j23;
// K3 (KD19): copy of the K1 program with every probe on a named local

import kcheck.Check;

// Java pair of m23delegation: hand-written delegation through a field
public class J23 {
    interface Sh { Object area(); }

    static final class Sq implements Sh { final Object v; Sq(Object v) { this.v = v; } public Object area() { return v; } }

    static final class Del implements Sh { final Sh s; Del(Sh s) { this.s = s; } public Object area() { return s.area(); } }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Sh d1 = new Del(new Sq(o1));
        Sh d2 = new Del(new Sq(o2));
        Object a1 = d1.area();
        Check.key("a1", a1);
        Object a2 = d2.area();
        Check.key("a2", a2);
    }
}
