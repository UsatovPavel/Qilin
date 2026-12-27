package qilin.ucfs.benchmark.csprogs;

/** The receiver and the last two call sites are the same for both arguments. */
public final class SharedReceiver {
    Object id(Object x) {
        return x;
    }

    Object id2(Object x) {
        return id(x);
    }

    Object id3(Object x) {
        return id2(x);
    }

    public static void main(String[] args) {
        SharedReceiver a = new SharedReceiver();
        Object o1 = new Object();
        Object o2 = new Object();
        Object v1 = a.id3(o1);
        Object v2 = a.id3(o2);

        Check.mayAlias(v1, o1);
        Check.mayAlias(v2, o2);
        Check.notAlias(v1, v2);
    }
}
