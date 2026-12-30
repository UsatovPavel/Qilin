package qilin.ucfs.benchmark.csprogs;

public class ThrownRead {
    static final class Box { RuntimeException value; }
    static void read(Box b) { throw b.value; }

    static RuntimeException go() {
        Box b = new Box();
        RuntimeException value = new RuntimeException();
        b.value = value;
        try {
            read(b);
        } catch (RuntimeException caught) {
            return caught;
        }
        return null;
    }

    public static void main(String[] args) {
        RuntimeException result = go();
        Check.mayAlias(result, result);
    }
}
