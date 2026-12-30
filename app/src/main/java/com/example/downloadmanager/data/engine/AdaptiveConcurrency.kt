package com.example.downloadmanager.data.engine

/**
 * 自适应连接数（AIMD）：基于吞吐采样窗口动态调节"当前想要的目标连接数"。
 *
 * - 首次从 `min(2, configuredMax)` 起步；
 * - 每 [WINDOW_MS] 一个窗口，吞吐相比上一窗口提升超过 [IMPROVE_THRESHOLD] 时 +1；
 * - 连续窗口吞吐下降超过 [DROP_THRESHOLD]，或服务器出现 429/503 限流时，乘性降档（减半，至少 1），
 *   并进入冷却期；
 * - 目标永远受 [configuredMax] 与剩余 Chunk 数量约束。
 */
class AdaptiveConcurrency {

    var target: Int = DEFAULT_INITIAL
        private set

    private var windowStartTime = 0L
    private var windowStartBytes = 0L
    private var lastWindowSpeed = 0L
    private var cooldownUntil = 0L

    /** 每个吞吐采样窗口更新一次，返回本窗口速度。 */
    fun onSample(speedBps: Long, nowMs: Long) {
        if (windowStartTime == 0L) {
            windowStartTime = nowMs
            windowStartBytes = 0L
            lastWindowSpeed = speedBps
            return
        }
        val elapsed = nowMs - windowStartTime
        if (elapsed < WINDOW_MS) return

        val windowSpeed = speedBps
        val cooling = nowMs < cooldownUntil
        when {
            cooling -> Unit // 冷却期不增加
            lastWindowSpeed > 0L && windowSpeed > 0L &&
                windowSpeed >= (lastWindowSpeed * (1.0 + IMPROVE_THRESHOLD)) -> increase()
            lastWindowSpeed > 0L && windowSpeed > 0L &&
                windowSpeed <= (lastWindowSpeed * (1.0 - DROP_THRESHOLD)) -> decrease()
        }
        lastWindowSpeed = windowSpeed
        windowStartTime = nowMs
        windowStartBytes = 0L
    }

    /** 429 / 503 限流：优先遵守服务端冷却，并乘性降档。 */
    fun onHostCooldown(nowMs: Long, backoffMs: Long) {
        cooldownUntil = maxOf(cooldownUntil, nowMs + backoffMs + COOLDOWN_EXTRA_MS)
        decrease()
    }

    fun reset(nowMs: Long) {
        target = DEFAULT_INITIAL
        windowStartTime = nowMs
        windowStartBytes = 0L
        lastWindowSpeed = 0L
        cooldownUntil = 0L
    }

    /** 实际可用连接数 = min(用户上限, 自适应目标, 剩余可领取 Chunk 数)。 */
    fun desired(configuredMax: Int, remainingChunks: Int): Int {
        val byRemaining = if (remainingChunks > 0) remainingChunks else 1
        return target.coerceIn(1, configuredMax).coerceAtMost(byRemaining).coerceAtLeast(1)
    }

    private fun increase() {
        target = minOf(target + INCREASE_STEP, MAX_TARGET)
    }

    private fun decrease() {
        target = maxOf((target * DECREASE_FACTOR).toInt(), 1)
    }

    companion object {
        private const val DEFAULT_INITIAL = 2
        private const val MAX_TARGET = 32
        private const val WINDOW_MS = 10_000L
        private const val INCREASE_STEP = 1
        private const val DECREASE_FACTOR = 0.5
        private const val IMPROVE_THRESHOLD = 0.05
        private const val DROP_THRESHOLD = 0.15
        private const val COOLDOWN_EXTRA_MS = 20_000L
    }
}
