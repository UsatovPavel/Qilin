package k3.s03
import kcheck.Check

import kotlin.coroutines.*

// H2 sync: suspendCoroutine resumed synchronously inside the block (the value goes through SafeContinuation)
suspend fun give(x: Any): Any = suspendCoroutine { c -> c.resume(x) }

suspend fun body() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = give(o1)
    val r2 = give(o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}

fun main() {
    (suspend { body() }).startCoroutine(Continuation(EmptyCoroutineContext) { })
}
