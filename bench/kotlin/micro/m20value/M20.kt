package micro.m20
import kcheck.Check

@JvmInline
value class W(val v: Any)

fun id(x: Any): Any = x

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val b1 = id(W(o1))
    val b2 = id(W(o2))
    Check.key("v1", (b1 as W).v)
    Check.key("v2", (b2 as W).v)
}
