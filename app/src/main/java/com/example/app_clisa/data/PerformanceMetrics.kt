package com.example.app_clisa.data

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.annotation.MainThread
import com.example.app_clisa.BuildConfig
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean

/** Diagnostic-only, payload-free performance tracing. Disabled in non-debug builds. */
object PerformanceMetrics {
    private const val TAG = "ClisaPerf"
    private val ids = AtomicLong()
    @Volatile private var navigationId: String? = null
    @Volatile private var navigationStartedAtNs: Long? = null
    private var composedNavigationId: String? = null
    private var window: Window? = null
    private var activePanel: String? = null
    private var panelFrames = 0L
    private var slowFrames = 0L
    private var worstFrameNs = 0L
    private var pendingFrame: PendingFrame? = null
    private val listenerCounts = mutableMapOf<Pair<String, String>, Int>()
    private var activeListenerCount = 0

    private data class PendingFrame(val id: String, val panel: String, val tappedAtNs: Long,
                                    val composedAtNs: Long, var drawSeen: Boolean = false)

    class Span internal constructor(private val module: String, private val operation: String,
                                    private val startedAtNs: Long, private val id: String) {
        fun end(success: Boolean) {
            if (!enabled) return
            event("operation_complete", module, operation, SystemClock.elapsedRealtimeNanos() - startedAtNs, success, id)
        }
    }

    class ListenerToken internal constructor(private val onClose: () -> Unit) {
        private val closed = AtomicBoolean(false)
        fun close() { if (closed.compareAndSet(false, true)) onClose() }
    }

    val enabled: Boolean get() = BuildConfig.DEBUG

    fun navigationStarted(module: String): String? {
        if (!enabled) return null
        finishPanel()
        val id = "nav-${ids.incrementAndGet()}"
        val startedAt = SystemClock.elapsedRealtimeNanos()
        navigationId = id
        navigationStartedAtNs = startedAt
        emit("event=navigation_tap id=$id module=$module at_ns=$startedAt")
        return id
    }

    fun navigationEvent(event: String, module: String) {
        if (!enabled) return
        val id = navigationId ?: "startup"
        emit("event=$event id=$id module=$module at_ns=${SystemClock.elapsedRealtimeNanos()}")
    }

    fun contentReady(module: String, operation: String) {
        if (!enabled) return
        emit("event=first_content_ready id=${navigationId ?: "startup"} module=$module operation=$operation at_ns=${SystemClock.elapsedRealtimeNanos()}")
    }

    fun listenerOpened(module: String, kind: String): ListenerToken? {
        if (!enabled) return null
        val key = module to kind
        val total: Int
        val scoped: Int
        synchronized(listenerCounts) {
            activeListenerCount++
            scoped = (listenerCounts[key] ?: 0) + 1
            listenerCounts[key] = scoped
            total = activeListenerCount
        }
        emit("event=listener_attached id=${navigationId ?: "startup"} module=$module listener=$kind active_kind=$scoped active_total=$total at_ns=${SystemClock.elapsedRealtimeNanos()}")
        return ListenerToken { listenerClosed(key) }
    }

    private fun listenerClosed(key: Pair<String, String>) {
        val total: Int
        val scoped: Int
        synchronized(listenerCounts) {
            scoped = ((listenerCounts[key] ?: 0) - 1).coerceAtLeast(0)
            if (scoped == 0) listenerCounts.remove(key) else listenerCounts[key] = scoped
            activeListenerCount = (activeListenerCount - 1).coerceAtLeast(0)
            total = activeListenerCount
        }
        emit("event=listener_removed id=${navigationId ?: "startup"} module=${key.first} listener=${key.second} active_kind=$scoped active_total=$total at_ns=${SystemClock.elapsedRealtimeNanos()}")
    }

    fun activityResumed() {
        if (enabled && navigationId == null) navigationStarted("app_resume")
    }

    fun begin(module: String, operation: String): Span {
        if (!enabled) return Span(module, operation, 0L, "")
        val startedAt = SystemClock.elapsedRealtimeNanos()
        val id = navigationId ?: "startup"
        if (enabled) emit("event=operation_start id=$id module=$module operation=$operation at_ns=$startedAt")
        return Span(module, operation, startedAt, id)
    }

    suspend fun <T> measure(module: String, operation: String, block: suspend () -> T): T {
        if (!enabled) return block()
        val span = begin(module, operation)
        return try { block().also { span.end(true) } }
        catch (t: Throwable) { span.end(false); throw t }
    }

    fun <T> measureLocal(module: String, operation: String, block: () -> T): T {
        if (!enabled) return block()
        val span = begin(module, operation)
        return try { block().also { span.end(true) } }
        catch (t: Throwable) { span.end(false); throw t }
    }

    @MainThread
    fun install(target: Window) {
        if (!enabled || Build.VERSION.SDK_INT < 24 || window === target) return
        window?.removeOnFrameMetricsAvailableListener(frameListener)
        window = target
        target.addOnFrameMetricsAvailableListener(frameListener, Handler(Looper.getMainLooper()))
    }

    @MainThread
    fun panelComposed(panel: String, view: View) {
        if (!enabled) return
        val navId = navigationId ?: "startup-${ids.incrementAndGet()}".also { navigationId = it }
        if (activePanel == panel && composedNavigationId == navId) return
        finishPanel()
        activePanel = panel
        composedNavigationId = navId
        panelFrames = 0L; slowFrames = 0L; worstFrameNs = 0L
        val composedAt = SystemClock.elapsedRealtimeNanos()
        pendingFrame = PendingFrame(navId, panel, navigationStartedAtNs ?: composedAt, composedAt)
        event("panel_first_composition", panel, "compose", composedAt - (navigationStartedAtNs ?: composedAt), true, navId)
        val ticket = pendingFrame ?: return
        val observer = view.viewTreeObserver
        lateinit var drawListener: ViewTreeObserver.OnDrawListener
        fun removeAfterDraw() {
            view.post { if (observer.isAlive) observer.removeOnDrawListener(drawListener) }
        }
        drawListener = object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                val current = pendingFrame
                if (current == null) {
                    removeAfterDraw()
                    return
                }
                if (current !== ticket) {
                    removeAfterDraw()
                    return
                }
                current.drawSeen = true
                removeAfterDraw()
            }
        }
        if (observer.isAlive) observer.addOnDrawListener(drawListener)
    }

    @MainThread
    fun finishVisiblePanel() {
        finishPanel()
        navigationId = null
        navigationStartedAtNs = null
        composedNavigationId = null
    }

    private val frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION).coerceAtLeast(0L)
        val ticket = pendingFrame
        if (ticket != null && ticket.drawSeen) {
            val frameAt = SystemClock.elapsedRealtimeNanos()
            val tapToFrame = (frameAt - ticket.tappedAtNs).coerceAtLeast(0L)
            val compositionToFrame = (frameAt - ticket.composedAtNs).coerceAtLeast(0L)
            event("panel_first_frame", ticket.panel, "android_frame_metrics", tapToFrame, true, ticket.id,
                "composition_to_frame_ms=${compositionToFrame / 1_000_000.0} rendered_frame_ms=${duration / 1_000_000.0}")
            pendingFrame = null
        }
        if (activePanel != null) {
            panelFrames++
            if (duration > worstFrameNs) worstFrameNs = duration
            val deadline = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE)
                else 1_000_000_000L / (window?.decorView?.display?.refreshRate?.toInt()?.coerceAtLeast(1) ?: 60)
            if (deadline > 0 && duration > deadline) slowFrames++
        }
    }

    @MainThread
    private fun finishPanel() {
        val panel = activePanel ?: return
        emit("event=panel_frame_summary module=$panel frames=$panelFrames over_deadline=$slowFrames worst_frame_ms=${worstFrameNs / 1_000_000.0}")
        activePanel = null
        panelFrames = 0L; slowFrames = 0L; worstFrameNs = 0L
        pendingFrame = null
    }

    private fun event(event: String, module: String, operation: String, durationNs: Long, success: Boolean,
                      id: String = navigationId ?: "startup", extra: String = "") {
        emit("event=$event id=$id module=$module operation=$operation duration_ms=${durationNs / 1_000_000.0} success=$success${if (extra.isBlank()) "" else " $extra"}")
    }

    private fun emit(message: String) {
        if (enabled) Log.i(TAG, message)
    }
}
