package k3.b04
import kcheck.Check

// H2 pair of s04delay: a blocking sleep instead of delay
fun later(x: Any): Any { Thread.sleep(1); return x }

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = later(o1)
    val r2 = later(o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
