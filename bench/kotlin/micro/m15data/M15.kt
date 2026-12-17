package micro.m15
import kcheck.Check

data class P(val a: Any, val b: Any)

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val o3 = Any() // @o3:java.lang.Object
    val p = P(o1, o2) // @p:micro.m15.P
    val q = p.copy(b = o3)
    val (qa, qb) = q
    Check.key("qa", qa)
    Check.key("qb", qb)
    Check.key("pb", p.component2())
}
