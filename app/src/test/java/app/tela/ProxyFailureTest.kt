package app.tela

import app.tela.core.adb.AdbSocketClient
import app.tela.core.adb.proxyFailureDetails
import app.tela.core.adb.unwrapProxyFailure
import dadb.AdbException
import dadb.AdbStreamOpenException
import dadb.Dadb
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.lang.reflect.UndeclaredThrowableException
import org.junit.Assert.*
import org.junit.Test

class ProxyFailureTest {
    interface NoDeclaredFailure {
        fun open()
    }

    @Test
    fun `declared ADB failure survives both proxy layers`() {
        val expected = AdbStreamOpenException("localabstract:pending", "not ready", null)
        val inner = Proxy.newProxyInstance(Dadb::class.java.classLoader, arrayOf(Dadb::class.java)) { _, _, _ ->
            throw expected
        } as Dadb
        val outer = Proxy.newProxyInstance(Dadb::class.java.classLoader, arrayOf(Dadb::class.java)) { _, method, arguments ->
            try {
                method.invoke(inner, *(arguments ?: emptyArray()))
            } catch (wrapper: InvocationTargetException) {
                throw wrapper.targetException
            }
        } as Dadb
        val actual = runCatching { outer.open("localabstract:pending") }.exceptionOrNull()
        assertSame(expected, actual)
        assertTrue(Dadb::class.java.getMethod("open", String::class.java).exceptionTypes.contains(AdbException::class.java))
    }

    @Test
    fun `missing declaration reproduces undeclared throwable and reveals its cause`() {
        val expected = AdbStreamOpenException("localabstract:pending", "not ready", null)
        val proxy = Proxy.newProxyInstance(NoDeclaredFailure::class.java.classLoader, arrayOf(NoDeclaredFailure::class.java)) { _, _, _ ->
            throw expected
        } as NoDeclaredFailure
        val actual = checkNotNull(runCatching { proxy.open() }.exceptionOrNull())
        assertTrue(actual is UndeclaredThrowableException)
        assertSame(expected, unwrapProxyFailure(actual))
    }

    @Test
    fun `technical details expand nested proxy and reflection wrappers`() {
        val expected = IOException("video socket not ready")
        val failure = UndeclaredThrowableException(InvocationTargetException(UndeclaredThrowableException(expected)))
        assertSame(expected, unwrapProxyFailure(failure))
        assertEquals("IOException: video socket not ready", proxyFailureDetails(failure))
    }

    @Test
    fun `ordinary operation context is not replaced with its deepest cause`() {
        val expected = IOException("preview failed", IOException("socket closed"))
        assertSame(expected, unwrapProxyFailure(expected))
        assertEquals("IOException: preview failed", proxyFailureDetails(expected))
        val empty = InvocationTargetException(null)
        assertSame(empty, unwrapProxyFailure(empty))
    }

    @Test
    fun `timeout proxy declares checked socket failures`() {
        val type = AdbSocketClient.IdleReadable::class.java
        assertTrue(type.getMethod("allowIdleReads").exceptionTypes.contains(Exception::class.java))
        assertTrue(type.getMethod("setReadTimeout", Int::class.javaPrimitiveType).exceptionTypes.contains(Exception::class.java))
    }
}
