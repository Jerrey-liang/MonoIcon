package com.jerrey.monoicon.theme.render

import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** A tick only invalidates the drawable. The next visible draw schedules its successor. */
internal object LiveIconArtworkUpdates {
    private val hosts = WeakHashMap<Drawable, Tick>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var resolver: ContentResolver? = null
    @Volatile var revision = 0
        private set
    @Volatile var temperature: Int? = null
        private set

    @Synchronized
    fun initialize(context: Context) {
        if (resolver != null) return
        val app = context.applicationContext ?: return
        resolver = app.contentResolver
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
            // Drawable scheduling uses uptime, which stops while the phone sleeps.
            addAction(Intent.ACTION_SCREEN_ON)
        }
        // A launcher which restricts receiver registration still gets boundary ticks.
        runCatching {
            app.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    revision++
                    invalidate()
                }
            }, filter, null, main, Context.RECEIVER_NOT_EXPORTED)
        }
    }

    fun watch(host: Drawable, kind: LiveIconArtwork, now: Long, deadline: Long) {
        val callback = host.callback ?: return
        if (!host.isVisible || Looper.myLooper() !== Looper.getMainLooper()) return
        val next = if (kind == LiveIconArtwork.WEATHER) {
            refreshWeather(resolver ?: return, now)
        } else deadline
        val tick = hosts.getOrPut(host) { Tick(host, kind, callback) }
        tick.schedule(host, callback, now, next)
    }

    private class Tick(host: Drawable, val kind: LiveIconArtwork, callback: Drawable.Callback) : Runnable {
        private val owner = WeakReference(host)
        private var target = WeakReference(callback)
        private var scheduled = 0L

        fun schedule(host: Drawable, callback: Drawable.Callback, now: Long, next: Long) {
            if (scheduled == next && target.get() === callback) return
            if (scheduled != 0L) host.unscheduleSelf(this)
            if (target.get() !== callback) target = WeakReference(callback)
            scheduled = next
            host.scheduleSelf(this, SystemClock.uptimeMillis() + (next - now).coerceAtLeast(1L))
        }

        fun refresh() {
            if (scheduled != 0L) owner.get()?.unscheduleSelf(this)
            run()
        }

        override fun run() {
            scheduled = 0L
            owner.get()?.takeIf { it.isVisible }?.invalidateSelf()
        }
    }

    private fun invalidate(weatherOnly: Boolean = false) {
        hosts.values.toList().forEach { tick ->
            if (!weatherOnly || tick.kind == LiveIconArtwork.WEATHER) tick.refresh()
        }
    }

    // Match the built-in weather icon's ten-minute fallback. Provider notifications
    // can expire the cache earlier. Neither path performs I/O while drawing.
    private const val WEATHER_TTL = 10 * 60_000L
    private var nextQuery = 0L
    private var querying = false
    private var changedDuringQuery = false
    private var observing = false
    private val weatherUri by lazy { Uri.parse("content://weather/actualWeatherData/4") }
    private val worker by lazy {
        ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue(), ThreadFactory {
            Thread(it, "MonoIcon-Weather").apply { isDaemon = true }
        })
    }
    private val expired = Runnable {
        if (querying) changedDuringQuery = true else {
            nextQuery = 0L
            invalidate(weatherOnly = true)
        }
    }

    private fun refreshWeather(resolver: ContentResolver, now: Long): Long {
        if (nextQuery > now && nextQuery - now <= WEATHER_TTL) return nextQuery
        nextQuery = now + WEATHER_TTL
        if (querying) return nextQuery
        querying = true
        worker.execute {
            if (!observing) {
                observing = runCatching {
                    resolver.registerContentObserver(weatherUri, true, object : ContentObserver(main) {
                        override fun onChange(selfChange: Boolean) {
                            main.removeCallbacks(expired)
                            main.postDelayed(expired, 350L)
                        }
                    })
                }.isSuccess
            }
            val reading = runCatching {
                resolver.query(weatherUri, arrayOf("temperature"), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) parseTemperature(cursor.getString(cursor.getColumnIndexOrThrow("temperature")))
                    else null
                }
            }.getOrNull()
            main.post {
                querying = false
                if (changedDuringQuery) {
                    changedDuringQuery = false
                    nextQuery = 0L
                }
                val changed = temperature != reading
                temperature = reading
                if (changed || nextQuery == 0L) invalidate(weatherOnly = true)
            }
        }
        return nextQuery
    }

    // Some versions publish a string. Cursor.getInt would silently map an empty field to zero.
    internal fun parseTemperature(raw: String?): Int? =
        raw?.trim()?.toDoubleOrNull()?.takeIf { it in -100.0..150.0 }?.roundToInt()
}
