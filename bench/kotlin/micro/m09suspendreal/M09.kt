package micro.m09
import kcheck.Check

import kotlin.coroutines.*

// a real suspension: the continuation is saved and resumed later with a value (createCoroutine + resume)
var saved: Continuation<Any>? = null

suspend fun waitValue(): Any = suspendCoroutine { c -> saved = c }

suspend fun relay(): Any { val v = waitValue(); Check.key("v", v); return v }

fun main() {
    val start = (suspend { relay() }).createCoroutine(Continuation(EmptyCoroutineContext) { r -> Check.key("out", r.getOrNull()) })
    start.resume(Unit)
    val o1 = Any() // @o1:java.lang.Object
    saved!!.resume(o1)
}
