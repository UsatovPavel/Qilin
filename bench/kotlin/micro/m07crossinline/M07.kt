package micro.m07
import kcheck.Check

// crossinline: the lambda is called from a nested lambda, compiled to a class per call site
inline fun cross(crossinline f: (Any) -> Any, x: Any): Any {
    val g = { y: Any -> f(y) }
    return g(x)
}

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = cross({ it }, o1)
    val r2 = cross({ it }, o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
