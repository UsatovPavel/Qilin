package qilin.ucfs.benchmark.csprogs;

public class CaughtReturn {
    static void fail(RuntimeException ex) { throw ex; }
    static RuntimeException relay(RuntimeException x) {
        try {
            fail(x);
        } catch (RuntimeException caught) {
            return caught;
        }
        return null;
    }
    public static void main(String[] args) {
        RuntimeException original = new RuntimeException();
        RuntimeException result = relay(original);
        if (result != original) throw new AssertionError();
        System.out.println("same object");
    }
}
