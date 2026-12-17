package micro.m13
import kcheck.Check

// stdlib restricted suspension: sequence {} / yield
fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val s1 = sequence { yield(o1) }
    val s2 = sequence { yield(o2) }
    Check.key("f1", s1.first())
    Check.key("f2", s2.first())
}
