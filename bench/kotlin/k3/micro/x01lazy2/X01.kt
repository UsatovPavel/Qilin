package k3.x01
import kcheck.Check

// D3.5 example (lazy funnel), the shape of R1 markdown: several classes, each with its own `by lazy { ScanIndex(...) }`
class Box(val tag: Int)

class A { val idx: Any by lazy { Box(1) } } // @a:k3.x01.Box
class B { val idx: Any by lazy { Box(2) } } // @b:k3.x01.Box

fun main() {
    val i1 = A().idx
    val i2 = B().idx
    Check.key("i1", i1)
    Check.key("i2", i2)
}
