package com.aa.launcher.ui.glass

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.aa.launcher.core.Backdrop
import com.aa.launcher.ui.tuning.LiquidTuning
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Liquid Glass の表示パラメータ。iOS 27 の「クリア ↔ 色合い」スライダーを opacity で表す。 */
data class GlassParams(
    val dark: Boolean = false,
    val opacity: Float = 0.3f,
    val reduceTransparency: Boolean = false,
    val increaseContrast: Boolean = false,
    val wallpaperTint: Color = Color.Unspecified,
    /** 縁の屈折 (試作, Android 13 以降)。設定のスイッチ。使えないビルド・端末では無視される。 */
    val refraction: Boolean = true,
)

val LocalBackdrop = compositionLocalOf<Backdrop?> { null }
val LocalScreenSize = compositionLocalOf { IntSize(1, 1) }
val LocalGlassParams = compositionLocalOf { GlassParams() }

/**
 * ガラスの後ろにある画面 (壁紙とホーム画面) を記録した層。メニュー・シート・コントロールセンターなど、
 * ホーム画面の上に重なるガラスだけに渡す (LocalGlassSource)。ホーム画面の中のガラスは壁紙だけを使う。
 * ガラスが自分を含む層を読むと描画が循環するので、層の中身の側には決して渡さないこと。
 */
@Stable
class GlassSource internal constructor(internal val layer: GraphicsLayer) {
    /** 層を記録した場所 (ルート座標)。ガラスの位置との差で、層のどこを写すかを決める。 */
    internal var origin by mutableStateOf(Offset.Zero)

    /** 層の大きさ。ぼかしのために広く写す範囲を、この中に収める (外は透明なので、縁が薄くなる)。 */
    internal var size by mutableStateOf(IntSize.Zero)
}

val LocalGlassSource = staticCompositionLocalOf<GlassSource?> { null }

/** 屈折が使えるとき (Android 13 以降・試作が有効・設定がオン) だけ層を用意する。それ以外は null で、何も記録しない。 */
@Composable
fun rememberGlassSource(enabled: Boolean): GlassSource? {
    if (!enabled || !RefractionSupport.available) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassSource(layer) }
}

/** この中身を [source] に記録する (中身はそのまま表示される)。source が null なら何もしない。 */
fun Modifier.glassSource(source: GlassSource?): Modifier =
    if (source == null) this else this.then(GlassSourceElement(source))

/** 中のガラスに後ろの画面を読ませない (ガラスの上に載っているガラス: プレビューやサムネイルなど)。壁紙だけを写す。 */
@Composable
fun NoGlassSource(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlassSource provides null, content = content)
}

private data class GlassSourceElement(val source: GlassSource) : ModifierNodeElement<GlassSourceNode>() {
    override fun create() = GlassSourceNode(source)

    override fun update(node: GlassSourceNode) {
        node.source = source
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassSource"
    }
}

private class GlassSourceNode(var source: GlassSource) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    override fun ContentDrawScope.draw() {
        // 中身を層に記録して、その層を表示する (記録は 1 回。ガラスは同じ層を参照するので、中身の変化は自動で反映される)
        val layer = source.layer
        layer.record { this@draw.drawContent() }
        drawLayer(layer)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val p = coordinates.positionInRoot()
        if (p != source.origin) source.origin = p
        if (coordinates.size != source.size) source.size = coordinates.size
    }
}

/** この strength 以上は文字を載せるパネル (メニュー・シートなど)。読みやすさのため最低限の不透明度を保つ。 */
private const val TEXT_PANEL_STRENGTH = 1.4f

fun Outline.toPath(): Path = when (this) {
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Generic -> path
}

/**
 * スライダー値 → フィルの効き具合。既定値 (0.3) では従来と同じ見た目になり、
 * 0 に近づくほど急速に透明になるよう、べき乗カーブで割り当てる。
 */
private fun opacityCurve(opacity: Float): Float = opacity.coerceIn(0f, 1f).pow(0.745f)

/** 強ぼかし背景の混ぜ具合。既定値以上では従来どおり強いぼかし、クリア側では弱いぼかしだけになる。 */
private fun heavyBlurMix(opacity: Float, strength: Float): Float =
    if (strength >= TEXT_PANEL_STRENGTH) 1f else (opacity / 0.25f).coerceIn(0f, 1f)

fun glassFill(params: GlassParams, tint: Color = Color.Unspecified, strength: Float = 1f): Color {
    if (params.reduceTransparency) return if (params.dark) Color(0xFF1C1C1E) else Color(0xFFF2F2F7)
    val base = if (params.dark) Color.Black else Color.White
    val minA = if (params.dark) 0.06f else 0.04f
    val maxA = if (params.dark) 0.78f else 0.82f
    var alpha = lerp(minA, maxA, opacityCurve(params.opacity)) * strength
    if (strength >= TEXT_PANEL_STRENGTH) alpha = alpha.coerceAtLeast(if (params.dark) 0.45f else 0.40f)
    val c = when {
        tint.isSpecified -> lerp(base, tint, 0.45f)
        params.wallpaperTint.isSpecified && params.opacity > 0.5f -> lerp(base, params.wallpaperTint, 0.12f)
        else -> base
    }
    return c.copy(alpha = alpha.coerceIn(0f, 0.95f))
}

/**
 * Liquid Glass 風の素材を背景に描く。
 * - 背後の壁紙を写し込む (クリア寄り: 弱ぼかし / 色合い寄り: 強ぼかし を連続的に混ぜる)
 * - 透明度スライダーに応じた白/黒のフィル、上部のハイライト、縁の光 (スペキュラーリム)
 * - 試作 (Android 13 以降): 縁で背景が曲がり色が分かれる (GlassRefraction)。ホーム画面の上に重なるガラス
 *   ([seeThrough] が true で LocalGlassSource があるとき) は、壁紙だけでなく後ろのアイコンや文字も写す
 *
 * 性能面:
 * - Modifier.Node 実装で、位置が変わったときだけ再描画する (静止中は一切再計算しない)
 * - パスやブラシ、屈折の効果はサイズや設定が変わるまでキャッシュする
 * - ガラス自身と中身をそれぞれ独立したレイヤーにし、中身 (時計の文字など) の更新でガラスを描き直さず、
 *   ガラスの位置更新 (スクロール中) で中身を描き直さない
 *
 * @param seeThrough false なら後ろの画面を写さず壁紙だけを使う (ガラスの上に載るアイコンなど)
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    tint: Color = Color.Unspecified,
    strength: Float = 1f,
    rim: Boolean = true,
    seeThrough: Boolean = true,
): Modifier {
    val element = LiquidGlassElement(
        shape = shape,
        tint = tint,
        strength = strength,
        rim = rim,
        backdrop = LocalBackdrop.current,
        screen = LocalScreenSize.current,
        params = LocalGlassParams.current,
        source = if (seeThrough) LocalGlassSource.current else null,
    )
    return this
        .graphicsLayer()
        .then(element)
        .graphicsLayer()
}

private data class LiquidGlassElement(
    val shape: Shape,
    val tint: Color,
    val strength: Float,
    val rim: Boolean,
    val backdrop: Backdrop?,
    val screen: IntSize,
    val params: GlassParams,
    val source: GlassSource?,
) : ModifierNodeElement<LiquidGlassNode>() {
    override fun create() = LiquidGlassNode(shape, tint, strength, rim, backdrop, screen, params, source)

    override fun update(node: LiquidGlassNode) = node.update(shape, tint, strength, rim, backdrop, screen, params, source)

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlass"
    }
}

private class LiquidGlassNode(
    var shape: Shape,
    var tint: Color,
    var strength: Float,
    var rim: Boolean,
    var backdrop: Backdrop?,
    var screen: IntSize,
    var params: GlassParams,
    var source: GlassSource?,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    private var origin = Offset.Zero

    // サイズ・方向・パラメータが変わるまで使い回すキャッシュ
    private var cacheSize = Size.Unspecified
    private var cacheDirection: LayoutDirection? = null
    private var cacheDensity = 0f
    private var cacheValid = false
    private var path = Path()
    private var fill = Color.Transparent
    private var rimBrush: Brush? = null
    private var rimWidth = 1f
    private var sheen: Brush? = null
    private var innerGlow: Brush? = null
    private var innerGlowWidth = 0f
    private var heavyMix = 1f

    // 縁の屈折 (Android 13 以降・試作)。使えない端末・ビルド・設定では null のまま、これまでの描き方になる
    private var refraction: Any? = null
    private var glassLayer: GraphicsLayer? = null
    private val radii = FloatArray(4)
    private var bendHeight = 0f
    private var bendAmount = 0f
    private var split = 0f
    private var edgeClear = 0f
    private var edgeLight = 0f
    private var blurRadius = 0f
    private var scatter = 1f

    // 見やすさの自動補正 (Dev-Dev 版)。位置・大きさ・フィルが変わったときだけ計算し直す
    private var legibleKeyOrigin = Offset.Unspecified
    private var legibleKeySize = Size.Unspecified
    private var legibleKeyFill = Color.Unspecified
    private var legibleFill = Color.Transparent

    fun update(
        shape: Shape,
        tint: Color,
        strength: Float,
        rim: Boolean,
        backdrop: Backdrop?,
        screen: IntSize,
        params: GlassParams,
        source: GlassSource?,
    ) {
        this.shape = shape
        this.tint = tint
        this.strength = strength
        this.rim = rim
        this.backdrop = backdrop
        this.screen = screen
        this.params = params
        this.source = source
        cacheValid = false
        invalidateDraw()
    }

    override fun onDetach() {
        glassLayer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        glassLayer = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val p = coordinates.positionInRoot()
        if (p != origin) {
            origin = p
            // 背景を写し込むときだけ位置に依存する
            if ((backdrop != null || source != null) && !params.reduceTransparency) invalidateDraw()
        }
    }

    private fun ContentDrawScope.ensureCache() {
        if (cacheValid && cacheSize == size && cacheDirection == layoutDirection && cacheDensity == density) return
        cacheSize = size
        cacheDirection = layoutDirection
        cacheDensity = density
        cacheValid = true

        val outline = shape.createOutline(size, layoutDirection, this)
        path = outline.toPath()
        fill = glassFill(params, tint, strength)
        heavyMix = heavyBlurMix(params.opacity, strength)
        val p = params
        // 既定値 (0.3) で従来と同じ強さ、クリア側では控えめにする
        val emphasis = 0.4f + 0.6f * (p.opacity / 0.3f).coerceIn(0f, 1f)
        rimWidth = (if (p.increaseContrast) 1.5.dp else 1.dp).toPx()
        rimBrush = if (p.increaseContrast) {
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.7f), Color.White.copy(alpha = 0.45f)))
        } else {
            Brush.linearGradient(
                0f to Color.White.copy(alpha = if (p.dark) 0.38f else 0.75f),
                0.45f to Color.White.copy(alpha = 0.06f),
                1f to Color.White.copy(alpha = if (p.dark) 0.18f else 0.35f),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
        }
        sheen = if (p.reduceTransparency) {
            null
        } else {
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = (if (p.dark) 0.07f else 0.16f) * emphasis), Color.Transparent),
                endY = size.height * 0.55f,
            )
        }
        // ガラスの厚みを感じさせる内側の光 (透明にしても輪郭が分かるように、クリア側でやや強める)
        val clearness = 1f - (p.opacity / 0.3f).coerceIn(0f, 1f)
        innerGlowWidth = 6.dp.toPx()
        innerGlow = if (p.reduceTransparency) {
            null
        } else {
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.10f + 0.08f * clearness),
                0.5f to Color.Transparent,
                1f to Color.White.copy(alpha = 0.04f + 0.06f * clearness),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            )
        }
        setupRefraction(outline, clearness)
    }

    /**
     * 縁の屈折の準備 (Android 13 以降、試作が有効で設定がオンのときだけ)。効果を決める値だけをここで計算する。
     * 曲がる帯の幅は短い辺の半分か 16dp の小さい方。文字を載せるパネルは曲がりを弱めて読みやすさを保つ。
     */
    private fun ContentDrawScope.setupRefraction(outline: Outline, clearness: Float) {
        if (Build.VERSION.SDK_INT < 33) return
        if (!params.refraction || params.reduceTransparency || !RefractionSupport.available) {
            refraction = null
            return
        }
        refraction = (refraction as? GlassRefraction) ?: RefractionSupport.createOrNull() ?: return
        when (outline) {
            is Outline.Rounded -> outline.roundRect.let {
                radii[0] = it.topLeftCornerRadius.x
                radii[1] = it.topRightCornerRadius.x
                radii[2] = it.bottomRightCornerRadius.x
                radii[3] = it.bottomLeftCornerRadius.x
            }
            is Outline.Rectangle -> radii.fill(0f)
            // スーパー楕円 (フォルダなど) は近い角丸四角で曲がり方を決める (形そのものは path で切り抜く)
            is Outline.Generic -> radii.fill(min(size.width, size.height) * 0.22f)
        }
        val halfMin = min(size.width, size.height) / 2f
        for (i in 0..3) radii[i] = radii[i].coerceIn(0f, halfMin)
        val panel = strength >= TEXT_PANEL_STRENGTH
        if (LiquidTuning.enabled) {
            // 大きさに応じた材質 (Dev-Dev 版): 大きいガラスほど縁の帯が広く、強く曲げ、柔らかく散らす (WWDC25 の性質。量は推定)
            val m = LiquidTuning.material
            val s = m.sizeFactor(min(size.width, size.height) / density)
            bendHeight = min(halfMin, lerp(m.bendWidthSmallDp, m.bendWidthLargeDp, s).dp.toPx())
            bendAmount = bendHeight * (if (panel) 1.1f else 1.6f) * lerp(m.lensingSmall, m.lensingLarge, s)
            scatter = lerp(m.scatterSmall, m.scatterLarge, s)
        } else {
            bendHeight = min(halfMin, 16.dp.toPx())
            bendAmount = bendHeight * (if (panel) 1.1f else 1.6f)
            scatter = 1f
        }
        split = if (params.increaseContrast) 0f else 0.18f
        // 文字を載せるパネルは縁の近くにも文字が来るので、ぼかしを弱めすぎない
        edgeClear = if (panel) 0.3f else 0.55f
        edgeLight = (if (params.dark) 0.08f else 0.12f) * (0.7f + 0.6f * clearness)
        // 後ろの画面を写すときのぼかし (壁紙の弱ぼかし ≒ 4dp、強ぼかし ≒ 36dp に相当)
        blurRadius = lerp(4.dp.toPx(), 36.dp.toPx(), heavyMix) * scatter
    }

    /**
     * 背景画像を画面に置く位置と大きさ (この要素の座標)。壁紙 (ContentScale.Crop) と同じく縦横比を保って画面を覆い、中央に合わせる。
     * 画面の縦横比が壁紙を作ったときと違っても (折りたたみの開閉直後など)、透かしが背後の壁紙とずれない。
     */
    private fun coverPlacement(image: ImageBitmap): Pair<IntOffset, IntSize> {
        val sw = screen.width.toFloat()
        val sh = screen.height.toFloat()
        val scale = max(sw / image.width, sh / image.height)
        val w = image.width * scale
        val h = image.height * scale
        val left = (sw - w) / 2f - origin.x
        val top = (sh - h) / 2f - origin.y
        return IntOffset(left.roundToInt(), top.roundToInt()) to IntSize(w.roundToInt(), h.roundToInt())
    }

    private fun DrawScope.drawCover(image: ImageBitmap, alpha: Float = 1f) {
        val (dst, dstSize) = coverPlacement(image)
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, image.height),
            dstOffset = dst,
            dstSize = dstSize,
            alpha = alpha,
            filterQuality = FilterQuality.Medium,
        )
    }

    private fun obtainLayer(): GraphicsLayer =
        glassLayer ?: requireGraphicsContext().createGraphicsLayer().also { glassLayer = it }

    private fun effectKey(originX: Float, originY: Float, heavyOffset: Float, mix: Float, clear: Float, blur: Float): EffectKey {
        val key = EffectKey(
            originX = originX,
            originY = originY,
            width = cacheSize.width,
            height = cacheSize.height,
            r0 = radii[0],
            r1 = radii[1],
            r2 = radii[2],
            r3 = radii[3],
            bendHeight = bendHeight,
            bendAmount = bendAmount,
            split = split,
            heavyOffset = heavyOffset,
            heavyMix = mix,
            edgeClear = clear,
            edgeLight = edgeLight,
            blurRadius = blur,
        )
        if (!LiquidTuning.enabled) return key
        // Dev-Dev 版: 光の向き (ガラスが画面のどこにあるかで変わる) を足し、わずかな違いで効果を作り直さないよう値を丸める
        val o = LiquidTuning.optics
        val cx = if (screen.width > 1) (origin.x + cacheSize.width / 2f) / screen.width - 0.5f else 0f
        val cy = if (screen.height > 1) (origin.y + cacheSize.height / 2f) / screen.height - 0.5f else 0f
        val lx = o.lightX - o.lightTravel * cx
        val ly = o.lightY - o.lightTravel * cy
        val len = sqrt(lx * lx + ly * ly + o.lightZ * o.lightZ).coerceAtLeast(1e-3f)
        val q = LiquidTuning.frame.effectQuantizePx
        fun px(v: Float) = (v / q).roundToInt() * q
        fun dir(v: Float) = (v * 32f).roundToInt() / 32f
        return key.copy(
            width = px(key.width),
            height = px(key.height),
            bendHeight = px(key.bendHeight),
            bendAmount = px(key.bendAmount),
            blurRadius = px(key.blurRadius),
            lightX = dir(lx / len),
            lightY = dir(ly / len),
            lightZ = dir(o.lightZ / len),
        )
    }

    /**
     * 見やすさの自動補正 (Dev-Dev 版)。ガラスの後ろの壁紙の明るさ (平均とばらつき) から、載せる文字とのコントラスト比が
     * 下限 (4.5:1。WCAG 2.x) を下回らないように、フィルの不透明度だけを上げる (下げはしない)。重ね合わせは画面の色空間 (sRGB) で計算する。
     *
     * 対象は文字を載せるパネル (メニュー・シートなど、色合いの指定なし) だけ。これらの文字は画面の明暗に従う
     * (暗いガラスでは白、明るいガラスでは黒)。コントロールセンターのタイルや色付きのボタンなどは、ガラスの明暗によらず白い記号を
     * 載せるので、この前提で補正すると逆に見にくくなる。
     */
    private fun DrawScope.legibleFillColor(): Color {
        val bd = backdrop ?: return fill
        val grid = bd.luma ?: return fill
        if (params.reduceTransparency || strength < TEXT_PANEL_STRENGTH || tint.isSpecified) return fill
        if (legibleKeyOrigin == origin && legibleKeySize == size && legibleKeyFill == fill) return legibleFill
        legibleKeyOrigin = origin
        legibleKeySize = size
        legibleKeyFill = fill

        // 要素の範囲を、壁紙 (heavy と同じ範囲の明るさの表) の升目に直す
        val (dst, dstSize) = coverPlacement(bd.heavy)
        val sx = grid.columns / dstSize.width.toFloat().coerceAtLeast(1f)
        val sy = grid.rows / dstSize.height.toFloat().coerceAtLeast(1f)
        val c0 = floor(-dst.x * sx).toInt().coerceIn(0, grid.columns - 1)
        val c1 = ceil((size.width - dst.x) * sx).toInt().coerceIn(c0 + 1, grid.columns)
        val r0 = floor(-dst.y * sy).toInt().coerceIn(0, grid.rows - 1)
        val r1 = ceil((size.height - dst.y) * sy).toInt().coerceIn(r0 + 1, grid.rows)
        var sum = 0f
        var sumSq = 0f
        var n = 0
        for (r in r0 until r1) {
            for (c in c0 until c1) {
                val v = grid.values[r * grid.columns + c]
                sum += v
                sumSq += v * v
                n++
            }
        }
        if (n == 0) {
            legibleFill = fill
            return fill
        }
        val mean = sum / n
        val sd = sqrt((sumSq / n - mean * mean).coerceAtLeast(0f))
        val t = LiquidTuning.legibility
        val target = t.minContrastText
        val gf = srgbEncode(fill.copy(alpha = 1f).luminance())
        val need = if (params.dark) {
            // 白い文字: 背景の輝度 L ≤ 1.05 / 比 − 0.05 にする。明るい側 (平均 + k × 標準偏差) で判定
            val g = srgbEncode((mean + t.varianceWeight * sd).coerceIn(0f, 1f))
            val gMax = srgbEncode((1.05f / target - 0.05f).coerceIn(0f, 1f))
            when {
                g <= gMax -> 0f
                gf >= gMax -> 0f
                else -> (g - gMax) / (g - gf)
            }
        } else {
            // 黒い文字: 背景の輝度 L ≥ 0.05 × 比 − 0.05 にする。暗い側 (平均 − k × 標準偏差) で判定
            val g = srgbEncode((mean - t.varianceWeight * sd).coerceIn(0f, 1f))
            val gMin = srgbEncode((0.05f * target - 0.05f).coerceIn(0f, 1f))
            when {
                g >= gMin -> 0f
                gf <= gMin -> 0f
                else -> (gMin - g) / (gf - g)
            }
        }
        val alpha = max(fill.alpha, min(need, t.maxFillAlpha))
        legibleFill = if (alpha > fill.alpha) fill.copy(alpha = alpha) else fill
        return legibleFill
    }

    /**
     * 壁紙だけが後ろにあるガラス (ホーム画面の中)。弱ぼかしを層の左、強ぼかしを右に並べて描き、
     * シェーダが縁からの距離に応じて混ぜながら曲げる。毎フレームのぼかしはしない。
     */
    @RequiresApi(33)
    private fun DrawScope.drawWallpaperGlass(r: GlassRefraction, bd: Backdrop) {
        val layer = obtainLayer()
        val w = ceil(size.width).toInt().coerceAtLeast(1)
        val h = ceil(size.height).toInt().coerceAtLeast(1)
        val twoCopies = heavyMix > 0.001f
        val copyX = if (twoCopies) w + 4 else 0
        layer.record(size = IntSize(if (twoCopies) copyX + w else w, h)) {
            clipRect(0f, 0f, w.toFloat(), h.toFloat()) { drawCover(bd.light) }
            if (twoCopies) {
                translate(copyX.toFloat(), 0f) {
                    clipRect(0f, 0f, w.toFloat(), h.toFloat()) { drawCover(bd.heavy) }
                }
            }
        }
        layer.topLeft = IntOffset.Zero
        layer.renderEffect = r.effect(
            effectKey(0f, 0f, copyX.toFloat(), if (twoCopies) heavyMix else 0f, edgeClear, 0f),
        )
        drawLayer(layer)
    }

    /**
     * ホーム画面の上に重なるガラス。後ろの画面 (壁紙とアイコン・文字) を記録した層を、ぼかしの分だけ広く写してから
     * ぼかして曲げる。位置が変わったときだけ写す範囲を描き直し、後ろの画面の変化は層を通して自動で反映される。
     */
    @RequiresApi(33)
    private fun DrawScope.drawScreenGlass(r: GlassRefraction, src: GlassSource) {
        val layer = obtainLayer()
        val pad = ceil(blurRadius).toInt()
        val sourceOrigin = src.origin
        val sourceSize = src.size
        val dx = origin.x - sourceOrigin.x
        val dy = origin.y - sourceOrigin.y
        val w = ceil(size.width).toInt().coerceAtLeast(1)
        val h = ceil(size.height).toInt().coerceAtLeast(1)
        // ぼかしのために広く写す幅。画面の外 (透明) まで写すと縁が薄くなるので、画面の端までにする (端ではぼかしが端の色を伸ばす)
        val padL = dx.toInt().coerceIn(0, pad)
        val padT = dy.toInt().coerceIn(0, pad)
        val padR = (sourceSize.width - (dx.toInt() + w)).coerceIn(0, pad)
        val padB = (sourceSize.height - (dy.toInt() + h)).coerceIn(0, pad)
        layer.record(size = IntSize(w + padL + padR, h + padT + padB)) {
            translate(padL - dx, padT - dy) { drawLayer(src.layer) }
        }
        layer.topLeft = IntOffset(-padL, -padT)
        layer.renderEffect = r.effect(effectKey(padL.toFloat(), padT.toFloat(), 0f, 0f, 0f, blurRadius))
        drawLayer(layer)
    }

    override fun ContentDrawScope.draw() {
        ensureCache()
        val bd = backdrop
        val reduce = params.reduceTransparency
        val refr = refraction
        val src = source
        clipPath(path) {
            if (refr != null && src != null && Build.VERSION.SDK_INT >= 33) {
                drawScreenGlass(refr as GlassRefraction, src)
            } else if (refr != null && bd != null && Build.VERSION.SDK_INT >= 33) {
                drawWallpaperGlass(refr as GlassRefraction, bd)
            } else if (bd != null && !reduce) {
                if (heavyMix < 0.999f) drawCover(bd.light)
                if (heavyMix > 0.001f) drawCover(bd.heavy, alpha = heavyMix)
            }
            drawRect(if (LiquidTuning.enabled) legibleFillColor() else fill)
            sheen?.let { drawRect(it) }
            innerGlow?.let { drawPath(path, it, style = Stroke(width = innerGlowWidth)) }
        }
        if (rim) rimBrush?.let { drawPath(path, it, style = Stroke(width = rimWidth)) }
        drawContent()
    }
}

@Composable
fun GlassBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    tint: Color = Color.Unspecified,
    strength: Float = 1f,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.liquidGlass(shape, tint, strength), content = content)
}

/** 線形の明るさ (0〜1) を画面の色の値 (sRGB) に直す。 */
private fun srgbEncode(linear: Float): Float =
    if (linear <= 0.0031308f) linear * 12.92f else 1.055f * linear.pow(1f / 2.4f) - 0.055f

/** Android 12 以降でのみ有効なコンテンツぼかし。 */
fun Modifier.blurCompat(radius: Dp): Modifier =
    if (radius > 0.5.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) this.blur(radius) else this
