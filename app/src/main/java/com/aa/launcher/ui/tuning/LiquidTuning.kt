package com.aa.launcher.ui.tuning

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import com.aa.launcher.BuildConfig
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow

/**
 * Dev-Dev 版の描画と動きの値をまとめた場所 (標準版・Island 版は使わない)。
 *
 * 値は分野ごとの data class にまとめ、ここを書き換えれば反映される (画面から変える仕組みは置かない)。
 * 各値のコメントには出どころを書く:
 * - [公式]: Apple の公開資料 (WWDC の文字起こし・コード、公開 API の値) で確かめた値・式
 * - [公式・未確認]: Apple の値とされるが、今回は本文で確かめられなかったもの
 * - [物理]: 物理法則・材料の値から出したもの
 * - [規格]: Apple 以外の公的な規格 (WCAG など)
 * - [推定]: 知覚の特性などから決めた値。実機で見ながら調整する前提
 * - [既存]: これまでの見た目・動きに合わせた値
 *
 * 資料:
 * - WWDC18 803 "Designing Fluid Interfaces" (ばねは減衰と応答で指定・勢いの投影・タッチの履歴・遊び 10pt)
 * - WWDC23 10158 "Animate with springs" (長さと弾みでの指定・硬さと減衰への変換・速度を引き継いだ行き先の変更)
 * - WWDC25 219 "Meet Liquid Glass" (大きさ・背景に応じた材質の変化。数値は非公開)
 */
object LiquidTuning {
    /** Dev-Dev 版だけで改良を有効にする。 */
    val enabled: Boolean = BuildConfig.DEV_DEV

    val motion = MotionTuning()
    val optics = OpticsTuning()
    val material = MaterialTuning()
    val legibility = LegibilityTuning()
    val frame = FrameTuning()
}

/**
 * 長さ (見た目で感じる時間、秒) と弾み (-1〜1) で指定するばね。[公式] WWDC23 "Animate with springs"。
 * - 質量 1、硬さ k = (2π / 長さ)²
 * - 減衰比 ζ = 1 − 弾み (弾み ≥ 0)、ζ = 1 / (1 + 弾み) (弾み < 0)。減衰の係数は c = 4πζ / 長さ
 *   (弾み 0 で臨界減衰、弾み 1 で減衰なし、という WWDC23 の説明と一致する形)
 * - 長さは「止まるまでの時間」ではなく、見た目で感じる時間。止まるまで待って次の処理をしないこと
 */
data class FluidSpring(val duration: Float, val bounce: Float) {
    val stiffness: Float get() = (2f * PI.toFloat() / duration.coerceAtLeast(0.01f)).pow(2)

    val dampingRatio: Float
        get() {
            val b = bounce.coerceIn(-0.95f, 0.95f)
            return if (b >= 0f) 1f - b else 1f / (1f + b)
        }

    /** アニメーション速度の設定を反映する (速度 2 倍 = 長さ半分)。弾みは変えない。 */
    fun scaled(speed: Float): FluidSpring = copy(duration = duration / speed.coerceIn(0.25f, 3f))

    /** 視差効果を減らす: 弾みをなくす (形の伸び縮みや揺れを止める)。[公式] WWDC25 (視差効果を減らすと弾む性質を無効にする)。 */
    fun calm(reduceMotion: Boolean): FluidSpring = if (reduceMotion) copy(bounce = 0f) else this

    fun <T> spec(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(dampingRatio = dampingRatio, stiffness = stiffness, visibilityThreshold = visibilityThreshold)
}

data class MotionTuning(
    /** なめらか: 弾みなし。[公式] WWDC23 (弾みを指定しないときの既定は 0。長さ 0.5 秒は SwiftUI の既定)。 */
    val smooth: FluidSpring = FluidSpring(duration = 0.5f, bounce = 0f),
    /** きびきび: 小さな弾み。[公式] 弾み 15% は WWDC23 の「小さな弾み」の例。長さ 0.4 秒は WWDC23 のコード例 `.snappy(duration: 0.4)`。 */
    val snappy: FluidSpring = FluidSpring(duration = 0.4f, bounce = 0.15f),
    /** 弾む: はっきりした弾み。[公式] 弾み 30% は WWDC23 の例。0.4 を超える弾みは避けるよう WWDC23 が勧めている。 */
    val bouncy: FluidSpring = FluidSpring(duration = 0.5f, bounce = 0.3f),
    /** 画面の切り替えやオーバーレイなどの標準。[公式] snappy と同じ。 */
    val ui: FluidSpring = FluidSpring(duration = 0.4f, bounce = 0.15f),
    /** アイコンの並べ替え・ドックの詰め直し。位置の変化なので弾ませない。[公式] smooth の弾み 0 に、長さは [推定] 0.4 秒。 */
    val layout: FluidSpring = FluidSpring(duration = 0.4f, bounce = 0f),
    /** ページ送りの吸着。指を離したときの速度を引き継ぐ。[公式] 弾み 0、長さは [推定] 0.4 秒。 */
    val pagerSnap: FluidSpring = FluidSpring(duration = 0.4f, bounce = 0f),
    /**
     * 勢いの投影に使う減速率 (1 ms あたり)。[公式] UIScrollView.DecelerationRate の normal = 0.998、fast = 0.99。
     * 投影の式 (WWDC18 のサンプル): 移動量 = (速度 / 1000) × r / (1 − r)
     */
    val decelerationNormal: Float = 0.998f,
    val decelerationFast: Float = 0.99f,
    /** スワイプの判定に使う減速率。[推定] fast (速さ 1000 px/秒 で約 99 px 先まで進むとみなす)。 */
    val gestureDeceleration: Float = 0.99f,
) {
    /** 指を離したときの速度 (px/秒) から、止まるまでに進む距離 (px) を予測する。[公式] WWDC18 のサンプルの式。 */
    fun project(velocityPerSecond: Float, rate: Float = gestureDeceleration): Float =
        velocityPerSecond / 1000f * rate / (1f - rate)
}

data class OpticsTuning(
    /** 屈折率 n。[物理] クラウンガラス (BK7) の約 1.5。 */
    val ior: Float = 1.5f,
    /** アッベ数 V (色による屈折率の差の小ささ)。[物理] クラウンガラスの約 58。 */
    val abbe: Float = 58f,
    /**
     * 色の分散の見せ方の倍率。実物の分散 (Δn ≈ (n − 1) / V ≈ 0.009) は画面の大きさでは見えないので強調する。
     * 20 倍で、縁で赤と青のずれが緑の ±10% ほど (これまでの ±18% より控えめで、実物に近い淡いにじみ)。[推定]
     */
    val dispersionGain: Float = 20f,
    /** 縁の断面の形 h(u) = (1 − (1 − u)^p)^(1/p) の p。2 で円弧、大きいほど縁だけで急に曲がる。[推定] */
    val surfaceExponent: Float = 3f,
    /** 光の向き (画面の左上・手前から)。xy は [既存] これまでの縁の光の向き、z は [推定]。 */
    val lightX: Float = -1f,
    val lightY: Float = -1.4f,
    val lightZ: Float = 1.3f,
    /**
     * ガラスが画面のどこにあるかで光の向きを変える量。動かすとハイライトが形に沿って移る。
     * [公式] 性質のみ (WWDC25: ハイライトは形と動きに応じて変わる)、量は [推定]。0 で固定の光。
     */
    val lightTravel: Float = 0.6f,
    /** ハイライト (鏡面反射) の強さと鋭さ。[推定] */
    val specular: Float = 0.32f,
    val specularPower: Float = 40f,
) {
    /** 垂直に入る光の反射率 F0 = ((n − 1)/(n + 1))²。[物理] n = 1.5 で 0.04。 */
    val fresnelF0: Float get() = ((ior - 1f) / (ior + 1f)).pow(2)

    /** 赤と青の屈折率 (見せ方の倍率込み)。[物理] Δn ≈ (n − 1) / V を中心の前後に振り分ける。 */
    val iorRed: Float get() = ior - 0.5f * dispersionGain * (ior - 1f) / abbe
    val iorBlue: Float get() = ior + 0.5f * dispersionGain * (ior - 1f) / abbe
}

data class MaterialTuning(
    /** 大きさの係数 s を 0 とする短い辺の長さ (dp)。[公式・未確認] 最小のタップ領域 44pt。 */
    val sizeSmallDp: Float = 44f,
    /** s を 1 とする短い辺の長さ (dp)。メニューやシートの幅。[推定] */
    val sizeLargeDp: Float = 320f,
    /** 縁の曲がる帯の幅 (dp)、小 → 大。[既存] これまでは一律 16dp。大きいほど厚いガラスに見せる。[推定] */
    val bendWidthSmallDp: Float = 14f,
    val bendWidthLargeDp: Float = 22f,
    /** 曲がる量 (屈折の強さ) の倍率、小 → 大。[公式] 性質のみ (大きいほど屈折がはっきり)、量は [推定]。 */
    val lensingSmall: Float = 0.9f,
    val lensingLarge: Float = 1.3f,
    /** 光の散り方 (ぼかし) の倍率、小 → 大。[公式] 性質のみ (大きいほど柔らかく散る)、量は [推定]。 */
    val scatterSmall: Float = 0.85f,
    val scatterLarge: Float = 1.25f,
) {
    /** 短い辺の長さ (dp) から大きさの係数 s (0〜1) を出す。 */
    fun sizeFactor(minSideDp: Float): Float =
        ((minSideDp - sizeSmallDp) / max(1f, sizeLargeDp - sizeSmallDp)).coerceIn(0f, 1f)
}

data class LegibilityTuning(
    /** 文字を載せるパネルのコントラスト比の下限。[規格] WCAG 2.x の通常の文字 4.5:1。 */
    val minContrastText: Float = 4.5f,
    /** アイコンや記号を載せる小さなガラスのコントラスト比の下限。[規格] WCAG 2.x の文字以外・大きな文字 3:1。 */
    val minContrastGlyph: Float = 3f,
    /** 後ろの明るさのばらつきをどれだけ見込むか (平均 ± k × 標準偏差 の悪い側で判定)。[推定] */
    val varianceWeight: Float = 1f,
    /** 補正で上げるフィルの不透明度の上限。ガラスらしさを残す。[推定] */
    val maxFillAlpha: Float = 0.85f,
    /** 壁紙の明るさの表の横の升目の数 (縦は画面の比で決める)。[推定] */
    val gridColumns: Int = 24,
)

data class FrameTuning(
    /** 効果 (RenderEffect) の値を丸める単位 (px)。わずかな違いで作り直さない。[推定] 0.5px は見分けられない。 */
    val effectQuantizePx: Float = 0.5f,
    /** ヒッチ (表示の遅れ) の割合の目安 (ms/秒)。[公式・未確認] 5 未満で良好、10 を超えると深刻。 */
    val hitchRatioGood: Float = 5f,
    val hitchRatioCritical: Float = 10f,
    /** 計測をまとめてログに出す間隔 (描画している間の時間、ms)。[推定] */
    val reportIntervalMs: Long = 5000L,
)
