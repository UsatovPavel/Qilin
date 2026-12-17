package k3.h03
import kcheck.Check

// H3 negative: reified type parameter, filterIsInstance<T>() over one list
class A
class B

inline fun <reified T> pick(xs: List<Any>): Any = xs.filterIsInstance<T>().first()!!

fun main() {
    val o1 = A() // @o1:k3.h03.A
    val o2 = B() // @o2:k3.h03.B
    val xs = ArrayList<Any>()
    xs.add(o1)
    xs.add(o2)
    val r1 = pick<A>(xs)
    val r2 = pick<B>(xs)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
