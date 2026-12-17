package k3.h01
import kcheck.Check

// H3 negative: the lambda of an inline function (noinline) is stored into a list and called from there
val fs = ArrayList<(Any) -> Any>()

inline fun keep(noinline f: (Any) -> Any, x: Any): Any { fs.add(f); return fs[fs.size - 1](x) }

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = keep({ it }, o1)
    val r2 = keep({ it }, o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
