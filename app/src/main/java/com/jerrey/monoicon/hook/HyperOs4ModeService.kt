package com.jerrey.monoicon.hook

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.provider.Settings
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.NightModeWatch
import com.jerrey.monoicon.theme.nightMode
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A late cold start must not undo a more recent switch, or pin an old mode forever. */
internal class DisplayModeTarget {
    private var latest = -1L
    private var pending: Boolean? = null

    // Restore only the ordering boundary. A restarted worker should read the current
    // configuration, never treat an earlier process's override as a fresh observation.
    @Synchronized
    fun restore(savedAt: Long, savedBoot: Int, boot: Int, now: Long) {
        if (boot >= 0 && savedBoot == boot && savedAt > latest && savedAt <= now && now - savedAt < VALID_MS) {
            latest = savedAt
        }
    }

    @Synchronized
    fun accept(dark: Boolean, observedAt: Long, now: Long): Boolean {
        if (observedAt <= latest || observedAt > now || now - observedAt >= VALID_MS) return false
        latest = observedAt
        pending = dark
        return true
    }

    @Synchronized
    fun resolve(local: Boolean?, now: Long): Boolean? {
        if (pending == local || now - latest >= VALID_MS || local != null && now - latest >= SETTLE_MS) pending = null
        return pending ?: local
    }

    @Synchronized
    fun needsCorrection(observedAt: Long, dark: Boolean, local: Boolean?, now: Long): Boolean =
        latest == observedAt && local != null && dark != local && now - latest >= SETTLE_MS

    companion object {
        // Only bridge initial configuration lag. Leave time for a correction within the switch window.
        const val SETTLE_MS = 5_000L
        private const val VALID_MS = 30_000L
    }
}

/** Owned by the delivery executor, including completions posted back from the archive queue. */
internal class DisplayModeDeliveries {
    private class Flight(val dark: Boolean)
    private var running: Flight? = null
    private val replies = mutableListOf<() -> Unit>()

    fun submit(dark: Boolean, accepted: Boolean, reply: (() -> Unit)?, start: (() -> Unit) -> Unit) {
        if (!accepted && running == null) {
            reply?.invoke()
            return
        }
        // A foreground broadcast can win the race to a cold process. Keep the later
        // binding alive until its work (or the newer switch that replaced it) completes.
        if (reply != null) replies += reply
        if (!accepted || running?.dark == dark) return
        val flight = Flight(dark)
        running = flight
        fun finish() {
            if (running !== flight) return
            running = null
            val completed = replies.toList()
            replies.clear()
            completed.forEach { it() }
        }
        try {
            start(::finish)
        } catch (failure: Exception) {
            finish()
            throw failure
        }
    }
}

/**
 * SystemUI binds for just the duration of the switch. This starts a cold worker and
 * keeps it eligible to run without opening an activity or waiting for a job quota.
 * Only the existing privileged system senders can bind or deliver the fallback.
 */
internal object HyperOs4ModeBridge {
    const val MODE = "display-mode"
    const val REPLY = "mode-result"
    private const val OBSERVED_AT = "mode-observed-at"
    private const val UI_MODE = "mode-ui"
    private const val TAG = "MonoIcon.Mode"
    private const val MODULE = "com.jerrey.monoicon"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val delivery by lazy {
        Executors.newSingleThreadScheduledExecutor { Thread(it, "MonoIcon-ModeDelivery") }
    }
    private val deliveries = DisplayModeDeliveries()
    val target = DisplayModeTarget()
    private var boot: Int? = null
    private var latestRequest = -1L

    // Disk and Settings provider access stay off both Android main threads. Polls
    // do not reach here. Only a fresh observation advances the per-boot boundary.
    private fun accept(app: Context, dark: Boolean, observedAt: Long): Boolean {
        val prefs = app.getSharedPreferences("hyperos4-mode", Context.MODE_PRIVATE)
        val currentBoot = boot ?: runCatching {
            Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1).also {
            boot = it
            target.restore(prefs.getLong(OBSERVED_AT, -1L), prefs.getInt("boot", -1), it, SystemClock.elapsedRealtime())
        }
        if (!target.accept(dark, observedAt, SystemClock.elapsedRealtime())) return false
        if (currentBoot >= 0) runCatching {
            check(prefs.edit().putInt("boot", currentBoot).putLong(OBSERVED_AT, observedAt).commit())
        }.onFailure { logw(TAG, "Could not persist the latest mode observation", it) }
        return true
    }

    private fun submit(app: Context, dark: Boolean, accepted: Boolean, reply: (() -> Unit)?) {
        deliveries.submit(dark, accepted, reply) { complete ->
            HyperOs4ThemeJob.syncMode(app) { delivery.execute { complete() } }
        }
    }

    fun receive(context: Context, intent: Intent, finished: () -> Unit) =
        dispatch(context, intent, broadcastDone = null, finished = finished)

    fun receiveBroadcast(context: Context, intent: Intent, handedOff: () -> Unit) =
        dispatch(context, intent, broadcastDone = handedOff, finished = null)

    private fun dispatch(context: Context, intent: Intent, broadcastDone: (() -> Unit)?, finished: (() -> Unit)?) {
        val app = context.applicationContext ?: context
        val dark = nightMode(intent.getIntExtra(UI_MODE, 0))
        val observedAt = intent.getLongExtra(OBSERVED_AT, -1)
        if (dark == null) {
            finished?.invoke()
            broadcastDone?.invoke()
            return
        }
        delivery.execute {
            try {
                val accepted = runCatching { accept(app, dark, observedAt) }.getOrElse {
                    logw(TAG, "Mode checkpoint unavailable", it)
                    target.accept(dark, observedAt, SystemClock.elapsedRealtime())
                }
                submit(app, dark, accepted, finished)
                if (accepted) {
                    // If no callback followed a stale signal, actively reconcile once
                    // after the local resources have had time to catch up.
                    delivery.schedule({
                        val local = nightMode(NightModeWatch.current(app))
                        if (target.needsCorrection(observedAt, dark, local, SystemClock.elapsedRealtime())) {
                            submit(app, !dark, accepted = true, reply = null)
                        }
                    }, DisplayModeTarget.SETTLE_MS, TimeUnit.MILLISECONDS)
                }
                // A broadcast has no bound client to keep this process alive. A
                // redelivery after process death resolves the current system mode.
                if (broadcastDone != null) HyperOs4ThemeSync.enqueue(app, MODE)
            } catch (failure: Exception) {
                logw(TAG, "Could not dispatch mode switch", failure)
                HyperOs4ThemeSync.enqueue(app, MODE)
            } finally {
                broadcastDone?.invoke()
            }
        }
    }

    private fun signal(uiMode: Int, now: Long) =
        Intent(MODE).putExtra(UI_MODE, uiMode).putExtra(OBSERVED_AT, now)

    fun broadcast(context: Context, uiMode: Int, now: Long = SystemClock.elapsedRealtime()) {
        runCatching {
            context.sendBroadcast(signal(uiMode, now)
                .setComponent(ComponentName(MODULE, HyperOs4RefreshReceiver::class.java.name))
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES))
        }.onFailure { logw(TAG, "Could not deliver display mode", it) }
    }

    fun send(context: Context, uiMode: Int) {
        val now = SystemClock.elapsedRealtime()
        latestRequest = now
        // Distinct identifiers give rapid successive switches separate onBind calls.
        val request = signal(uiMode, now).setIdentifier(now.toString())
            .setComponent(ComponentName(MODULE, HyperOs4ModeService::class.java.name))
        val connection = object : ServiceConnection {
            private var complete = false
            private val timeout = Runnable { finish(retry = true) }
            private val reply = object : ResultReceiver(main) {
                override fun onReceiveResult(resultCode: Int, resultData: android.os.Bundle?) = finish(retry = false)
            }

            fun start() {
                val bound = runCatching {
                    context.bindService(request.putExtra(REPLY, reply), this, Context.BIND_AUTO_CREATE)
                }.onFailure { logw(TAG, "Mode service unavailable", it) }.getOrDefault(false)
                if (bound) main.postDelayed(timeout, 4_000L) else finish(retry = true)
            }

            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (complete) return
                main.removeCallbacks(timeout)
                main.postDelayed(timeout, (25_000L - (SystemClock.elapsedRealtime() - now)).coerceAtLeast(0L))
            }

            override fun onServiceDisconnected(name: ComponentName) = finish(retry = true)
            override fun onBindingDied(name: ComponentName) = finish(retry = true)
            override fun onNullBinding(name: ComponentName) = finish(retry = true)

            private fun finish(retry: Boolean) {
                if (complete) return
                complete = true
                main.removeCallbacks(timeout)
                // Android can retain its ServiceDispatcher even when bindService returned false.
                runCatching { context.unbindService(this) }
                if (retry && latestRequest == now) {
                    // Never replay an obsolete target after a long bind timeout.
                    val current = NightModeWatch.current(context)
                    if (SystemClock.elapsedRealtime() - now >= DisplayModeTarget.SETTLE_MS && nightMode(current) != null) {
                        broadcast(context, current)
                    } else broadcast(context, uiMode, now)
                }
            }
        }
        connection.start()
    }
}

class HyperOs4ModeService : Service() {
    override fun onBind(intent: Intent): IBinder? {
        if (intent.action != HyperOs4ModeBridge.MODE) return null
        val reply = intent.getParcelableExtra(HyperOs4ModeBridge.REPLY, ResultReceiver::class.java)
        HyperOs4ModeBridge.receive(this, intent) { reply?.send(0, null) }
        return Binder()
    }
}
