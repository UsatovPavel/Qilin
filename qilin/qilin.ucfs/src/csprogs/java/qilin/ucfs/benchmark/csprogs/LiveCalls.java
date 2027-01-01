package qilin.ucfs.benchmark.csprogs;

public class LiveCalls {
    interface Product { Object value(); }
    interface Factory { Product make(); }
    static class A implements Product {
        public Object value() { return this; }
    }
    static class B implements Product {
        public Object value() { return this; }
    }
    static class Unused implements Product {
        public Object value() { return this; }
    }
    static class Holder { Product item; }
    static class Maker implements Factory {
        public Product make() { return new B(); }
        Object later(Product old) { return old.value(); }
        Object recurse(Product old, boolean more) {
            if (more) return recurse(old, false);
            return old.value();
        }
    }
    static Object answer;
    static Product observed;
    public static void main(String[] args) {
        Maker maker = new Maker();
        Factory source = maker;
        Product early = new A();
        Product late = source.make();
        observed = late;
        answer = late.value();
        Product both = args.length == 0 ? early : late;
        answer = both.value();
        answer = maker.later(early);
        answer = maker.recurse(early, true);
        Holder h = new Holder();
        h.item = late;
        answer = h.item.value();
    }
}
