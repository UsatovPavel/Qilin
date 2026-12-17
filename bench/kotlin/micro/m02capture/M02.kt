package micro.m02
import kcheck.Check

// lambdas capturing a val and a var (kotlin.jvm.internal.Ref$ObjectRef)
fun call0(f: () -> Any): Any = f()

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    var v: Any = Any() // @o2:java.lang.Object
    val a = call0 { o1 }
    val b = call0 { v }
    Check.key("a", a)
    Check.key("b", b)
}
