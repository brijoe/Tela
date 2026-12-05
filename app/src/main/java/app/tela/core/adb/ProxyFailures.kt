package app.tela.core.adb

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.UndeclaredThrowableException
import java.util.Collections
import java.util.IdentityHashMap

/** Remove reflection wrappers while retaining the meaningful operation failure. */
internal fun unwrapProxyFailure(failure: Throwable): Throwable {
    var current = failure
    val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    while (seen.add(current)) {
        val nested = when (current) {
            is InvocationTargetException -> current.targetException
            is UndeclaredThrowableException -> current.undeclaredThrowable
            else -> return current
        }
        if (nested == null || nested in seen) return current
        current = nested
    }
    return current
}

internal fun proxyFailureDetails(failure: Throwable): String {
    val actual = unwrapProxyFailure(failure)
    val detail = actual.message?.takeIf { it.isNotBlank() }
    return actual.javaClass.simpleName + if (detail == null) "" else ": $detail"
}
