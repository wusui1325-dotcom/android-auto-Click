package com.wusui.androidautoclick.engine

import android.os.SystemClock
import com.wusui.androidautoclick.root.RootClickBackend
import com.wusui.androidautoclick.service.ClickAccessibilityService
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Latest foreground package for the click method that is actually playing.
 *
 * Accessibility reads application windows it can already see.
 * Root and the shell `input` fallback both read the resumed activity through
 * the existing su path (`dumpsys activity activities`). This does not request
 * Usage Stats or any other new privilege.
 *
 * Samples are reused for [TargetWait.WAIT_MS] so playback never polls faster
 * than once a second. A method that cannot see a package returns
 * [ForegroundSnapshot.Unknown] and the run continues.
 */
object ForegroundMonitor {
    private val refreshing = AtomicBoolean(false)
    private val epoch = AtomicInteger(0)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "foreground-app").apply { isDaemon = true }
    }

    @Volatile
    private var cached: ForegroundSnapshot? = null

    @Volatile
    private var cachedAtElapsed = 0L

    fun clear() {
        epoch.incrementAndGet()
        cached = null
        cachedAtElapsed = 0L
    }

    fun peek(): ForegroundSnapshot? = cached

    /**
     * Fresh sample, or the previous one while a root refresh runs.
     * Accessibility is read on the engine tick (already on the main thread) at
     * most once per [TargetWait.WAIT_MS]. Root/shell dumpsys stays off that
     * thread; [ForegroundSnapshot.Pending] means that sample is not in yet.
     */
    fun latest(useRoot: Boolean): ForegroundSnapshot {
        val now = SystemClock.elapsedRealtime()
        val hit = cached
        if (hit != null && now - cachedAtElapsed < TargetWait.WAIT_MS) return hit
        if (!useRoot) {
            val snap = try {
                queryAccessibility()
            } catch (_: Exception) {
                ForegroundSnapshot.Unknown
            }
            cached = snap
            cachedAtElapsed = SystemClock.elapsedRealtime()
            return snap
        }
        refreshAsync(true)
        return hit ?: ForegroundSnapshot.Pending
    }

    private fun refreshAsync(useRoot: Boolean) {
        if (!refreshing.compareAndSet(false, true)) return
        val token = epoch.get()
        executor.execute {
            try {
                val snap = try {
                    query(useRoot)
                } catch (_: Exception) {
                    ForegroundSnapshot.Unknown
                }
                if (token == epoch.get()) {
                    cached = snap
                    cachedAtElapsed = SystemClock.elapsedRealtime()
                }
            } finally {
                refreshing.set(false)
            }
        }
    }

    private fun query(useRoot: Boolean): ForegroundSnapshot {
        return if (useRoot) queryRoot() else queryAccessibility()
    }

    private fun queryAccessibility(): ForegroundSnapshot {
        val service = ClickAccessibilityService.instance ?: return ForegroundSnapshot.Unknown
        val packages = try {
            service.applicationPackagesTopFirst()
        } catch (_: Exception) {
            return ForegroundSnapshot.Unknown
        }
        val picked = ForegroundWindows.pick(packages, service.packageName ?: "")
        return if (picked.isNullOrBlank()) ForegroundSnapshot.Unknown else ForegroundSnapshot.Visible(picked)
    }

    /** Root helper and the shell `input` fallback share this su query. */
    private fun queryRoot(): ForegroundSnapshot {
        val pkg = RootClickBackend.readResumedPackage()
        return if (pkg.isNullOrBlank()) ForegroundSnapshot.Unknown else ForegroundSnapshot.Visible(pkg)
    }
}
