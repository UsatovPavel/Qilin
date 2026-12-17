package micro.m10
import kcheck.Check

import kotlinx.coroutines.*

suspend fun slow(x: Any): Any { delay(5); return x }

// async/await with a real suspension on a dispatcher thread
fun main() = runBlocking {
    val o1 = Any() // @o1:java.lang.Object
    val d = async(Dispatchers.Default) { slow(o1) }
    val r = d.await()
    Check.key("r", r)
}
