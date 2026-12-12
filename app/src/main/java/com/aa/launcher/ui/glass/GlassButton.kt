package com.aa.launcher.ui.glass

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.aa.launcher.ui.theme.LocalIsDark
import com.aa.launcher.ui.theme.LocalLauncherSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/*
 * Liquid Glass のボタン。動きは bilalgursen/liquid-glass の GlassButton / GlassLayer
 * (MIT, Copyright 2026 Bilal Abdullah Gürşen。引っ張りの値はさらに Glass-HQ/liquid-glass 0.0.2 (MIT) から) を
 * Compose に移したもの。値は参考の engine.ts の SPRINGS・PULL・GLOW と同じ (px は dp として扱う)。
 * - 押すとふくらむ。縦と横を別のばねで動かすので、押した瞬間と離した瞬間に「ぷるん」と揺れる
 * - 押した場所から光がともり、離すと広がりながら消える
 * - 押したまま指を動かすと、ゴムのように少しだけ付いてきて引く向きに伸び、横は細くなる。離すとゲルのように戻る
 * 見た目は無地の背景 (設定画面) でも輪郭が分かるよう、明るい上の縁・暗い下の縁・内側の光・やわらかい影で描く (この部分は独自)。
 * 後ろの画面の層 (LocalGlassSource) があり屈折が使えるとき (Android 13 以降の試作ビルド) は、liquidGlass で後ろを曲げて写す。
 * 触っている間と戻る間だけ動き、静止中は何もしない。
 */

/** 押したときにふくらむ上限 (倍率) と、その大きさの上限。大きなボタンでも縁が 6dp までしか出ない。 */
private const val PRESS_SCALE = 1.08f
private val MAX_GROW = 6.dp

// ばね (参考の SPRINGS: omega と zeta → stiffness = omega², dampingRatio = zeta)
private val PressSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 16f * 16f)
private val SwellXSpring = spring<Float>(dampingRatio = 0.42f, stiffness = 17f * 17f)
private val SwellYSpring = spring<Float>(dampingRatio = 0.34f, stiffness = 12f * 12f)

// 引っ張り (参考の PULL)。離すと約 0.5 秒で戻り、ゲルのように行き過ぎる (bounce 0.42 → 減衰比 0.58)
private const val PULL_SMALL_UNTIL = 72f
private const val PULL_SMALL_REACH = 4f
private const val PULL_SMALL_REACH_PER_PX = 0.15f
private const val PULL_REACH = 3f
private const val PULL_REACH_PER_PX = 0.04f
private const val PULL_REACH_MAX = 10f
private const val PULL_RESISTANCE = 0.55f
private const val PULL_FOLLOW = 0.18f
private const val PULL_FOLLOW_PER_PX = 5e-4f
private const val PULL_STRETCH = 0.5f
private const val PULL_SMALL_STRETCH_MAX = 0.2f
private const val PULL_STRETCH_MAX = 0.12f
private val ReleaseSpring = spring<Float>(dampingRatio = 0.58f, stiffness = (2f * PI.toFloat() / 0.5f).let { it * it })

// 押したときの光 (参考の GLOW / GLOW_SMALL)。届く範囲と、消えながら広がる量はボタンの高さに対する倍率
private const val GLOW_REACH = 1.65f
private const val GLOW_SPREAD = 3f
private const val GLOW_SMALL_REACH = 0.7f
private const val GLOW_SMALL_SPREAD = 0.7f
private const val GLOW_HOLD_MS = 200L

/** 参考の rubberBand: 引くほど重くなるゴム。どれだけ引いても [limit] を超えない。 */
private fun rubberBand(offset: Float, limit: Float, resistance: Float): Float {
    if (limit <= 0f) return 0f
    return sign(offset) * limit * (1f - 1f / ((abs(offset) * resistance) / limit + 1f))
}

/** ボタン 1 つ分の動き。値は描画 (graphicsLayer と描画) の中だけで読むので、動いても再コンポーズしない。 */
private class GlassMotion {
    val press = Animatable(0f)
    val swellX = Animatable(0f)
    val swellY = Animatable(0f)
    val pullX = Animatable(0f)
    val pullY = Animatable(0f)
    val light = Animatable(0f)
    val spread = Animatable(0f)
    var lightAt = Offset.Zero
    private var pressedAt = 0L
    private var lightJob: Job? = null
    private var pullJobX: Job? = null
    private var pullJobY: Job? = null

    fun down(scope: CoroutineScope, at: Offset, reduceMotion: Boolean) {
        lightAt = at
        pressedAt = SystemClock.uptimeMillis()
        lightJob?.cancel()
        lightJob = scope.launch {
            spread.snapTo(0f)
            light.animateTo(1f, tween(70))
        }
        if (reduceMotion) return
        scope.launch { press.animateTo(1f, PressSpring) }
        scope.launch { swellX.animateTo(1f, SwellXSpring) }
        scope.launch { swellY.animateTo(1f, SwellYSpring) }
    }

    /** 指の動きに付いていく (ばねは行き過ぎない。大きいボタンほど重い)。 */
    fun pullTo(scope: CoroutineScope, x: Float, y: Float, longerSide: Float) {
        val seconds = PULL_FOLLOW + PULL_FOLLOW_PER_PX * longerSide
        val stiffness = (2f * PI.toFloat() / seconds).let { it * it }
        val follow = spring<Float>(dampingRatio = 1f, stiffness = stiffness)
        pullJobX?.cancel()
        pullJobY?.cancel()
        pullJobX = scope.launch { pullX.animateTo(x, follow) }
        pullJobY = scope.launch { pullY.animateTo(y, follow) }
    }

    fun up(scope: CoroutineScope) {
        val held = SystemClock.uptimeMillis() - pressedAt
        lightJob?.cancel()
        lightJob = scope.launch {
            if (held < GLOW_HOLD_MS) delay(GLOW_HOLD_MS - held)
            launch { spread.animateTo(1f, tween(650, easing = LinearOutSlowInEasing)) }
            light.animateTo(0f, tween(480))
        }
        pullJobX?.cancel()
        pullJobY?.cancel()
        scope.launch { press.animateTo(0f, PressSpring) }
        scope.launch { swellX.animateTo(0f, SwellXSpring) }
        scope.launch { swellY.animateTo(0f, SwellYSpring) }
        scope.launch { pullX.animateTo(0f, ReleaseSpring) }
        scope.launch { pullY.animateTo(0f, ReleaseSpring) }
    }
}

/**
 * Liquid Glass のボタン。
 *
 * @param onClick null ならボタンではなく、触ると動くだけのガラス (バージョン画面の名前の後ろなど)
 * @param tint 指定すると色付きのガラス (強調したいボタン)。文字色は呼び出し側で白などにする
 * @param frosted 色の多い絵の上に文字を載せるときの、暗めのすりガラス (白い文字が読めるように)
 * @param pull 押したまま引っ張れるか (スクロールの中では縦の引っ張りはスクロールが優先される)
 */
@Composable
fun GlassButton(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    tint: Color = Color.Unspecified,
    frosted: Boolean = false,
    pull: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val settings = LocalLauncherSettings.current
    val dark = LocalIsDark.current || frosted
    val reduceMotion = settings.reduceMotion
    val source = LocalGlassSource.current
    // 後ろを曲げて写せるとき (後ろの画面の層があり、Android 13 以降の試作ビルド)
    val lens = source != null && Build.VERSION.SDK_INT >= 33 && RefractionSupport.available && !settings.reduceTransparency
    val motion = remember { GlassMotion() }
    val scope = rememberCoroutineScope()
    val click by rememberUpdatedState(onClick)
    val tinted = tint.isSpecified
    val contrast = settings.increaseContrast

    // 屈折で写すときのガラスの設定 (ぼかしの強さ = frost)。塗りは下の描画で足すので、ここでは薄くする
    val lensParams = GlassParams(
        dark = dark,
        opacity = (if (frosted) 0.8f else 0.3f) * 0.25f,
        increaseContrast = contrast,
        refraction = true,
    )

    val semantics = if (onClick != null) {
        Modifier.semantics(mergeDescendants = true) {
            role = Role.Button
            // 引数の onClick と区別するため、受け手を明示して呼ぶ
            if (enabled) this.onClick(label = null, action = { click?.invoke(); true }) else disabled()
        }
    } else {
        Modifier
    }

    // 指の位置は変形 (graphicsLayer) の前の座標で読む。ボタンが動いても指との位置関係がずれない
    val touch = Modifier.pointerInput(enabled, pull, reduceMotion) {
        if (!enabled) return@pointerInput
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown()
            if (click != null) down.consume()
            motion.down(scope, down.position, reduceMotion)
            var clicked = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.changedToUp()) {
                    val p = change.position
                    val inside = p.x >= -slop && p.y >= -slop && p.x <= size.width + slop && p.y <= size.height + slop
                    if (inside && click != null) {
                        change.consume()
                        clicked = true
                    }
                    break
                }
                if (pull && !reduceMotion) {
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val longer = max(w, h) / density
                    val small = longer <= PULL_SMALL_UNTIL
                    // 小さいボタンは押した場所から、大きいボタンは指が縁の外に出た分だけ付いてくる
                    val dx: Float
                    val dy: Float
                    if (small) {
                        dx = change.position.x - down.position.x
                        dy = change.position.y - down.position.y
                    } else {
                        dx = when {
                            change.position.x < 0f -> change.position.x
                            change.position.x > w -> change.position.x - w
                            else -> 0f
                        }
                        dy = when {
                            change.position.y < 0f -> change.position.y
                            change.position.y > h -> change.position.y - h
                            else -> 0f
                        }
                    }
                    val limitDp = if (small) {
                        PULL_SMALL_REACH + PULL_SMALL_REACH_PER_PX * longer
                    } else {
                        min(PULL_REACH_MAX, PULL_REACH + PULL_REACH_PER_PX * longer)
                    }
                    val limit = limitDp * density
                    motion.pullTo(scope, rubberBand(dx, limit, PULL_RESISTANCE), rubberBand(dy, limit, PULL_RESISTANCE), longer)
                }
                // 親 (スクロールなど) が指の動きを使ったら、押すのをやめる
                val final = awaitPointerEvent(PointerEventPass.Final)
                if (final.changes.any { it.id == down.id && it.isConsumed }) break
            }
            motion.up(scope)
            if (clicked) click?.invoke()
        }
    }

    CompositionLocalProvider(LocalGlassParams provides lensParams) {
        Row(
            modifier
                .then(semantics)
                .then(touch)
                .alpha(if (enabled) 1f else 0.45f)
                .graphicsLayer {
                    val w = size.width.coerceAtLeast(1f)
                    val h = size.height.coerceAtLeast(1f)
                    val grow = MAX_GROW.toPx() * 2f
                    val maxX = min(PRESS_SCALE, 1f + grow / w) - 1f
                    val maxY = min(PRESS_SCALE, 1f + grow / h) - 1f
                    val press = motion.press.value
                    var sx = 1f + maxX * (0.5f * motion.swellX.value + 0.5f * press)
                    var sy = 1f + maxY * (0.5f * motion.swellY.value + 0.5f * press)
                    // 引く向きに伸び、横は伸びの平方根で細くなる
                    val px = motion.pullX.value
                    val py = motion.pullY.value
                    if (px != 0f || py != 0f) {
                        val cap = if (max(w, h) / density <= PULL_SMALL_UNTIL) PULL_SMALL_STRETCH_MAX else PULL_STRETCH_MAX
                        val ex = 1f + min(cap, PULL_STRETCH * abs(px) / w)
                        val ey = 1f + min(cap, PULL_STRETCH * abs(py) / h)
                        sx *= ex / sqrt(ey)
                        sy *= ey / sqrt(ex)
                    }
                    scaleX = sx
                    scaleY = sy
                    translationX = px
                    translationY = py
                }
                .then(if (lens) Modifier.liquidGlass(shape, rim = false) else Modifier)
                .drawWithCache {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    val path = outline.toPath()
                    // やわらかい影 (ガラスの外側だけに数段重ねる。ぼかしを使わないので軽い)
                    val shadows = listOf(1f, 2.5f, 4.5f).mapIndexed { i, e ->
                        val ex = e.dp.toPx()
                        val o = shape.createOutline(Size(size.width + ex * 2, size.height + ex * 2), layoutDirection, this).toPath()
                        Triple(o, Offset(-ex, -ex + ex * 0.6f), (if (dark) floatArrayOf(0.22f, 0.13f, 0.07f) else floatArrayOf(0.05f, 0.035f, 0.02f))[i])
                    }
                    val fillTop: Color
                    val fillBottom: Color
                    when {
                        tinted -> {
                            val a = if (lens) 0.88f else 1f
                            fillTop = lerp(tint, Color.White, 0.22f).copy(alpha = a)
                            fillBottom = tint.copy(alpha = a)
                        }
                        frosted -> {
                            // 絵の上: 屈折で写すときはぼかした絵に薄い白、写せないときは暗い膜で文字を読みやすくする
                            fillTop = if (lens) Color.White.copy(alpha = 0.14f) else Color(0xFF1A1F33).copy(alpha = 0.42f)
                            fillBottom = if (lens) Color.White.copy(alpha = 0.05f) else Color(0xFF1A1F33).copy(alpha = 0.30f)
                        }
                        dark -> {
                            fillTop = Color.White.copy(alpha = if (lens) 0.10f else 0.17f)
                            fillBottom = Color.White.copy(alpha = if (lens) 0.04f else 0.08f)
                        }
                        else -> {
                            fillTop = Color.White.copy(alpha = if (lens) 0.35f else 0.82f)
                            fillBottom = Color(0xFFE4E4EA).copy(alpha = if (lens) 0.25f else 0.80f)
                        }
                    }
                    val fill = Brush.verticalGradient(listOf(fillTop, fillBottom))
                    val sheen = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = if (dark || tinted) 0.14f else 0.35f), Color.Transparent),
                        endY = size.height * 0.5f,
                    )
                    val rimWidth = (if (contrast) 1.5f else 1f).dp.toPx()
                    val rim = Brush.linearGradient(
                        0f to Color.White.copy(alpha = if (dark || tinted) 0.5f else 0.95f),
                        0.5f to Color.White.copy(alpha = 0f),
                        1f to if (dark || tinted) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.10f),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    val hairline = if (!dark && !tinted) Color.Black.copy(alpha = if (contrast) 0.22f else 0.08f) else null
                    val glowWidth = 5.dp.toPx()
                    val innerGlow = Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.18f),
                        0.5f to Color.Transparent,
                        1f to Color.White.copy(alpha = 0.08f),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    val small = max(size.width, size.height) / density <= PULL_SMALL_UNTIL
                    val reach = if (small) GLOW_SMALL_REACH else GLOW_REACH
                    val spreadAmount = if (small) GLOW_SMALL_SPREAD else GLOW_SPREAD
                    val lightAlpha = if (dark || tinted) 0.30f else 0.55f
                    onDrawWithContent {
                        clipPath(path, clipOp = ClipOp.Difference) {
                            shadows.forEach { (p, at, a) ->
                                translate(at.x, at.y) { drawPath(p, Color.Black.copy(alpha = a)) }
                            }
                        }
                        clipPath(path) {
                            drawRect(fill)
                            drawRect(sheen)
                            drawPath(path, innerGlow, style = Stroke(width = glowWidth))
                            val l = motion.light.value
                            if (l > 0.001f) {
                                val radius = size.height * (reach + spreadAmount * motion.spread.value)
                                drawCircle(
                                    Brush.radialGradient(
                                        listOf(Color.White.copy(alpha = lightAlpha * l), Color.White.copy(alpha = 0f)),
                                        center = motion.lightAt,
                                        radius = radius.coerceAtLeast(1f),
                                    ),
                                    radius = radius,
                                    center = motion.lightAt,
                                )
                            }
                        }
                        drawPath(path, rim, style = Stroke(width = rimWidth))
                        hairline?.let { drawPath(path, it, style = Stroke(width = 0.5.dp.toPx())) }
                        drawContent()
                    }
                }
                .padding(contentPadding),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}
