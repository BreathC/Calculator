package com.calc.pvt.core

import android.os.Handler
import android.os.Looper
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

/**
 * Shared application-wide background executor pools and main-thread [Handler].
 * Prevents ad-hoc thread creation or handler leaks across activities and overlays.
 */
object AppExecutors {

    private val mainHandler = Handler(Looper.getMainLooper())

    val ioExecutor: ExecutorService = Executors.newFixedThreadPool(
        4,
        NamedThreadFactory("calc-io")
    )

    val networkExecutor: ExecutorService = Executors.newFixedThreadPool(
        2,
        NamedThreadFactory("calc-net")
    )

    val computeExecutor: ExecutorService = Executors.newFixedThreadPool(
        Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
        NamedThreadFactory("calc-compute")
    )

    fun isMainThread(): Boolean = Looper.myLooper() === Looper.getMainLooper()

    fun postMain(runnable: Runnable) {
        if (isMainThread()) {
            runnable.run()
        } else {
            mainHandler.post(runnable)
        }
    }

    fun postMainDelayed(delayMillis: Long, runnable: Runnable) {
        mainHandler.postDelayed(runnable, delayMillis)
    }

    fun removeMainCallbacks(runnable: Runnable) {
        mainHandler.removeCallbacks(runnable)
    }

    fun runIo(task: Runnable) {
        ioExecutor.execute(task)
    }

    fun runNetwork(task: Runnable) {
        networkExecutor.execute(task)
    }

    fun runCompute(task: Runnable) {
        computeExecutor.execute(task)
    }

    private class NamedThreadFactory(private val prefix: String) : ThreadFactory {
        private val counter = AtomicInteger(1)

        override fun newThread(r: Runnable): Thread {
            return Thread(r, "$prefix-${counter.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
    }
}
