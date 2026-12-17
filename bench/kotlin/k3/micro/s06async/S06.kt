package k3.s06
import kcheck.Check

import kotlinx.coroutines.*

// H2 real suspension: async on a dispatcher thread, await in runBlocking
fun main() = runBlocking {
    val o1 = Any() // @o1:java.lang.Object
    val o2 = Any() // @o2:java.lang.Object
    val d1 = async(Dispatchers.Default) { o1 }
    val d2 = async(Dispatchers.Default) { o2 }
    val r1 = d1.await()
    val r2 = d2.await()
    Check.key("r1", r1)
    Check.key("r2", r2)
}
