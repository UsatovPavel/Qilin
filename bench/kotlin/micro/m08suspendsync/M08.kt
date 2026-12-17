package micro.m08
import kcheck.Check

import kotlin.coroutines.*

// synchronous resume with a value: the value reaches the caller through SafeContinuation.RESULT (CAS)
suspend fun syncValue(o: Any): Any = suspendCoroutine { c -> c.resume(o) }

suspend fun twice(a: Any): Any { val x = syncValue(a); return x }

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    (suspend { twice(o1) }).startCoroutine(Continuation(EmptyCoroutineContext) { r -> Check.key("out", r.getOrNull()) })
}
