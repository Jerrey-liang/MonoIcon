package com.jerrey.monoicon.hook

import android.app.job.JobParameters
import android.app.job.JobService
import android.app.job.JobWorkItem
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class HyperOs4ThemeJob : JobService() {
    private var running: AtomicBoolean? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val active = AtomicBoolean(true)
        running = active
        logd(TAG) { "Job start id=${params.jobId}" }
        executor.execute {
            try {
                while (active.get()) {
                    val batch = mutableListOf<JobWorkItem>()
                    while (active.get() && batch.size < 128) batch.add(params.dequeueWork() ?: break)
                    if (batch.isEmpty() || !active.get()) break
                    logd(TAG) { "Dequeued items=${batch.size} deliveries=${batch.map { it.deliveryCount }}" }
                    val done = HyperOs4ThemeSync.run(applicationContext, batch.mapNotNull { it.intent }, active::get)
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
        private val executor = Executors.newSingleThreadExecutor { Thread(it, "MonoIcon-ThemeArchive") }
    }
}
