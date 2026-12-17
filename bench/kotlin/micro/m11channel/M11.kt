package micro.m11
import kcheck.Check

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

fun main() = runBlocking {
    val ch = Channel<Any>()
    val o1 = Any() // @o1:java.lang.Object
    launch { ch.send(o1) }
    val r = ch.receive()
    Check.key("r", r)
}
