package k3.b03
import kcheck.Check

// H2 pair of s03syncresume: the value is returned directly
fun give(x: Any): Any = x

fun body() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = give(o1)
    val r2 = give(o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}

fun main() {
    body()
}
