package micro.m17
// K3 (KD19): copy of the K1 program with every probe on a named local
import kcheck.Check

// two lazy properties: values go through the single allocation site of SynchronizedLazyImpl (funnel A)
class L(o1: Any, o2: Any) {
    val p: Any by lazy { o1 }
    val q: Any by lazy { o2 }
}

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val l = L(o1, o2)
    val p = l.p
    Check.key("p", p)
    val q = l.q
    Check.key("q", q)
}
