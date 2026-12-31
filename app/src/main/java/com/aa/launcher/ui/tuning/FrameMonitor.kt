package com.aa.launcher.ui.tuning

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.annotation.RequiresApi
import java.util.Locale

/**
 * フレーム時間の計測 (Dev-Dev 版、Android 7.0 以降)。描画が遅れた時間 (ヒッチ) の割合を ms/秒 で数え、
 * 描画している間の 5 秒ごと (と画面が隠れるとき) にログ (タグ LiqLassFrame) に出す。スモークテストのログで回帰を見つけるため。
 *
 * - ヒッチの割合 = 遅れた時間の合計 ÷ 画面に出ていた時間 (各フレームの 1 フレーム分の長さ + 遅れ)。
 *   [公式・未確認] 5 未満で良好、10 を超えると深刻 (Apple の目安)
 * - 遅れ = フレームの所要時間 − 期限。期限は Android 12 以降は FrameMetrics.DEADLINE、それより前は 2 フレーム分
 *   (所要時間は UI スレッドと描画スレッドにまたがるため。androidx JankStats と同じ考え方) [推定]
 * - ウィンドウの最初のフレーム (起動・復帰直後の準備を含む) は数えない
 * - エミュレータ (ソフトウェアの GPU) の値は実機の参考にならない
 * - 描画がないときはシステムが呼ばないので、静止中・非表示中は何もしない
 */
class FrameMonitor private constructor(private val window: Window) {
    private val thread = HandlerThread("liqlass-frames").apply { start() }
    private val handler = Handler(thread.looper)
    private var listener: Window.OnFrameMetricsAvailableListener? = null

    private var frames = 0
    private var hitchNs = 0L
    private var activeNs = 0L
    private var worstNs = 0L

    @RequiresApi(24)
    private fun start() {
        val l = Window.OnFrameMetricsAvailableListener { w, metrics, _ -> onFrame(w, metrics) }
        listener = l
        window.addOnFrameMetricsAvailableListener(l, handler)
    }

    /** 画面が隠れるときに、たまっている分をログに出す (5 秒に満たない操作でも結果が残るように)。 */
    fun flush() {
        handler.post { if (frames > 0) report() }
    }

    @RequiresApi(24)
    private fun onFrame(w: Window, m: FrameMetrics) {
        if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        val total = m.getMetric(FrameMetrics.TOTAL_DURATION)
        val interval = frameIntervalNs(w)
        val deadline = if (Build.VERSION.SDK_INT >= 31) {
            m.getMetric(FrameMetrics.DEADLINE).takeIf { it > 0 } ?: (2 * interval)
        } else {
            2 * interval
        }
        val late = (total - deadline).coerceAtLeast(0L)
        frames++
        hitchNs += late
        activeNs += interval
        if (late > worstNs) worstNs = late
        if (activeNs >= LiquidTuning.frame.reportIntervalMs * 1_000_000L) report()
    }

    @Suppress("DEPRECATION")
    private fun frameIntervalNs(w: Window): Long {
        val hz = w.windowManager.defaultDisplay?.refreshRate?.takeIf { it > 1f } ?: 60f
        return (1_000_000_000.0 / hz).toLong()
    }

    private fun report() {
        val seconds = (activeNs + hitchNs) / 1e9
        val ratio = hitchNs / 1e6 / seconds
        val t = LiquidTuning.frame
        val level = when {
            ratio < t.hitchRatioGood -> "good"
            ratio <= t.hitchRatioCritical -> "warning"
            else -> "critical"
        }
        Log.i(
            TAG,
            String.format(Locale.US, "frames=%d hitchRatio=%.1fms/s worst=%.1fms level=%s", frames, ratio, worstNs / 1e6, level),
        )
        frames = 0
        hitchNs = 0L
        activeNs = 0L
        worstNs = 0L
    }

    private fun stop() {
        if (Build.VERSION.SDK_INT >= 24) listener?.let { runCatching { window.removeOnFrameMetricsAvailableListener(it) } }
        listener = null
        thread.quitSafely()
    }

    companion object {
        private const val TAG = "LiqLassFrame"

        /** Dev-Dev 版の Android 7.0 以降だけ計測する。それ以外は null で何もしない。 */
        fun attach(activity: Activity): FrameMonitor? {
            if (!LiquidTuning.enabled || Build.VERSION.SDK_INT < 24) return null
            return runCatching { FrameMonitor(activity.window).also { it.start() } }
                .onFailure { Log.w(TAG, "frame metrics unavailable", it) }
                .getOrNull()
        }

        fun detach(monitor: FrameMonitor?) {
            monitor?.stop()
        }
    }
}
