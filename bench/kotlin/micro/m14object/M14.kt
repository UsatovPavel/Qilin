package micro.m14
import kcheck.Check

object Reg { var last: Any? = null }

class H { companion object { fun make(x: Any): Any = x } }

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    Reg.last = o1
    Check.key("last", Reg.last)
    val m1 = H.make(o1)
    val m2 = H.make(o2)
    Check.key("m1", m1)
    Check.key("m2", m2)
}
