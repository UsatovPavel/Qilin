package qilin.ucfs.benchmark.csprogs;

public class PartialDimensions {
    static Object[] make() {
        return new Object[1];
    }

    public static void main(String[] args) {
        Object[][][] partial = new Object[2][2][];
        Object[][][] alias = partial;
        Object[] supplied = make();
        alias[0][0] = supplied;
        Object[] actual = partial[0][0];
        Object[][][] complete = new Object[2][2][1];
        int[][][] primitive = new int[2][2][];
        if (actual != supplied || complete[0][0] == null || primitive[0][0] != null) {
            throw new AssertionError();
        }
    }
}
