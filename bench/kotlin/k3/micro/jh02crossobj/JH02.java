package k3.jh02;

import kcheck.Check;
import java.util.function.Function;

// Java pair of h02crossobj: an anonymous class around the function, stored in a field
public class JH02 {
    interface Fn { Object call(Object x); }

    static Fn holder;

    static Object wrap(Function<Object, Object> f, Object x) {
        holder = new Fn() { public Object call(Object y) { return f.apply(y); } };
        return holder.call(x);
    }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Object r1 = wrap(y -> y, o1);
        Object r2 = wrap(y -> y, o2);
        Check.key("r1", r1);
        Check.key("r2", r2);
    }
}
