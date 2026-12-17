package k3.s04
import kcheck.Check

import kotlinx.coroutines.*

// H2 real suspension: delay before returning the argument (the argument is kept in the continuation across the suspension)
suspend fun later(x: Any): Any { delay(1); return x }

fun main() = runBlocking {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = later(o1)
    val r2 = later(o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}
