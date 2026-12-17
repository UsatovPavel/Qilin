package micro.m01
import kcheck.Check

// two different lambdas passed to one higher-order function (H1 a, b)
fun apply1(f: (Any) -> Any, x: Any): Any = f(x)

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = apply1({ it }, o1)
    val r2 = apply1({ it }, o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
