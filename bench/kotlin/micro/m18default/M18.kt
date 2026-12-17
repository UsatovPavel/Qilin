package micro.m18
import kcheck.Check

fun pick(a: Any, b: Any = Any()): Any = if (a.hashCode() == b.hashCode()) b else a // @d:java.lang.Object

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = pick(o1)
    val r2 = pick(o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
