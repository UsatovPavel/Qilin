package qilin.ucfs.benchmark.csprogs;

import java.util.ArrayList;

public class TypedCopy {
    static final class Item {}

    public static void main(String[] args) {
        ArrayList<Item> list = new ArrayList<>();
        Item value = new Item();
        list.add(value);
        Item[] empty = new Item[0];
        Item[] copy = list.toArray(empty);
        observe(empty, copy, copy[0], value);
        ArrayList<String> words = new ArrayList<>();
        words.add("value");
        words.toArray(new String[0]);
    }

    static void observe(Item[] input, Item[] result, Item read, Item original) {}
}
