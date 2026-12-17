package micro.j21;
// K3 (KD19): copy of the K1 program with every probe on a named local

import kcheck.Check;
import java.util.function.Supplier;

// Java pair of m21callref: bound method references (invokedynamic in Java)
public class J21 {
    static final class C {
        final Object tag;
        C(Object tag) { this.tag = tag; }
        Object m() { return tag; }
    }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        C c1 = new C(o1); // @c1:micro.j21.J21$C
        C c2 = new C(o2); // @c2:micro.j21.J21$C
        Supplier<Object> f1 = c1::m;
        Supplier<Object> f2 = c2::m;
        Object r1 = f1.get();
        Check.key("r1", r1);
        Object r2 = f2.get();
        Check.key("r2", r2);
    }
}
