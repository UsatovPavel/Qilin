package qilin.ucfs.benchmark.csprogs;

public class BridgeChecks {
    static class G implements Comparable<G> {
        public int compareTo(G value) { return value == null ? 0 : 1; }
    }
    static class Child extends G {}
    static class H {}
    static class Ordinary {
        int compareTo(Object value) { return value == null ? 0 : 1; }
    }
    static Object alternatives(Object value, boolean flag, Object other) {
        Object result;
        if (flag) result = (G) value;
        else result = other;
        return result;
    }
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void main(String[] args) {
        Comparable receiver = new G();
        G accepted = new Child();
        H rejected = new H();
        if (receiver.compareTo(accepted) != 1) throw new AssertionError();
        if (receiver.compareTo(null) != 0) throw new AssertionError();
        try { receiver.compareTo(rejected); throw new AssertionError(); }
        catch (ClassCastException expected) {
            if (new Ordinary().compareTo(rejected) != 1) throw new AssertionError();
        }
        if (alternatives(accepted, true, rejected) != accepted) throw new AssertionError();
        if (alternatives(accepted, false, rejected) != rejected) throw new AssertionError();
    }
}
