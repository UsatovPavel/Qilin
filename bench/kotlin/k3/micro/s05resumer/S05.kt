package k3.s05
import kcheck.Check

import kotlin.coroutines.*

// H2 real suspension: two coroutines save their continuations, main resumes them with o1 and o2
// (the value is never in the frame of the suspend function before the resumption, as in m27resumer)
class Slot { var c: Continuation<Any>? = null }

suspend fun waitValue(s: Slot): Any = suspendCoroutine { c -> s.c = c }

fun main() {
    val s1 = Slot()
    val s2 = Slot()
    (suspend { val r1 = waitValue(s1); Check.key("r1", r1) }).startCoroutine(Continuation(EmptyCoroutineContext) { })
    (suspend { val r2 = waitValue(s2); Check.key("r2", r2) }).startCoroutine(Continuation(EmptyCoroutineContext) { })
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    s1.c!!.resume(o1)
    s2.c!!.resume(o2)
}
