package micro.m16
import kcheck.Check

// property accessors on two objects (getter/setter pattern)
class Box(var item: Any)

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val o3 = Any() // @o3:java.lang.Object
    val b1 = Box(o3)
    val b2 = Box(o3)
    b1.item = o1
    b2.item = o2
    Check.key("i1", b1.item)
    Check.key("i2", b2.item)
}
