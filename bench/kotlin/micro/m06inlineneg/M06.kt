package micro.m06
import kcheck.Check

// inline function that passes its lambda to an ordinary higher-order function (H3 negative)
fun apply1(f: (Any) -> Any, x: Any): Any = f(x)

inline fun viaHof(noinline f: (Any) -> Any, x: Any): Any = apply1(f, x)

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = viaHof({ it }, o1)
    val r2 = viaHof({ it }, o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
