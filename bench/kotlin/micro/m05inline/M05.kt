package micro.m05
import kcheck.Check

// inline higher-order function: body and lambda copied into each call site (H3 positive)
inline fun inl(f: (Any) -> Any, x: Any): Any = f(x)

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = inl({ it }, o1)
    val r2 = inl({ it }, o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
