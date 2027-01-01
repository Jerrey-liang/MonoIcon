package com.jerrey.monoicon.hook

import android.app.job.JobParameters
import android.app.job.JobService
import android.app.job.JobWorkItem
import android.content.Context
import android.content.Intent
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class HyperOs4ThemeJob : JobService() {
    private var running: AtomicBoolean? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val active = AtomicBoolean(true)
        running = active
        warmups.interrupt()
        logd(TAG) { "Job start id=${params.jobId}" }
        executor.execute {
            try {
                while (active.get()) {
                    val batch = mutableListOf<JobWorkItem>()
                    while (active.get() && batch.size < 128) batch.add(params.dequeueWork() ?: break)
                    if (batch.isEmpty() || !active.get()) break
                    logd(TAG) { "Dequeued items=${batch.size} deliveries=${batch.map { it.deliveryCount }}" }
                    val intents = batch.mapNotNull { it.intent }
                    val done = modes.runBatch(active::get) { current ->
                        HyperOs4ThemeSync.run(applicationContext, intents, current)
                    }
                    if (!active.get()) break
                    if (!done) {
                        HyperOs4ThemeSync.markForReconcile(applicationContext)
                        val delivery = batch.minOf { it.deliveryCount }
                        if (delivery < MAX_DELIVERIES) {
                            logd(TAG) { "Theme sync batch incomplete after delivery $delivery. JobScheduler will retry." }
                            jobFinished(params, true)
                            break
                        }
                        logw(TAG, "Theme sync batch reached its delivery limit. The next sync will reconcile all launcher apps.")
                    }
                    batch.forEach { params.completeWork(it) }
                    logd(TAG) { "Acknowledged items=${batch.size} complete=$done" }
                }
            } catch (e: Exception) {
                if (active.get()) {
                    try {
                        HyperOs4ThemeSync.reportDeliveryFailure(applicationContext, e)
                    } finally {
                        jobFinished(params, true)
                    }
                } else logw(TAG, "Theme sync job stopped during delivery", e)
            } finally {
                logd(TAG) { "Job drained id=${params.jobId} stopped=${!active.get()}" }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.set(false)
        logd(TAG) { "Job stopped id=${params.jobId} reason=${params.stopReason} retry=true" }
        return true
    }

    companion object {
        private const val TAG = "MonoIcon.Theme"
        private const val MAX_DELIVERIES = 3
        private val executor = Executors.newSingleThreadScheduledExecutor { Thread(it, "MonoIcon-ThemeArchive") }
        private val modes = ThemeModeQueue(executor)
        private val warmups = ThemePrewarmQueue({ modes.waiting }) { task ->
            executor.schedule(task, 3, TimeUnit.SECONDS)
        }

        /** Restore archive state off the UI thread, before either delivery path can run. */
        internal fun initialize(app: Context) {
            executor.execute {
                runCatching { HyperOs4ThemeSync.init(app) }
                    .onFailure { logw(TAG, "Could not initialize theme synchronization", it) }
            }
        }

        /** Allow archive notifications to settle. Never block a switch behind a speculative scan. */
        internal fun prewarm(task: (stillIdle: () -> Boolean) -> Unit) {
            warmups.submit { stillIdle ->
                try {
                    task(stillIdle)
                } catch (failure: Exception) {
                    logw(TAG, "Could not pre-render the other display mode", failure)
                }
            }
        }

        /** Keep bound-service work and JobScheduler deliveries on the same transaction queue. */
        internal fun syncMode(context: Context, finished: () -> Unit) {
            warmups.interrupt()
            modes.submit {
                try {
                    val done = HyperOs4ThemeSync.run(context, listOf(Intent(HyperOs4ModeBridge.MODE))) { true }
                    if (!done) HyperOs4ThemeSync.enqueue(context, HyperOs4ModeBridge.MODE)
                } catch (failure: Exception) {
                    HyperOs4ThemeSync.reportDeliveryFailure(context, failure)
                    HyperOs4ThemeSync.enqueue(context, HyperOs4ModeBridge.MODE)
                } finally {
                    finished()
                }
            }
        }
    }
}

/** A late archive notification may interrupt a cache fill. Resume once after it settles.
 * A newer palette always replaces both the original fill and any pending retry. */
internal class ThemePrewarmQueue(
    private val urgent: () -> Boolean,
    private val defer: (Runnable) -> Unit,
) {
    private val work = AtomicLong()
    private val latest = AtomicLong()

    fun interrupt() {
        work.incrementAndGet()
    }

    fun submit(task: (stillIdle: () -> Boolean) -> Unit) {
        val token = latest.incrementAndGet()
        fun attempt(canRetry: Boolean) {
            defer(Runnable {
                val revision = work.get()
                fun idle() = latest.get() == token && work.get() == revision && !urgent()
                if (idle()) task(::idle)
                if (canRetry && latest.get() == token && !idle()) attempt(false)
            })
        }
        attempt(true)
    }
}

/**
 * Both callers share a single archive worker. A display change can interrupt a scan between
 * icons, but never in the middle of a Root transaction. Keep the exact dequeued JobWorkItems
 * until their own work succeeds, even if the display mode was handled in the meantime.
 */
internal class ThemeModeQueue(private val worker: Executor) {
    private val urgent = ConcurrentLinkedQueue<() -> Unit>()
    val waiting get() = urgent.isNotEmpty()

    fun submit(action: () -> Unit) {
        urgent.add(action)
        worker.execute(::drain)
    }

    private fun drain() {
        while (true) (urgent.poll() ?: return).invoke()
    }

    fun runBatch(active: () -> Boolean, batch: (current: () -> Boolean) -> Boolean): Boolean {
        while (active()) {
            drain()
            if (!active()) return false
            val done = batch { active() && !waiting }
            if (done || !waiting) return done
        }
        return false
    }
}
