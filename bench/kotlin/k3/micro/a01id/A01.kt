package k3.a01
import kcheck.Check

// K3 acceptance: one function called from two sites with values held in named locals (no shared stack local, KD14)
fun id(x: Any): Any = x

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = id(o1)
    val r2 = id(o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
