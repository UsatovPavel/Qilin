package micro.m21
// K3 (KD19): copy of the K1 program with every probe on a named local
import kcheck.Check

// bound callable references: the receiver goes through CallableReference.<init>
class C(val tag: Any) { fun m(): Any = tag }

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val c1 = C(o1) // @c1:micro.m21.C
    val c2 = C(o2) // @c2:micro.m21.C
    val f1 = c1::m
    val f2 = c2::m
    val r1 = f1()
    Check.key("r1", r1)
    val r2 = f2()
    Check.key("r2", r2)
}
