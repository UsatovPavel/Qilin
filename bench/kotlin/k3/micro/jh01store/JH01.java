package k3.jh01;

import kcheck.Check;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

// Java pair of h01store: an ordinary higher-order function stores the lambda into a list and calls it from there
public class JH01 {
    static final List<Function<Object, Object>> fs = new ArrayList<>();

    static Object keep(Function<Object, Object> f, Object x) { fs.add(f); return fs.get(fs.size() - 1).apply(x); }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Object r1 = keep(y -> y, o1);
        Object r2 = keep(y -> y, o2);
        Check.key("r1", r1);
        Check.key("r2", r2);
    }
}
