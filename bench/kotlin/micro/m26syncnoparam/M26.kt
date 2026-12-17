package micro.m26

import kcheck.Check
import kotlin.coroutines.*

// synchronous resume without a value parameter (K1 verifier, KD10): the value reaches syncNoParam's caller only through
// SafeContinuation (CAS on RESULT on this path, delegate.resumeWith on the other), no parameter local can carry it
object G { var o: Any? = null }

suspend fun syncNoParam(): Any = suspendCoroutine { c -> c.resume(G.o!!) }

fun main() {
    val o1 = Any() // @o1:java.lang.Object
    G.o = o1
    (suspend { syncNoParam() }).startCoroutine(Continuation(EmptyCoroutineContext) { r -> Check.key("out", r.getOrNull()) })
}
