package micro.m27

import kcheck.Check
import kotlin.coroutines.*

// K1 verifier, round 2: the resumed value is never held in a local of the suspend function's frame (resume happens in a separate
// function), so no reused local (KD10) can carry it to the result; it reaches the caller only through SafeContinuation
object G { var o: Any? = null }

fun resumer(c: Continuation<Any>) { c.resume(G.o!!) }

suspend fun syncNoValue(): Any = suspendCoroutine { c -> resumer(c) }

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    G.o = o1
    (suspend { syncNoValue() }).startCoroutine(Continuation(EmptyCoroutineContext) { r -> Check.key("out", r.getOrNull()) })
}
