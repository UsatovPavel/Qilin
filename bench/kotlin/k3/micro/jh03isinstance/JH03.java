package k3.jh03;

import kcheck.Check;
import java.util.ArrayList;
import java.util.List;

// Java pair of h03reified: the type is passed as a Class and checked with isInstance, the same list copy as filterIsInstance
public class JH03 {
    static class A { }
    static class B { }

    static Object pick(List<Object> xs, Class<?> c) {
        List<Object> d = new ArrayList<>();
        for (Object e : xs) if (c.isInstance(e)) d.add(e);
        return d.get(0);
    }

    public static void main(String[] args) {
        Object o1 = new A(); // @o1:k3.jh03.JH03$A
        Object o2 = new B(); // @o2:k3.jh03.JH03$B
        List<Object> xs = new ArrayList<>();
        xs.add(o1);
        xs.add(o2);
        Object r1 = pick(xs, A.class);
        Object r2 = pick(xs, B.class);
        Check.key("r1", r1);
        Check.key("r2", r2);
    }
}
