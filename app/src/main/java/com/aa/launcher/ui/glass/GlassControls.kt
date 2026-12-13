package com.aa.launcher.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.aa.launcher.ui.theme.IosColors
import com.aa.launcher.ui.theme.LocalIsDark
import com.aa.launcher.ui.theme.LocalLauncherSettings
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Liquid Glass のスイッチとスライダー。bilalgursen/liquid-glass の controls/Switch.tsx・RangeSlider.tsx と
 * controls/glass (physics.ts・draw.ts・runtime.ts のレンズのシェーダ) を Compose と AGSL に移したもの
 * (MIT, Copyright 2026 Bilal Abdullah Gürşen)。寸法・ばね・レンズの値は参考と同じ (設計単位をそのまま使い、高さから dp に換算)。
 * - つまみは止まっている間は白い板。押す・動かすと透明なガラスのレンズにふくらみ、下の線 (トラック) を縁で曲げ、色を少し分けて写す
 * - スイッチ: タップで切り替え、つまみを引っ張って動かせる。はじくと向きで決まる
 * - スライダー: つまみ以外を押すとそこへ移る。動かす速さに合わせてレンズが横に伸びて縦に縮む
 * レンズは Android 13 以降で RenderEffect + AGSL (トラックを層に描いて、その層にシェーダをかける。画像をシェーダから直接読まない)。
 * それより前の端末やシェーダが使えないときは、同じ動きで、曲げずに板とレンズの形だけを描く。
 * 触っている間と動きが止まるまでだけフレームを回し、止まったら何もしない。
 */

// ---- 参考の physics.ts ----------------------------------------------------------

private class Spring(var x: Float, var v: Float = 0f)

/** 減衰ばねを dt 秒進める (omega = 速さ、zeta = 減衰比、1 で行き過ぎない)。まだ動いていれば true。 */
private fun stepSpring(s: Spring, target: Float, omega: Float, zeta: Float, dt: Float): Boolean {
    val d = s.x - target
    if (zeta > 0.9995f) {
        val b = s.v + omega * d
        val e = exp(-omega * dt)
        s.x = target + (d + b * dt) * e
        s.v = (s.v - omega * b * dt) * e
    } else {
        val wd = omega * sqrt(1f - zeta * zeta)
        val b = (s.v + zeta * omega * d) / wd
        val e = exp(-zeta * omega * dt)
        val c = cos(wd * dt)
        val sn = sin(wd * dt)
        val x = (d * c + b * sn) * e
        s.x = target + x
        s.v = e * wd * (b * c - d * sn) - zeta * omega * x
    }
    val settled = abs(s.x - target) < 5e-4f * max(1f, abs(target)) && abs(s.v) < 0.005f
    if (settled) {
        s.x = target
        s.v = 0f
    }
    return !settled
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun saturate(v: Float) = v.coerceIn(0f, 1f)

/** 止まっている白い板の影の濃さ (参考のレンズの影に対する倍率)。 */
private const val REST_SHADOW = 1.8f

/** 押す動きのばね (参考の PRESS: omega 16, zeta 0.6)。 */
private const val PRESS_OMEGA = 16f
private const val PRESS_ZETA = 0.6f

/** レンズの光学的な値 (設計単位。参考の sliderOptics)。ぼかしの値は使わない (ミップマップがないため)。 */
private data class Optics(
    val refraction: Float,
    val restRefraction: Float,
    val bevelWidth: Float,
    val cornerRadius: Float,
    val magnification: Float,
    val dispersion: Float,
    val rimIntensity: Float,
    val topReflection: Float,
    val innerShading: Float,
    val causticStrength: Float,
    val shadowOpacity: Float,
    val shadowSoftness: Float,
    val shadowOffset: Float,
) {
    /** 120 単位のレンズ向けの値を、別の高さのレンズに合わせる (参考の scaleOptics)。 */
    fun scaled(k: Float) = copy(
        refraction = refraction * k,
        restRefraction = restRefraction * k,
        bevelWidth = bevelWidth * k,
        shadowSoftness = shadowSoftness * k,
        shadowOffset = shadowOffset * k,
    )
}

private val SliderOptics = Optics(
    refraction = 37f,
    restRefraction = 6f,
    bevelWidth = 62f,
    cornerRadius = 126f,
    magnification = 0f,
    dispersion = 0.12f,
    rimIntensity = 0.55f,
    topReflection = 0.3f,
    innerShading = 0.1f,
    causticStrength = 0.08f,
    shadowOpacity = 0.12f,
    shadowSoftness = 34f,
    shadowOffset = 22f,
)

/** いまのレンズの形と見え方 (設計単位。位置はキャンバスの左上から)。 */
private class LensState {
    var x = 0f
    var y = 0f
    var hx = 1f
    var hy = 1f
    var radius = 0f
    var bevel = 2f
    var refract = 0f
    var mag = 0f
    var disp = 0f
    var frost = 1f
    var rim = 0f
    var caustic = 0f
    var inner = 0f
    var topRefl = 0f
    var shadowOpacity = 0f
    var shadowSoftness = 1f
    var shadowOffset = 0f
    var stretchX = 1f
    var stretchY = 1f
    var shiftX = 0f
}

/**
 * 止まっている小さな板と、押したときの大きなレンズの間を補間する (参考の pressedLens)。
 * 参考は止まっている白い板に影を付けないが (灰色の面に置くため)、設定の行は白いので輪郭が消える。
 * そこで止まっている間も影を落とし (REST_SHADOW 倍)、レンズになるにつれて参考と同じ濃さに戻す (このランチャーの調整)。
 */
private fun LensState.pressed(press: Float, restW: Float, restH: Float, lensW: Float, lensH: Float, frostAtRest: Float, o: Optics) {
    val p = press.coerceIn(-0.12f, 1.15f)
    val pc = saturate(press)
    hx = lerp(restW / 2f, lensW / 2f, p)
    hy = lerp(restH / 2f, lensH / 2f, p)
    frost = frostAtRest * (1f - pc)
    val clear = 1f - frost
    radius = min(lerp(restH / 2f, o.cornerRadius, pc), min(hx, hy) - 1f)
    bevel = max(lerp(restH * 0.42f, o.bevelWidth, pc), 2f)
    refract = lerp(o.restRefraction, o.refraction, pc) * lerp(0.06f, 1f, clear)
    mag = o.magnification * pc
    disp = o.dispersion * clear
    rim = o.rimIntensity * lerp(0.04f, 1f, clear)
    caustic = o.causticStrength * clear
    inner = o.innerShading * clear
    topRefl = o.topReflection * clear
    shadowOpacity = o.shadowOpacity * lerp(0.55f, 1f, pc) * lerp(REST_SHADOW, 1f, clear)
    shadowSoftness = o.shadowSoftness * lerp(0.6f, 1f, pc)
    shadowOffset = o.shadowOffset * lerp(0.5f, 1f, pc)
}

// ---- 色 (参考の tokens.ts を、このランチャーの設定の行に合わせたもの) -----------------------------

private val FrostCenter = Color(0xFFFFFFFF)
private val FrostEdge = Color(0xFFE9EBEF)

private fun trackColor(dark: Boolean) = if (dark) Color(0xFF39393D) else Color(0xFFDCDCE1)

/** レンズが何も描かれていない所を写すときの色 (コントロールが載っている面 = 設定の行の色)。 */
private fun surfaceColor(dark: Boolean) = if (dark) Color(0xFF1C1C1E) else Color.White

// ---- レンズのシェーダ ------------------------------------------------------------

/** スイッチとスライダーのレンズを使えるか (Android 13 以降。シェーダの作成に失敗したら以後は使わない)。 */
private object ControlLensSupport {
    @Volatile
    private var failed = false

    val available: Boolean get() = !failed && Build.VERSION.SDK_INT >= 33

    @RequiresApi(33)
    fun createOrNull(): ControlLens? {
        if (!available) return null
        return runCatching { ControlLens() }.getOrElse {
            Log.w("LiquidGlass", "control lens disabled", it)
            failed = true
            null
        }
    }
}

/**
 * 参考の runtime.ts のレンズのシェーダを AGSL に移したもの。トラックを描いた層 (content) に RenderEffect としてかけ、
 * レンズの外はトラックと影、レンズの中は曲げて色を分けたトラック・上の映り込み・白い板 (frost)・内側の陰・縁の光を描く。
 * 参考との違い: ミップマップのぼかしと指の位置の光はない (タッチには「指が上にある」状態がない)。fwidth の代わりに 0.75 画素で縁をなめらかにする。
 */
@RequiresApi(33)
private class ControlLens {
    private val shader = RuntimeShader(SOURCE)

    fun effect(l: LensState, unitPx: Float, widthPx: Float, heightPx: Float, surface: Color): androidx.compose.ui.graphics.RenderEffect {
        val s = shader
        s.setFloatUniform("uSize", widthPx, heightPx)
        s.setFloatUniform("uUnit", unitPx)
        s.setFloatUniform("uDevicePx", 1f / unitPx)
        s.setFloatUniform("uCenter", l.x, l.y)
        s.setFloatUniform("uStretch", l.stretchX, l.stretchY)
        s.setFloatUniform("uHalf", l.hx, l.hy)
        s.setFloatUniform("uRadius", l.radius)
        s.setFloatUniform("uBevel", l.bevel)
        s.setFloatUniform("uRefract", l.refract)
        s.setFloatUniform("uShift", l.shiftX, 0f)
        s.setFloatUniform("uMag", l.mag)
        s.setFloatUniform("uDisp", l.disp)
        s.setFloatUniform("uSurface", surface.red, surface.green, surface.blue)
        s.setFloatUniform("uTopRefl", l.topRefl)
        s.setFloatUniform("uFrostCenter", FrostCenter.red, FrostCenter.green, FrostCenter.blue)
        s.setFloatUniform("uFrostEdge", FrostEdge.red, FrostEdge.green, FrostEdge.blue)
        s.setFloatUniform("uFrost", l.frost)
        s.setFloatUniform("uInner", l.inner)
        s.setFloatUniform("uRim", l.rim)
        s.setFloatUniform("uCaustic", l.caustic)
        s.setFloatUniform("uShSoft", l.shadowSoftness)
        s.setFloatUniform("uShOff", l.shadowOffset)
        s.setFloatUniform("uShOp", l.shadowOpacity)
        return RenderEffect.createRuntimeShaderEffect(s, "content").asComposeRenderEffect()
    }

    companion object {
        const val SOURCE = """
uniform shader content;
uniform float2 uSize;
uniform float uUnit;
uniform float uDevicePx;
uniform float2 uCenter;
uniform float2 uStretch;
uniform float2 uHalf;
uniform float uRadius;
uniform float uBevel;
uniform float uRefract;
uniform float2 uShift;
uniform float uMag;
uniform float uDisp;
uniform float3 uSurface;
uniform float uTopRefl;
uniform float3 uFrostCenter;
uniform float3 uFrostEdge;
uniform float uFrost;
uniform float uInner;
uniform float uRim;
uniform float uCaustic;
uniform float uShSoft;
uniform float uShOff;
uniform float uShOp;

// GLSL の smoothstep と同じ式 (端の値が逆順でも使えるように自前で書く)
float ss(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * (3.0 - 2.0 * t);
}

// レンズ (角丸四角) からの距離。内側が負
float sdLens(float2 l) {
    float2 q = abs(l) - uHalf + float2(uRadius);
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uRadius;
}

// 縁の面取りの高さ (縁で 0、平らな真ん中で 1)
float heightAt(float2 l) {
    float t = clamp(-sdLens(l) / uBevel, 0.0, 1.0);
    float a = 1.0 - pow(t, 0.7142857);
    return sqrt(max(1.0 - a * a, 0.0));
}

// 設計単位の位置の色 (層の外は端の色)
float4 back(float2 at) {
    float2 q = clamp(at * uUnit, float2(0.5), uSize - float2(0.5));
    return float4(content.eval(q));
}

half4 main(float2 coord) {
    float2 p = coord / uUnit;
    float4 base = float4(content.eval(coord));
    float2 local = (p - uCenter) / uStretch;
    float dist = sdLens(local);

    // レンズの影 (近くの濃い影と、広い薄い影)。キャンバスの端では消す
    float dNear = sdLens(local - float2(0.0, uShOff));
    float dFar = sdLens(local - float2(0.0, uShOff * 1.6));
    float sh = ((1.0 - ss(-6.0, uShSoft, dNear)) * uShOp + (1.0 - ss(-10.0, uShSoft * 1.5, dFar)) * uShOp)
        * (ss(-0.1, 0.9, local.y / uHalf.y) * 0.92 + 0.08);
    float border = min(min(coord.x, coord.y), min(uSize.x - coord.x, uSize.y - coord.y));
    sh = clamp(sh * ss(-4.0, 14.0, dist), 0.0, 0.85) * ss(0.0, 14.0, border);
    float keep = pow(clamp(1.0 - sh, 0.0, 1.0), 0.4545454);
    float4 outside = float4(base.rgb * keep, base.a + (1.0 - base.a) * (1.0 - keep));

    float aa = uDevicePx * 0.75;
    float mask = ss(aa, -aa, dist);
    if (mask <= 0.0) return half4(outside);

    // 面の向き (面取りの高さの傾き)
    float h = heightAt(local);
    float hx = heightAt(local + float2(1.25, 0.0));
    float hy = heightAt(local + float2(0.0, 1.25));
    float3 normal = normalize(float3(-(float2(hx - h, hy - h) / 1.25) * 42.0, 1.0));
    float depth = clamp(1.0 - h, 0.0, 1.0);
    float edge = ss(uBevel * 0.35, 0.0, -dist);
    float2 slope = float2(sdLens(local + float2(1.25, 0.0)) - dist, sdLens(local + float2(0.0, 1.25)) - dist);
    float2 dir = dot(slope, slope) > 0.0 ? normalize(slope) : float2(0.0);

    // 屈折と色の分散 (何も描かれていない所は面の色)
    float2 refr = -(dir * uRefract) * pow(edge, 1.6);
    float2 origin = uCenter + uShift;
    float2 mag = local * (1.0 / (uMag * h + 1.0));
    float disp = uDisp * 0.35;
    float4 tR = back(origin + mag + refr * (1.0 + disp));
    float4 tG = back(origin + mag + refr);
    float4 tB = back(origin + mag + refr * (1.0 - disp));
    float3 glass = float3(
        tR.r + (1.0 - tR.a) * uSurface.r,
        tG.g + (1.0 - tG.a) * uSurface.g,
        tB.b + (1.0 - tB.a) * uSurface.b);

    // 上の映り込み
    float nx = local.x / uHalf.x;
    float refl = ss(0.75, -0.05, local.y / uHalf.y) * (nx * -0.12 + 1.0) * uTopRefl * 0.6 + 0.02;
    glass *= pow(clamp(float3(1.0) - float3(1.0, 1.0, 0.72) * refl, 0.0, 1.0), float3(0.4545454));

    // 止まっているときの白い板
    glass = mix(glass, mix(uFrostCenter, uFrostEdge, pow(depth, 1.6)), uFrost);

    // 内側の陰
    float up = clamp(-dir.y, 0.0, 1.0);
    float left = clamp(-dir.x, 0.0, 1.0);
    float right = clamp(dir.x, 0.0, 1.0);
    float down = clamp(dir.y, 0.0, 1.0);
    glass *= pow(clamp(1.0 - ss(uBevel * -0.19, uBevel * -0.024, dist) * (up + left * 0.6 + right * 0.3 + down * 0.15) * uInner * 2.2, 0.0, 1.0), 0.4545454);
    glass *= pow(clamp(1.0 - ss(uBevel * -0.73, uBevel * -0.13, dist) * left * uInner * 2.0, 0.0, 1.0), 0.4545454);
    float band = (dist + uBevel * 0.45) / (uBevel * 0.26);
    glass *= pow(clamp(1.0 - exp(-band * band) * (right * 0.9 + up * 0.5 + left * 0.4 + down * 0.3) * uInner * 1.5, 0.0, 1.0), 0.4545454);

    // 縁の光とフレネル
    float3 rimCol = mix(float3(1.0), mix(float3(0.82, 0.9, 1.08), float3(1.2, 0.95, 0.78), ss(0.1, -0.5, nx)), down * 0.6);
    rimCol = mix(rimCol, float3(0.12, 0.6, 1.2), left * 0.85);
    float rimW = max(uDevicePx * 1.1, 1.0);
    float ly = local.y / 30.0;
    float rimShape = right * right * exp(-ly * ly) * 0.9 + down * down * 0.2 + left * left * 0.55;
    float fres = pow(clamp(1.0 - normal.z, 0.0, 1.0), 6.0) * right * 0.02;
    glass += rimCol * (ss(rimW * 1.6, 0.0, abs(dist + rimW * 1.8)) * rimShape * uRim + fres);

    // 集光 (下側の明るい帯)
    glass += float3(1.0, 0.92, 0.86) * (ss(0.72, 0.98, depth) * down * uCaustic);

    float4 col = mix(outside, float4(clamp(glass, 0.0, 1.0), 1.0), mask);
    return half4(col);
}
"""
    }
}

// ---- フレームを回す仕組み (動いている間だけ) ---------------------------------------------------

private class FrameDriver {
    /** 描画で読む。進めるたびに描き直される。 */
    val frame = mutableLongStateOf(0L)
    val signal = Channel<Unit>(Channel.CONFLATED)

    fun wake() {
        signal.trySend(Unit)
    }
}

/** [step] (経過秒) が true を返す間だけ毎フレーム進める。止まったら次に起こされるまで何もしない。 */
@Composable
private fun rememberFrameDriver(step: (Float) -> Boolean): FrameDriver {
    val driver = remember { FrameDriver() }
    val currentStep by rememberUpdatedState(step)
    LaunchedEffect(driver) {
        for (signal in driver.signal) {
            var last = androidx.compose.runtime.withFrameNanos { it }
            while (true) {
                val now = androidx.compose.runtime.withFrameNanos { it }
                val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
                last = now
                val running = currentStep(dt)
                driver.frame.longValue++
                if (!running) break
            }
        }
    }
    return driver
}

// ---- 描画 (レンズと、使えないときの代わり) ------------------------------------------------

/**
 * トラックとレンズを描く。キャンバスはコントロールの外側に margin (設計単位) だけ広い (押したレンズと影がはみ出すため)。
 * レンズが使えるときはトラックを層に描いてシェーダをかけ、使えないときは曲げずに板とレンズの形を描く。
 */
private fun DrawScope.drawGlassControl(
    lensShader: Any?,
    layer: GraphicsLayer?,
    unitPx: Float,
    marginLeft: Float,
    marginTop: Float,
    canvasW: Float,
    canvasH: Float,
    lens: LensState,
    surface: Color,
    dark: Boolean,
    drawTrack: DrawScope.() -> Unit,
) {
    val left = (marginLeft * unitPx).roundToInt()
    val top = (marginTop * unitPx).roundToInt()
    if (Build.VERSION.SDK_INT >= 33 && lensShader is ControlLens && layer != null) {
        val w = ceil(canvasW * unitPx).toInt().coerceAtLeast(1)
        val h = ceil(canvasH * unitPx).toInt().coerceAtLeast(1)
        layer.record(size = IntSize(w, h)) { drawTrack() }
        layer.topLeft = IntOffset(-left, -top)
        layer.renderEffect = lensShader.effect(lens, unitPx, w.toFloat(), h.toFloat(), surface)
        drawLayer(layer)
        return
    }
    translate(-left.toFloat(), -top.toFloat()) {
        drawTrack()
        drawLensFallback(lens, unitPx, dark)
    }
}

/** レンズが使えない端末の板とレンズ: 影、白い板 (frost の分)、透明になったときの薄い光と縁。 */
private fun DrawScope.drawLensFallback(l: LensState, unitPx: Float, dark: Boolean) {
    val w = l.hx * 2f * l.stretchX * unitPx
    val h = l.hy * 2f * l.stretchY * unitPx
    val r = min(l.radius * unitPx, min(w, h) / 2f)
    val topLeft = Offset(l.x * unitPx - w / 2f, l.y * unitPx - h / 2f)
    val clear = 1f - l.frost
    // 影 (数段重ねたやわらかい影)
    if (l.shadowOpacity > 0.001f) {
        val off = l.shadowOffset * unitPx * 0.5f
        for (i in 1..3) {
            val e = i * l.shadowSoftness * unitPx * 0.12f
            drawRoundRect(
                Color.Black.copy(alpha = l.shadowOpacity * 0.45f / i),
                topLeft + Offset(-e, -e + off),
                Size(w + e * 2f, h + e * 2f),
                CornerRadius(r + e),
            )
        }
    }
    // 透明なレンズ: 下のトラックが見えるように薄い光だけを重ねる
    if (clear > 0.001f) {
        drawRoundRect(Color.White.copy(alpha = (if (dark) 0.10f else 0.18f) * clear), topLeft, Size(w, h), CornerRadius(r))
    }
    // 白い板
    if (l.frost > 0.001f) {
        drawRoundRect(
            Brush.radialGradient(
                listOf(FrostCenter, FrostCenter, FrostEdge),
                center = topLeft + Offset(w / 2f, h / 2f),
                radius = max(w, h) / 2f,
            ),
            topLeft,
            Size(w, h),
            CornerRadius(r),
            alpha = l.frost,
        )
    }
    // 縁の光 (左上が明るい)
    val rim = (l.rim / SliderOptics.rimIntensity).coerceIn(0f, 1f)
    if (rim > 0.05f) {
        drawRoundRect(
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.9f * rim),
                0.5f to Color.White.copy(alpha = 0.1f * rim),
                1f to Color.White.copy(alpha = 0.5f * rim),
                start = topLeft,
                end = topLeft + Offset(w, h),
            ),
            topLeft,
            Size(w, h),
            CornerRadius(r),
            style = Stroke(width = max(1f, unitPx * 1.2f)),
        )
    }
}

/** 参考の drawTrack: 平らなトラックと、fillEnd までの色の部分 (色の部分はトラックの高さより短くしない)。 */
private fun DrawScope.drawTrackPill(
    x: Float,
    centerY: Float,
    length: Float,
    height: Float,
    track: Color,
    trackBrush: Brush?,
    fillEnd: Float,
    accent: Color,
    fillAlpha: Float,
) {
    val r = CornerRadius(height / 2f)
    val top = centerY - height / 2f
    if (trackBrush != null) {
        drawRoundRect(trackBrush, Offset(x, top), Size(length, height), r)
        return
    }
    drawRoundRect(track, Offset(x, top), Size(length, height), r)
    if (fillEnd <= x || fillAlpha <= 0f) return
    val end = max(x + height, fillEnd)
    drawRoundRect(accent, Offset(x, top), Size(end - x, height), r, alpha = fillAlpha)
}

// ---- スイッチ (参考の Switch.tsx) ------------------------------------------------------

// 設計単位: 60 単位の高さのトラックに 51 単位の白いつまみ
private const val SW_TRACK_W = 137f
private const val SW_TRACK_H = 60f
private const val SW_KNOB_W = 81f
private const val SW_KNOB_H = 51f
private const val SW_PAD = (SW_TRACK_H - SW_KNOB_H) / 2f
private const val SW_MARGIN_X = 60f
private const val SW_MARGIN_TOP = 50f
private const val SW_MARGIN_BOTTOM = 130f
private const val SW_TRAVEL = SW_TRACK_W - SW_KNOB_W - SW_PAD * 2f
private const val SW_LENS_SCALE = 1.55f
private const val SW_REFRACTION = 26f
private const val SW_KNOB_BOUNCE = 0.3f

/** 高さ (参考の md = 28px)。幅は 137:60 の比で 64dp。 */
private val SwitchHeight = 28.dp

/** はじき: 離したときに直前 80ms で 0.11dp/ms 以上動いていたら、その向きに切り替える。 */
private const val FLICK_SPEED = 0.11f
private const val FLICK_WINDOW_MS = 80L

private val SwitchOptics = SliderOptics.scaled(SW_KNOB_H * SW_LENS_SCALE / 120f).copy(refraction = SW_REFRACTION, cornerRadius = 999f)

private class SwitchSim(on: Boolean) {
    var on = on
    val pos = Spring(if (on) 1f else 0f)
    val press = Spring(0f)
    var pressed = false
    var dragPos: Float? = null
    var reduceMotion = false
    val lens = LensState()

    fun step(dt: Float): Boolean {
        val target = dragPos ?: if (on) 1f else 0f
        if (reduceMotion) {
            pos.x = target
            pos.v = 0f
            press.x = if (pressed) 1f else 0f
            press.v = 0f
            return false
        }
        // 切り替わって動いている間は、つまみが透明なレンズにふくらむ
        val travelling = dragPos == null && abs(pos.x - target) > 0.08f
        val a = if (dragPos != null) stepSpring(pos, target, 40f, 1f, dt) else stepSpring(pos, target, 15f, 1f - SW_KNOB_BOUNCE, dt)
        val b = stepSpring(press, if (pressed || travelling) 1f else 0f, PRESS_OMEGA, PRESS_ZETA, dt)
        return a || b
    }

    fun updateLens() {
        lens.pressed(press.x, SW_KNOB_W, SW_KNOB_H, SW_KNOB_W * SW_LENS_SCALE, SW_KNOB_H * SW_LENS_SCALE, 1f, SwitchOptics)
        lens.x = SW_MARGIN_X + SW_PAD + SW_KNOB_W / 2f + pos.x * SW_TRAVEL
        lens.y = SW_MARGIN_TOP + SW_TRACK_H / 2f
        lens.stretchX = 1f
        lens.stretchY = 1f
        lens.shiftX = 0f
    }
}

/** Liquid Glass のスイッチ (IosSwitch と同じ引数)。オンの色は参考では青 (color で変えられる) だが、従来のスイッチに合わせて緑にする。 */
@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = IosColors.Green,
) {
    val dark = LocalIsDark.current
    val reduceMotion = LocalLauncherSettings.current.reduceMotion
    val accent = color
    val sim = remember { SwitchSim(checked) }
    sim.reduceMotion = reduceMotion
    val driver = rememberFrameDriver { dt -> sim.step(dt) }
    val currentChecked by rememberUpdatedState(checked)
    val onChange by rememberUpdatedState(onCheckedChange)
    // 値が変わったら (タップや外からの変更) つまみを動かし始める
    SideEffect {
        if (sim.on != checked) {
            sim.on = checked
            driver.wake()
        }
    }
    // Android 13 より前ではレンズの型に触れないよう Any? で持つ
    val lensShader: Any? = remember { if (Build.VERSION.SDK_INT >= 33) ControlLensSupport.createOrNull() else null }
    val layer = if (lensShader != null) rememberGraphicsLayer() else null
    val surface = surfaceColor(dark)
    val track = trackColor(dark)

    Spacer(
        modifier
            .size(width = SwitchHeight * (SW_TRACK_W / SW_TRACK_H), height = SwitchHeight)
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
                if (enabled) onClick(label = null, action = { onChange(!currentChecked); true }) else disabled()
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val unitPx = size.height / SW_TRACK_H
                    val startPos = if (currentChecked) 1f else 0f
                    sim.pressed = true
                    driver.wake()
                    val trail = ArrayDeque<Pair<Float, Long>>()
                    trail.addLast(down.position.x to SystemClock.uptimeMillis())
                    var moved = false
                    var canceled = false
                    var upX = down.position.x
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            canceled = true
                            break
                        }
                        val now = SystemClock.uptimeMillis()
                        if (change.changedToUp()) {
                            upX = change.position.x
                            trail.addLast(upX to now)
                            change.consume()
                            break
                        }
                        trail.addLast(change.position.x to now)
                        while (trail.size > 2 && now - trail.first().second > FLICK_WINDOW_MS) trail.removeFirst()
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!moved) {
                            if (abs(dx) >= 3.dp.toPx() && abs(dx) >= abs(dy)) {
                                moved = true
                            } else {
                                // 縦に動いた (スクロール) ときは親に任せる。親が使ったら何も切り替えない
                                if (abs(dy) > slop) {
                                    val final = awaitPointerEvent(PointerEventPass.Final)
                                    if (final.changes.any { it.id == down.id && it.isConsumed }) {
                                        canceled = true
                                        break
                                    }
                                }
                                continue
                            }
                        }
                        change.consume()
                        sim.dragPos = saturate(startPos + dx / (SW_TRAVEL * unitPx))
                        driver.wake()
                    }
                    sim.pressed = false
                    if (!canceled) {
                        val first = trail.first()
                        val span = (trail.last().second - first.second).toFloat()
                        val speed = if (span > 0f && span <= FLICK_WINDOW_MS * 2) (upX - first.first) / density / span else 0f
                        val next = when {
                            !moved -> !currentChecked
                            abs(speed) >= FLICK_SPEED -> speed > 0f
                            else -> (sim.dragPos ?: 0f) > 0.5f
                        }
                        sim.dragPos = null
                        if (next != currentChecked) onChange(next)
                    } else {
                        sim.dragPos = null
                    }
                    driver.wake()
                }
            }
            .alpha(if (enabled) 1f else 0.4f)
            .drawBehind {
                driver.frame.longValue // 動いている間は毎フレーム描き直す
                val unitPx = size.height / SW_TRACK_H
                sim.updateLens()
                drawGlassControl(
                    lensShader = lensShader,
                    layer = layer,
                    unitPx = unitPx,
                    marginLeft = SW_MARGIN_X,
                    marginTop = SW_MARGIN_TOP,
                    canvasW = SW_TRACK_W + SW_MARGIN_X * 2f,
                    canvasH = SW_TRACK_H + SW_MARGIN_TOP + SW_MARGIN_BOTTOM,
                    lens = sim.lens,
                    surface = surface,
                    dark = dark,
                ) {
                    drawTrackPill(
                        x = SW_MARGIN_X * unitPx,
                        centerY = (SW_MARGIN_TOP + SW_TRACK_H / 2f) * unitPx,
                        length = SW_TRACK_W * unitPx,
                        height = SW_TRACK_H * unitPx,
                        track = track,
                        trackBrush = null,
                        fillEnd = (SW_MARGIN_X + SW_TRACK_W) * unitPx,
                        accent = accent,
                        fillAlpha = saturate(sim.pos.x),
                    )
                }
            },
    )
}

// ---- スライダー (参考の RangeSlider.tsx) --------------------------------------------------

// 設計単位: 32 単位のトラック、止まっているつまみ 132 × 68、押したレンズ 245 × 120
private const val SL_TRACK = 32f
private const val SL_LENS_W = 245f
private const val SL_LENS_H = 120f
private const val SL_REST_W = 132f
private const val SL_REST_H = 68f
private const val SL_PRESS_LEAD = 22f
private const val SL_MARGIN_X = 80f
private const val SL_MARGIN_TOP = 80f
private const val SL_MARGIN_BOTTOM = 220f
private const val SL_SMOOTHING = 30f
private const val SL_MOTION_STRETCH = 3f

/** トラックの高さ (参考の md = 12px)。 */
private val SliderTrackHeight = 12.dp

private class SliderSim(fraction: Float) {
    var fraction = fraction
    val value = Spring(fraction)
    val press = Spring(0f)
    var stretch = 0f
    var pressed = false
    var reduceMotion = false
    var length = 1f
    val lens = LensState()

    fun step(dt: Float): Boolean {
        val pressTarget = if (pressed) 1f else 0f
        if (reduceMotion) {
            value.x = fraction
            value.v = 0f
            press.x = pressTarget
            press.v = 0f
            stretch = 0f
            return false
        }
        val moving = stepSpring(value, fraction, SL_SMOOTHING, 1f, dt)
        // 動く速さで横に伸びて縦に縮む
        val speed = value.v * length
        val target = (speed * 3e-5f * SL_MOTION_STRETCH).coerceIn(-0.04f, 0.04f)
        stretch += (target - stretch) * min(1f, dt * 18f)
        val pressing = stepSpring(press, pressTarget, PRESS_OMEGA, PRESS_ZETA, dt)
        return moving || pressing || abs(stretch) > 1e-4f
    }

    /** つまみの中心 (トラックの左端からの設計単位)。端ではレンズがはみ出さないよう内側に寄せる。 */
    fun updateLens(): Float {
        lens.pressed(press.x, SL_REST_W, SL_REST_H, SL_LENS_W, SL_LENS_H, 1f, SliderOptics)
        val pc = saturate(press.x)
        val inset = lens.hx * (1f - 0.44f * pc)
        val x = min(length - inset, max(inset, value.x * length - SL_PRESS_LEAD * pc))
        lens.x = SL_MARGIN_X + x
        lens.y = SL_MARGIN_TOP
        lens.stretchX = 1f + abs(stretch)
        lens.stretchY = 1f - abs(stretch) * 0.45f
        lens.shiftX = stretch * -60f
        return x
    }
}

/** Liquid Glass のスライダー (IosSlider と同じ引数)。trackBrush を渡すとトラックをそのブラシで描く (色相など)。 */
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    trackBrush: Brush? = null,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    onValueChangeFinished: () -> Unit = {},
) {
    val dark = LocalIsDark.current
    val reduceMotion = LocalLauncherSettings.current.reduceMotion
    val range = valueRange.endInclusive - valueRange.start
    val fraction = if (range > 0f) saturate((value - valueRange.start) / range) else 0f
    val sim = remember { SliderSim(fraction) }
    sim.reduceMotion = reduceMotion
    val driver = rememberFrameDriver { dt -> sim.step(dt) }
    SideEffect {
        if (sim.fraction != fraction) {
            sim.fraction = fraction
            driver.wake()
        }
    }
    val currentValue by rememberUpdatedState(value)
    val onChange by rememberUpdatedState(onValueChange)
    val onFinished by rememberUpdatedState(onValueChangeFinished)
    // Android 13 より前ではレンズの型に触れないよう Any? で持つ
    val lensShader: Any? = remember { if (Build.VERSION.SDK_INT >= 33) ControlLensSupport.createOrNull() else null }
    val layer = if (lensShader != null) rememberGraphicsLayer() else null
    val surface = surfaceColor(dark)
    val track = trackColor(dark)
    val unitDp = SliderTrackHeight / SL_TRACK
    val areaHeight = unitDp * SL_REST_H + 8.dp

    Spacer(
        modifier
            .fillMaxWidth()
            .height(areaHeight)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps)
                setProgress { v ->
                    onChange(v.coerceIn(valueRange.start, valueRange.endInclusive))
                    onFinished()
                    true
                }
            }
            .pointerInput(steps, valueRange) {
                val slop = viewConfiguration.touchSlop
                fun valueAt(f: Float): Float {
                    var g = saturate(f)
                    if (steps > 0) {
                        val n = steps + 1
                        g = (g * n).roundToInt() / n.toFloat()
                    }
                    return valueRange.start + g * range
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val unitPx = unitDp.toPx()
                    val areaW = size.width.toFloat()
                    val before = currentValue
                    sim.pressed = true
                    driver.wake()
                    // つまみ以外を押したら、そこへ移ってから相対的に動かす
                    val gx = sim.updateLens()
                    var start = if (range > 0f) saturate((currentValue - valueRange.start) / range) else 0f
                    if (abs(down.position.x / unitPx - gx) > sim.lens.hx + 8f) {
                        start = down.position.x / areaW
                        onChange(valueAt(start))
                    }
                    var moved = false
                    var canceled = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            canceled = true
                            break
                        }
                        if (change.changedToUp()) {
                            change.consume()
                            break
                        }
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!moved) {
                            if (abs(dx) > slop && abs(dx) >= abs(dy)) {
                                moved = true
                            } else {
                                // 縦のスクロールは親に任せる
                                val final = awaitPointerEvent(PointerEventPass.Final)
                                if (final.changes.any { it.id == down.id && it.isConsumed }) {
                                    canceled = true
                                    break
                                }
                                continue
                            }
                        }
                        change.consume()
                        onChange(valueAt(start + dx / areaW))
                    }
                    // スクロールに取られて動かしていなければ、押す前の値に戻す
                    if (canceled && !moved && before != currentValue) onChange(before)
                    sim.pressed = false
                    driver.wake()
                    onFinished()
                }
            }
            .drawBehind {
                driver.frame.longValue // 動いている間は毎フレーム描き直す
                val unitPx = unitDp.toPx()
                sim.length = max(size.width / unitPx, 1f)
                sim.updateLens()
                // 層に描くときの DrawScope の size は層 (余白込み) の大きさなので、要素の幅は先に取っておく
                val trackLength = size.width
                // トラックの中心をこの要素の縦の中央に置く (キャンバスの上の余白はその分だけ減らす)
                drawGlassControl(
                    lensShader = lensShader,
                    layer = layer,
                    unitPx = unitPx,
                    marginLeft = SL_MARGIN_X,
                    marginTop = SL_MARGIN_TOP - (size.height / 2f) / unitPx,
                    canvasW = sim.length + SL_MARGIN_X * 2f,
                    canvasH = SL_MARGIN_TOP + SL_MARGIN_BOTTOM,
                    lens = sim.lens,
                    surface = surface,
                    dark = dark,
                ) {
                    drawTrackPill(
                        x = SL_MARGIN_X * unitPx,
                        centerY = SL_MARGIN_TOP * unitPx,
                        length = trackLength,
                        height = SL_TRACK * unitPx,
                        track = track,
                        trackBrush = trackBrush,
                        fillEnd = (SL_MARGIN_X + sim.value.x * sim.length) * unitPx,
                        accent = activeColor,
                        fillAlpha = 1f,
                    )
                }
            },
    )
}
