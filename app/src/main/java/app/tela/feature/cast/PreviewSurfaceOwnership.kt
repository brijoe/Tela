package app.tela.feature.cast

internal enum class SurfaceAttachment { IGNORED, SAME, CHANGED }

internal data class PreviewBufferProbe(val surfaceRevision: Long, val captureGeneration: Long) {
    fun isCurrent(revision: Long, generation: Long): Boolean =
        surfaceRevision == revision && captureGeneration == generation
}

/** Main-thread ownership only. It never retains a transport or Android View. */
internal class PreviewSurfaceOwnership<S : Any> {
    private var sequence = 0L
    private var latestOwner = 0L
    private val releasedOwners = mutableSetOf<Long>()
    private var closed = false
    private var width = 0
    private var height = 0
    private var recoveredRevision = -1L
    private var resizeRevision = -1L
    var revision: Long = 0L
        private set
    var surface: S? = null
        private set
    val renderer: Long get() = latestOwner

    fun newRenderer(): Long = ++sequence

    fun attach(owner: Long, candidate: S): SurfaceAttachment {
        if (closed || owner <= 0 || owner > sequence || owner < latestOwner || owner in releasedOwners) {
            return SurfaceAttachment.IGNORED
        }
        if (owner == latestOwner && surface === candidate) return SurfaceAttachment.SAME
        latestOwner = owner
        releasedOwners.removeAll { it < latestOwner }
        surface = candidate
        width = 0
        height = 0
        revision++
        return SurfaceAttachment.CHANGED
    }

    fun owns(owner: Long, candidate: S): Boolean =
        !closed && owner == latestOwner && owner !in releasedOwners && surface === candidate

    fun resized(owner: Long, candidate: S, width: Int, height: Int): Long? {
        if (!owns(owner, candidate) || width <= 0 || height <= 0 || (this.width == width && this.height == height)) return null
        this.width = width
        this.height = height
        resizeRevision = ++revision
        return resizeRevision
    }

    /** Only a proven empty buffer for the current resize may request one fallback. */
    fun claimEmptyBufferRecovery(owner: Long, candidate: S, expectedRevision: Long): Boolean {
        if (!owns(owner, candidate) || revision != expectedRevision || resizeRevision != expectedRevision || recoveredRevision == revision) return false
        recoveredRevision = revision
        return true
    }

    fun detach(owner: Long, candidate: S): Boolean {
        if (!owns(owner, candidate)) return false
        surface = null
        revision++
        return true
    }

    fun release(owner: Long): Boolean {
        if (closed || owner <= 0 || owner > sequence || owner in releasedOwners) return false
        releasedOwners += owner
        releasedOwners.removeAll { it < latestOwner }
        if (owner != latestOwner) return false
        surface = null
        revision++
        return true
    }

    fun close() {
        closed = true
        surface = null
        revision++
        releasedOwners.clear()
    }
}
