package qilin.ucfs.benchmark.csprogs;

public class NestedThread extends Thread {
    static Thread currentThread;

    public static void main(String[] args) {
        new NestedThread().start();
    }

    @Override public void run() {
        Thread child = new Child();
        child.start();
    }

    static class Child extends Thread {
        @Override public void run() {
            currentThread = Thread.currentThread();
        }
    }
}
