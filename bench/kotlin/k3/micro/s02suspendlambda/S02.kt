package k3.s02
import kcheck.Check

import kotlin.coroutines.*

// H2 sync: suspend lambdas passed to a suspend higher-order function (SuspendLambda create/invoke)
suspend fun call(block: suspend () -> Any): Any = block()

suspend fun body() {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val f1: suspend () -> Any = { o1 }
    val f2: suspend () -> Any = { o2 }
    val r1 = call(f1)
    val r2 = call(f2)
    Check.key("r1", r1)
    Check.key("r2", r2)
}

fun main() {
    (suspend { body() }).startCoroutine(Continuation(EmptyCoroutineContext) { })
}
