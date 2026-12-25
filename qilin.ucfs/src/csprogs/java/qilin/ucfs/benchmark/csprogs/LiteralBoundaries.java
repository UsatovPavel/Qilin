package qilin.ucfs.benchmark.csprogs;

public class LiteralBoundaries {
    static Object sink;
    static class Box extends RuntimeException {
        Object value;
    }
    static void store(Object p) {
        new Box().value = p;
    }

    static String left() { return "first"; }
    static String right() { return "second"; }
    static Object make() { return new StringBuilder(); }
    public static void main(String[] args) {
        store(new Object());
        sink = new Box().value;
        sink = left();
        sink = right();
        sink = make();
        sink = new StringBuilder();
        sink = LiteralBoundaries.class;
    }
}
