package k3.x02
import kcheck.Check

// D3.5 example (bound callable reference funnel): references to two receivers passed to an ordinary higher-order function
class C(val tag: Any) { fun get(): Any = tag }

fun call(f: () -> Any): Any = f()

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val c1 = C(o1)
    val c2 = C(o2)
    val f1 = c1::get
    val f2 = c2::get
    val r1 = call(f1)
    val r2 = call(f2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
