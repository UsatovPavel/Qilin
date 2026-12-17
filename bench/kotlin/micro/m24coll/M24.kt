package micro.m24
import kcheck.Check

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val l1 = listOf(o1)
    val l2 = mutableListOf<Any>()
    l2.add(o2)
    val m1 = l1.map { it }
    val f2 = l2.filter { it !== o1 }
    Check.key("m1", m1[0])
    Check.key("f2", f2[0])
}
