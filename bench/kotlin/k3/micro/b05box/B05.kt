package k3.b05
import kcheck.Check

// H2 pair of s05resumer: the values are put into two boxes and read from there
class Slot { var v: Any? = null }

fun waitValue(s: Slot): Any = s.v!!

fun main() {
    val s1 = Slot()
    val s2 = Slot()
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    s1.v = o1
    s2.v = o2
    val r1 = waitValue(s1)
    Check.key("r1", r1)
    val r2 = waitValue(s2)
    Check.key("r2", r2)
}
