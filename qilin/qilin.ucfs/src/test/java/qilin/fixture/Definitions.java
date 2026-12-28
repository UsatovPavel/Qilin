package qilin.fixture;

public class Definitions {
    public static class Parent {
        public Parent self() { return this; }
    }
    public static final class Child extends Parent {
        @Override public Child self() { return this; }
        public Child other() { return new Child(); }
    }
    public static final class Extra {}
    public static Object either(boolean choose) {
        Object result;
        if (choose) result = new Parent();
        else result = new Extra();
        return result;
    }
    public static Child fluent(Child receiver) {
        Child out = receiver.self();
        return out;
    }
    public static Object unknown(Child receiver) {
        return receiver.other();
    }
    public static Parent covariant(Parent receiver) {
        return receiver.self();
    }
    public static void main(String[] args) {
        Child child = new Child();
        Object a = either(args.length > 0);
        Object b = fluent(child);
        Object c = unknown(child);
        Object d = covariant(child);
        if (a == b || c == d) throw new AssertionError();
    }
}
