package micro.m23
import kcheck.Check

interface Sh { fun area(): Any }

class Sq(val v: Any) : Sh { override fun area(): Any = v }

class Del(s: Sh) : Sh by s

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val d1: Sh = Del(Sq(o1))
    val d2: Sh = Del(Sq(o2))
    Check.key("a1", d1.area())
    Check.key("a2", d2.area())
}
