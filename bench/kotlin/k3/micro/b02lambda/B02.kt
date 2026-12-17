package k3.b02
import kcheck.Check

// H2 pair of s02suspendlambda: ordinary lambdas and an ordinary higher-order function
fun call(block: () -> Any): Any = block()

fun body() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val f1: () -> Any = { o1 }
    val f2: () -> Any = { o2 }
    val r1 = call(f1)
    val r2 = call(f2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}

fun main() {
    body()
}
