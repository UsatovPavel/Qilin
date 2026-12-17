package micro.m16
// K3 (KD19): copy of the K1 program with every probe on a named local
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
    val i1 = b1.item
    Check.key("i1", i1)
    val i2 = b2.item
    Check.key("i2", i2)
}
