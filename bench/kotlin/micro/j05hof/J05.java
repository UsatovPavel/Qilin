package micro.j05;

import kcheck.Check;
import java.util.function.Function;

// Java pair of m05inline: the same algorithm with an ordinary (not inlined) higher-order function
public class J05 {
    static Object inl(Function<Object, Object> f, Object x) { return f.apply(x); }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Object r1 = inl(y -> y, o1);
        Object r2 = inl(y -> y, o2);
        Check.key("r1", r1);
        Check.key("r2", r2);
    }
}
