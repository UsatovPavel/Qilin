package micro.j02;

import kcheck.Check;
import java.util.function.Supplier;

// Java pair of m02capture: capture of an effectively final local and of a mutable cell (Object[] in place of Ref$ObjectRef)
public class J02 {
    static Object call0(Supplier<Object> f) { return f.get(); }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object[] v = new Object[] { new Object() }; // @o2:java.lang.Object
        Object a = call0(() -> o1);
        Object b = call0(() -> v[0]);
        Check.key("a", a);
        Check.key("b", b);
    }
}
