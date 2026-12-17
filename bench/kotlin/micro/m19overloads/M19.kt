package micro.m19
import kcheck.Check

@JvmOverloads
fun ov(a: Any, b: Any = Any(), c: Any = Any()): Any = if (a.hashCode() == 0) b else a // @d:java.lang.Object

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = ov(o1)
    val r2 = ov(o2, o1)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
