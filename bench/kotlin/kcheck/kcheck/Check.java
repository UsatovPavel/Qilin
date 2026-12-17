package kcheck;

/**
 * Probes of the K-micro corpus. {@code key(name, x)} marks x as a key variable named {@code name}: the static side reads the
 * points-to set of the argument at the call site, the dynamic agent instruments this method's entry and records the allocation
 * site of x. The body is empty on purpose (no flows, no allocations, static void).
 */
public final class Check {
    private Check() { }

    public static void key(String name, Object x) { }
}
