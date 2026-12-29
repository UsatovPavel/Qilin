package qilin.ucfs.benchmark.csprogs;

public class SharedHandler {
    static RuntimeException globalThrow;

    static void fail(RuntimeException ex) { throw ex; }

    static RuntimeException relay(RuntimeException x) {
        try {
            fail(x);
        } catch (IllegalArgumentException | IllegalStateException caught) {
            return caught;
        }
        return null;
    }

    public static void main(String[] args) {
        globalThrow = new IllegalArgumentException();
        RuntimeException first = relay(globalThrow);
        RuntimeException second = relay(new IllegalStateException());
        if (first != globalThrow || second == first) throw new AssertionError();
    }
}
