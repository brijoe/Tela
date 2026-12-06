package app.tela

import app.tela.feature.share.*
import org.junit.Assert.*
import org.junit.Test

class SharedFileQueueTest {
    private fun file(id: String) = SharedFileRequest(id, "content://documents/file/$id", "application/octet-stream")

    @Test fun `only granted content provider shaped URIs are accepted`() {
        for (uri in listOf("content://documents/file/123", "content://media/external/a%20b", "content://10@documents/file/a")) {
            assertTrue(uri, isSharedContentUri(uri))
        }
        for (uri in listOf("file:///sdcard/a.apk", "https://example.com/a.apk", "/data/data/app.tela/key", "content:opaque", "content:///missing", "content://app.tela/private", "content://app.tela.fileprovider/private", "content://documents/a\nb", "content://documents/a b")) {
            assertFalse(uri, isSharedContentUri(uri))
        }
    }

    @Test fun `single send uses an explicit stream or its single clip URI`() {
        val uri = file("a").uri
        assertEquals(uri, sharedFilePayload("android.intent.action.SEND", uri, null, 0).uri)
        assertEquals(uri, sharedFilePayload("android.intent.action.SEND", null, uri, 1).uri)
        assertEquals(ShareInputError.NO_FILE, sharedFilePayload("android.intent.action.SEND", null, null, 0).error)
        assertEquals(ShareInputError.UNSUPPORTED_URI, sharedFilePayload("android.intent.action.SEND", "file:///private", uri, 1).error)
    }

    @Test fun `multiple file payloads are rejected rather than silently dropping extras`() {
        assertEquals(ShareInputError.MULTIPLE_FILES, sharedFilePayload("android.intent.action.SEND_MULTIPLE", file("a").uri, null, 0).error)
        assertEquals(ShareInputError.MULTIPLE_FILES, sharedFilePayload("android.intent.action.SEND", file("a").uri, file("b").uri, 2).error)
    }

    @Test fun `APK detection is a hint and handles common provider mime variants`() {
        assertTrue(isSharedApk("App.APK", "application/octet-stream"))
        assertTrue(isSharedApk("download", "Application/Vnd.Android.Package-Archive; charset=utf-8"))
        assertFalse(isSharedApk("a.apk.txt", null))
        assertFalse(isSharedApk("photo.png", "image/png"))
    }

    @Test fun `incoming shares queue without changing the first pending operation`() {
        val queue = SharedFileQueue()
        queue.offer(file("a"))
        assertTrue(queue.stageUpload("a", "a.txt", "tv-a:1", "TV A"))
        val original = queue.state.upload
        queue.offer(file("b"))
        assertEquals("a", queue.state.current?.id)
        assertEquals(original, queue.state.upload)
        assertEquals(listOf("a", "b"), queue.state.items.map { it.id })
    }

    @Test fun `bounded inbox and repeated IDs never replace an existing share`() {
        val queue = SharedFileQueue(2)
        assertTrue(queue.offer(file("a")))
        assertFalse(queue.offer(file("a")))
        assertTrue(queue.offer(file("b")))
        assertFalse(queue.offer(file("c")))
        assertEquals(ShareInputError.QUEUE_FULL, queue.state.error)
        assertEquals(listOf("a", "b"), queue.state.items.map { it.id })
    }

    @Test fun `invalid URI reports an error without mutating the pending file`() {
        val queue = SharedFileQueue()
        queue.offer(file("a"))
        assertFalse(queue.offer(SharedFileRequest("bad", "file:///private", null)))
        assertEquals("a", queue.state.current?.id)
        assertEquals(ShareInputError.UNSUPPORTED_URI, queue.state.error)
        queue.clearError()
        assertNull(queue.state.error)
        assertEquals("a", queue.state.current?.id)
    }

    @Test fun `only the current explicit file can be staged or discarded`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.offer(file("b"))
        assertFalse(queue.stageUpload("b", "b.txt", "tv-b:1", "TV B"))
        assertFalse(queue.consume("b"))
        assertFalse(queue.stageUpload("a", "", "tv-a:1", "TV A"))
        assertFalse(queue.stageUpload("a", "a.txt", "", "TV A"))
        assertTrue(queue.consume("a"))
        assertEquals("b", queue.state.current?.id)
    }

    @Test fun `upload approval binds source target and a one-shot attempt token while running`() {
        val queue = SharedFileQueue()
        queue.offer(file("a"))
        assertTrue(queue.stageUpload("a", "a.txt", "tv-a:1", "TV A"))
        assertNull(queue.state.upload?.attemptToken)
        assertNull(queue.beginUpload("other"))
        val token = checkNotNull(queue.beginUpload("a"))
        assertTrue(token > 0)
        assertEquals(token, queue.state.upload?.attemptToken)
        assertNull(queue.beginUpload("a"))
        assertFalse(queue.consume("a"))
        assertFalse(queue.stageUpload("a", "a.txt", "tv-b:1", "TV B"))
        queue.clearUpload("a")
        assertEquals("tv-a:1", queue.state.upload?.targetKey)
        assertTrue(queue.state.upload?.inProgress == true)
        assertEquals(token, queue.state.upload?.attemptToken)
    }

    @Test fun `completion cannot consume a file before explicit upload approval`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.stageUpload("a", "a.txt", "tv-a:1", "TV A")
        queue.finishUpload("a", 1L, true)
        assertEquals("a", queue.state.current?.id)
        assertFalse(queue.state.upload?.inProgress == true)
        assertNull(queue.state.upload?.attemptToken)
    }

    @Test fun `failure keeps source and target but requires a new token before retry`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.stageUpload("a", "a.txt", "tv-a:1", "TV A")
        val first = checkNotNull(queue.beginUpload("a"))
        queue.finishUpload("a", first, false)
        assertEquals(file("a"), queue.state.current)
        assertEquals("tv-a:1", queue.state.upload?.targetKey)
        assertFalse(queue.state.upload?.inProgress == true)
        assertNull(queue.state.upload?.attemptToken)
        val second = checkNotNull(queue.beginUpload("a"))
        assertTrue(second > first)
    }

    @Test fun `successful upload consumes only its source and does not approve the next file`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.offer(file("b"))
        queue.stageUpload("a", "a.txt", "tv-a:1", "TV A")
        val token = checkNotNull(queue.beginUpload("a"))
        queue.finishUpload("a", token, true)
        assertEquals("b", queue.state.current?.id)
        assertNull(queue.state.upload)
        assertNull(queue.beginUpload("b"))
        queue.finishUpload("a", token, true)
        assertEquals("b", queue.state.current?.id)
    }

    @Test fun `late callbacks from another request cannot clear or approve the new target`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.consume("a"); queue.offer(file("b"))
        queue.stageUpload("b", "b.txt", "tv-b:2", "TV B")
        queue.finishUpload("a", 1L, true); queue.clearUpload("a")
        assertEquals("b", queue.state.current?.id)
        assertEquals("tv-b:2", queue.state.upload?.targetKey)
        assertNull(queue.beginUpload("a"))
        queue.clearUpload("b")
        assertNull(queue.state.upload)
    }

    @Test fun `late success of the same request cannot consume its newer retry`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.stageUpload("a", "a.txt", "tv-a:1", "TV A")
        val first = checkNotNull(queue.beginUpload("a"))
        queue.finishUpload("a", first, false)
        val second = checkNotNull(queue.beginUpload("a"))
        val runningRetry = queue.state
        queue.finishUpload("a", first, true)
        assertEquals(runningRetry, queue.state)
        assertEquals(file("a"), queue.state.current)
        assertEquals(second, queue.state.upload?.attemptToken)
        queue.finishUpload("a", second, true)
        assertNull(queue.state.current)
    }

    @Test fun `late failure or cancellation cannot unlock the same requests newer retry`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.stageUpload("a", "a.txt", "tv-a:1", "TV A")
        val first = checkNotNull(queue.beginUpload("a"))
        queue.finishUpload("a", first, false)
        val second = checkNotNull(queue.beginUpload("a"))
        val runningRetry = queue.state
        repeat(2) { queue.finishUpload("a", first, false) }
        assertEquals(runningRetry, queue.state)
        assertNull(queue.beginUpload("a"))
        assertFalse(queue.consume("a"))
        queue.clearUpload("a")
        assertEquals(runningRetry, queue.state)
        assertTrue(queue.state.upload?.inProgress == true)
        assertEquals(second, queue.state.upload?.attemptToken)
    }

    @Test fun `restaging the same source for another explicit target invalidates old callbacks`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.stageUpload("a", "a.txt", "tv-a:1", "TV A")
        val first = checkNotNull(queue.beginUpload("a"))
        queue.finishUpload("a", first, false)
        assertTrue(queue.stageUpload("a", "renamed.txt", "tv-b:2", "TV B"))
        val second = checkNotNull(queue.beginUpload("a"))
        assertTrue(second > first)
        val newTarget = queue.state
        queue.finishUpload("a", first, true)
        queue.finishUpload("a", first, false)
        assertEquals(newTarget, queue.state)
        assertEquals(file("a"), queue.state.current)
        assertEquals(file("a").uri, queue.state.upload?.uri)
        assertEquals("renamed.txt", queue.state.upload?.name)
        assertEquals("tv-b:2", queue.state.upload?.targetKey)
        assertEquals("TV B", queue.state.upload?.targetName)
    }

    @Test fun `tokens remain unique when an already consumed request ID is reused`() {
        val queue = SharedFileQueue()
        queue.offer(file("a")); queue.stageUpload("a", "a.txt", "tv-a:1", "TV A")
        val first = checkNotNull(queue.beginUpload("a"))
        queue.finishUpload("a", first, true)
        val replacement = SharedFileRequest("a", "content://documents/file/new-a", "text/plain")
        assertTrue(queue.offer(replacement))
        assertTrue(queue.stageUpload("a", "new-a.txt", "tv-c:3", "TV C"))
        val second = checkNotNull(queue.beginUpload("a"))
        val active = queue.state
        queue.finishUpload("a", first, true)
        queue.finishUpload("a", first, false)
        assertEquals(active, queue.state)
        assertEquals(replacement, queue.state.current)
        assertTrue(second > first)
    }
}
