package qilin.ucfs.benchmark.csprogs;

import java.util.LinkedHashSet;

public class DirectArray {
    public static void main(String[] args) {
        LinkedHashSet<String[]> set = new LinkedHashSet<>();
        String[] zone = new String[]{"zone"};
        set.add(zone);
        String[][] empty = new String[0][];
        String[][] result = set.toArray(empty);
        observe(empty, result, result[0], zone);
        checkObjects(set);
    }

    static void checkObjects(LinkedHashSet<String[]> set) {
        Object[] objects = new Object[0];
        observeObjects(objects, set.toArray(objects));
    }

    static void observe(String[][] input, String[][] result, String[] read, String[] original) {}
    static void observeObjects(Object[] input, Object[] result) {}
}
