package micro.j24;

import kcheck.Check;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Java pair of m24coll: listOf -> Arrays.asList (via CollectionsKt.listOf), inline map/filter -> explicit loops
public class J24 {
    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        List<Object> l1 = Arrays.asList(new Object[] { o1 });
        List<Object> l2 = new ArrayList<>();
        l2.add(o2);
        List<Object> m1 = new ArrayList<>(l1.size());
        for (Object x : l1) m1.add(x);
        List<Object> f2 = new ArrayList<>();
        for (Object x : l2) if (x != o1) f2.add(x);
        Check.key("m1", m1.get(0));
        Check.key("f2", f2.get(0));
    }
}
