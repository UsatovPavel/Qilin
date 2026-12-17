package micro.m12
import kcheck.Check

import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val o1 = Any() // @o1:java.lang.Object
    flow { emit(o1) }.map { it }.collect { Check.key("got", it) }
}
