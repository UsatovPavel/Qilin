package qilin.ucfs.benchmark.csprogs;

public class StoreChecks {
    interface I {}
    static class G implements I {}
    static class Child extends G {}
    static class H implements I {}
    static Object rejected(I[] valid) {
        I[] exact = new G[2];
        G g = new G();
        H h = new H();
        exact[0] = g;
        try {
            exact[1] = h;
            throw new AssertionError();
        } catch (ArrayStoreException expected) {
            valid[1] = h;
            return exact[0];
        }
    }
    static Object mixed(boolean flag) {
        I[] array = flag ? new I[1] : new G[1];
        H h = new H();
        array[0] = h;
        return array[0];
    }
    static Object child() {
        I[] array = new G[1];
        Child child = new Child();
        array[0] = child;
        return array[0];
    }
    static G cast(I value) {
        return (G)value;
    }
    public static void main(String[] args) {
        I[] valid = new I[2];
        if (!(rejected(valid) instanceof G) || !(valid[1] instanceof H)) throw new AssertionError();
        if (!(mixed(true) instanceof H)) throw new AssertionError();
        try { mixed(false); throw new AssertionError(); } catch (ArrayStoreException expected) {}
        if (!(child() instanceof Child)) throw new AssertionError();
        if (!(cast(new Child()) instanceof Child)) throw new AssertionError();
        try { cast(new H()); throw new AssertionError(); } catch (ClassCastException expected) {}
    }
}
