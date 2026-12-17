package micro.j01;

import kcheck.Check;
import java.util.function.Function;

// Java pair of m01lambda: two different lambdas passed to one higher-order function
public class J01 {
    static Object apply1(Function<Object, Object> f, Object x) { return f.apply(x); }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Object r1 = apply1(y -> y, o1);
        Object r2 = apply1(y -> y, o2);
        Check.key("r1", r1);
        Check.key("r2", r2);
    }
}
