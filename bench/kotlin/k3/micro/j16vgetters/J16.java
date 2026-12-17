package micro.j16;
// K3 (KD19): copy of the K1 program with every probe on a named local

import kcheck.Check;

// Java pair of m16props: getter/setter on two objects
public class J16 {
    static final class Box {
        private Object item;
        Box(Object item) { this.item = item; }
        Object getItem() { return item; }
        void setItem(Object x) { item = x; }
    }

    public static void main(String[] args) {
        Object o1 = new Object(); // @o1:java.lang.Object
        Object o2 = new Object(); // @o2:java.lang.Object
        Object o3 = new Object(); // @o3:java.lang.Object
        Box b1 = new Box(o3);
        Box b2 = new Box(o3);
        b1.setItem(o1);
        b2.setItem(o2);
        Object i1 = b1.getItem();
        Check.key("i1", i1);
        Object i2 = b2.getItem();
        Check.key("i2", i2);
    }
}
