package k3.h02
import kcheck.Check

// H3 negative: inline function wraps a crossinline lambda into an object expression stored in a field
interface Fn { fun call(x: Any): Any }

var holder: Fn? = null

inline fun wrap(crossinline f: (Any) -> Any, x: Any): Any {
    holder = object : Fn { override fun call(x: Any): Any = f(x) }
    return holder!!.call(x)
}

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = wrap({ it }, o1)
    val r2 = wrap({ it }, o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
