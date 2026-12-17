package k3.s01
import kcheck.Check

import kotlin.coroutines.*

// H2 sync: a suspend function without a suspension point, called from two sites of one coroutine
suspend fun id(x: Any): Any = x

suspend fun body() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val r1 = id(o1)
    val r2 = id(o2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}

fun main() {
    (suspend { body() }).startCoroutine(Continuation(EmptyCoroutineContext) { })
}
