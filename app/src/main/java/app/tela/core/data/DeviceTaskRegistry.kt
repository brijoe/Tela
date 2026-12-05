package app.tela.core.data

import app.tela.core.adb.TvBinding
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class DeviceTaskStatus { RUNNING, SUCCEEDED, FAILED, CANCELLED }
internal data class DeviceTask(
    val id: String,
    val binding: TvBinding,
    val label: String,
    val bytes: Long = 0,
    val total: Long? = null,
    val status: DeviceTaskStatus = DeviceTaskStatus.RUNNING,
    val error: String? = null,
)
internal class DeviceBusyException(message: String = "Current TV has unfinished tasks") : IllegalStateException(message)
internal class TaskProgress(private val report: (Long, Long?) -> Unit) {
    fun update(bytes: Long, total: Long? = null) { report(bytes, total) }
}

internal class DeviceTaskRegistry(private val isCurrent: (TvBinding) -> Boolean) {
    private enum class Mode { OPEN, SWITCHING, DRAINING }

    private class RunningTask(val binding: TvBinding, val job: Job) {
        // A scope Job may finish before run() publishes its terminal status and removes
        // its registry entry. Draining waits for this stronger completion boundary.
        val finished = CompletableDeferred<Unit>()
    }

    private class TaskContext(val owner: DeviceTaskRegistry) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<TaskContext>
    }

    private val gate = Mutex()
    private var mode = Mode.OPEN
    private val jobs = ConcurrentHashMap<String, RunningTask>()
    private val _tasks = MutableStateFlow<List<DeviceTask>>(emptyList())
    val tasks = _tasks.asStateFlow()

    suspend fun <T> run(binding: TvBinding, label: String, block: suspend (TaskProgress) -> T): T {
        val id = UUID.randomUUID().toString()
        var registered: RunningTask? = null
        var status = DeviceTaskStatus.SUCCEEDED
        var detail: String? = null
        try {
            // Never register the caller's Job: cancelling this task must not cancel
            // the calling scope, sibling transfers, or the whole ViewModel scope.
            return coroutineScope {
                val task = RunningTask(binding, checkNotNull(currentCoroutineContext()[Job]))
                gate.withLock {
                    if (mode != Mode.OPEN) throw DeviceBusyException("TV tasks are being stopped or the selected TV is changing")
                    check(isCurrent(binding)) { "Selected TV changed; operation cancelled" }
                    if (jobs.values.any { it.binding.key != binding.key }) throw DeviceBusyException()
                    jobs[id] = task
                    registered = task
                    _tasks.update { old ->
                        old.filter { it.status == DeviceTaskStatus.RUNNING } +
                            old.filter { it.status != DeviceTaskStatus.RUNNING }.takeLast(19) +
                            DeviceTask(id, binding, label)
                    }
                }
                withContext(TaskContext(this@DeviceTaskRegistry)) {
                    val result = block(TaskProgress { bytes, total ->
                        _tasks.update { tasks ->
                            tasks.map {
                                if (it.id == id && it.status == DeviceTaskStatus.RUNNING) {
                                    it.copy(bytes = bytes.coerceAtLeast(0), total = total)
                                } else it
                            }
                        }
                    })
                    currentCoroutineContext().ensureActive()
                    result
                }
            }
        } catch (cancelled: CancellationException) {
            status = DeviceTaskStatus.CANCELLED
            throw cancelled
        } catch (failure: Throwable) {
            status = DeviceTaskStatus.FAILED
            detail = failure.message ?: failure.javaClass.simpleName
            throw failure
        } finally {
            registered?.let { task ->
                // This runs after coroutineScope and all of its child cleanup have
                // finished, including NonCancellable cleanup in the task block.
                withContext(NonCancellable) {
                    gate.withLock {
                        _tasks.update { tasks ->
                            tasks.map { if (it.id == id) it.copy(status = status, error = detail) else it }
                        }
                        jobs.remove(id, task)
                        task.finished.complete(Unit)
                    }
                }
            }
        }
    }

    suspend fun <T> switching(block: suspend () -> T): T {
        gate.withLock {
            if (mode != Mode.OPEN || jobs.isNotEmpty()) throw DeviceBusyException()
            mode = Mode.SWITCHING
        }
        try { return block() }
        finally { withContext(NonCancellable) { gate.withLock { mode = Mode.OPEN } } }
    }

    fun cancel(id: String) { jobs[id]?.job?.cancel() }

    suspend fun cancelAndAwait() { cancelThen { Unit } }

    suspend fun <T> cancelAndSwitch(block: suspend () -> T): T = cancelThen(block)

    private suspend fun <T> cancelThen(block: suspend () -> T): T {
        check(currentCoroutineContext()[TaskContext]?.owner !== this) {
            "A TV task cannot stop and await itself; request cancellation from outside the task"
        }
        val pending = gate.withLock {
            if (mode != Mode.OPEN) throw DeviceBusyException("TV tasks are already being stopped or the selected TV is changing")
            mode = Mode.DRAINING
            jobs.values.toList()
        }
        try {
            // Even if the caller is cancelled, do not reopen admission while cancelled
            // transfers are still rolling back temporary files or closing connections.
            withContext(NonCancellable) {
                pending.forEach { it.job.cancel() }
                pending.forEach { it.finished.await() }
            }
            currentCoroutineContext().ensureActive()
            gate.withLock { mode = Mode.SWITCHING }
            return block()
        } finally {
            withContext(NonCancellable) { gate.withLock { mode = Mode.OPEN } }
        }
    }
}
