package micro.m25
import kcheck.Check

// a local function writing a captured var, and an extension function
fun Any.self(): Any = this

fun main() {
    val o0 = Any() // @o0:java.lang.Object
    val o1 = Any() // @o1:java.lang.Object
    var acc: Any = o0
    fun set(x: Any) { acc = x }
    set(o1)
    Check.key("acc", acc)
    Check.key("s", o1.self())
}
