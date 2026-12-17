package micro.m04
import kcheck.Check

fun interface Op { fun ap(x: Any): Any }

fun run(op: Op, x: Any): Any = op.ap(x)

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = run({ it }, o1)
    val r2 = run({ it }, o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
