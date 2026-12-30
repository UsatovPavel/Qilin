package qilin.ucfs.benchmark.csprogs;

public class CaughtField {
    static final class Box { Object value; }
    static void fail(RuntimeException ex) { throw ex; }
    static void write(Box b, RuntimeException ex) {
        try {
            fail(ex);
        } catch (RuntimeException caught) {
            b.value = caught;
        }
    }
    static Object read(Box b) { return b.value; }

    public static void main(String[] args) {
        Box b = new Box();
        RuntimeException value = new RuntimeException();
        write(b, value);
        Object result = read(b);
        Check.mayAlias(value, result);
    }
}
