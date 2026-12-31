package com.aa.launcher.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.asComposeRenderEffect
import com.aa.launcher.BuildConfig
import com.aa.launcher.ui.tuning.LiquidTuning
import kotlin.math.sqrt

/** 効果を決める値。同じなら前回の RenderEffect を使い回す。 */
internal data class EffectKey(
    val originX: Float,
    val originY: Float,
    val width: Float,
    val height: Float,
    val r0: Float,
    val r1: Float,
    val r2: Float,
    val r3: Float,
    val bendHeight: Float,
    val bendAmount: Float,
    val split: Float,
    val heavyOffset: Float,
    val heavyMix: Float,
    val edgeClear: Float,
    val edgeLight: Float,
    val blurRadius: Float,
    /** 光の向き (Dev-Dev 版の新しいシェーダだけが使う。正規化済み、z は画面の手前向き)。 */
    val lightX: Float = 0f,
    val lightY: Float = 0f,
    val lightZ: Float = 1f,
)

/** 屈折の試作を使えるかどうか (API 33 の確認より前に呼べるよう、GlassRefraction の外に置く)。 */
internal object RefractionSupport {
    private const val TAG = "LiquidGlass"

    /**
     * 試作は標準版 (ノッチなし) の debug ビルドと Dev-Dev 版で有効。公開版と Island 版はこれまでの描き方のまま。
     * シェーダの作成に失敗したら、以後これまでの描き方に戻す。
     */
    @Volatile
    private var enabled: Boolean = (BuildConfig.DEBUG || BuildConfig.DEV_DEV) && !BuildConfig.DYNAMIC_ISLAND

    /** この端末・ビルドで屈折を使えるか (設定のスイッチの表示にも使う)。 */
    val available: Boolean get() = enabled && Build.VERSION.SDK_INT >= 33

    @RequiresApi(33)
    fun createOrNull(): GlassRefraction? {
        if (!available) return null
        return runCatching { GlassRefraction() }.getOrElse {
            Log.w(TAG, "refraction disabled", it)
            enabled = false
            null
        }
    }
}

/**
 * Liquid Glass の「縁の屈折」と「色の分散」(試作)。Android 13 以降の RenderEffect + AGSL で描く。
 *
 * ガラスの後ろにあるものを GraphicsLayer に描き、その層に RenderEffect (ぼかし → レンズ) をかける。
 * 画像をシェーダから直接読む方式 (BitmapShader) は、実機 (REDMAGIC) でガラスが黒くなり、画面全体の描き直しが
 * 止まって残像が出たため使わない。層に描いてから効果をかけるのは Kyant0/AndroidLiquidGlass と同じ方式で、
 * Android のシステム UI のぼかしと同じ仕組み (RenderNode の RenderEffect) を使う。
 *
 * 2 つの公開プロジェクトの考え方を組み合わせ、このランチャーの良いところはそのまま残している:
 * - 角丸四角の距離関数 (SDF) とその勾配、縁の円弧カーブ、内側へ曲げる向き、層に描いて効果をかける方式は
 *   Kyant0/AndroidLiquidGlass (Apache License 2.0, Copyright 2025 Kyant) に基づく。
 * - 色の分散は bilalgursen/liquid-glass (MIT, Copyright 2026 Bilal Abdullah Gürşen) の 3 回読み (R/G/B をずらす)。
 *   Kyant 版の 7 回読みより軽く、ぼかした背景では見分けが付かない。
 * - 縁ではぼかしを弱める (bilalgursen/liquid-glass の frostEdge の考え方)。強いぼかしの上では曲がりがほとんど見えないため。
 * - 壁紙だけが後ろにあるガラス (ドック・ウィジェット・アイコンなど) は、壁紙を変えたときに 1 度だけ作る
 *   このランチャーの 2 段階ぼかし (Backdrop.light / heavy) を使い、毎フレームのぼかしはしない。
 *   層の左に light、右に heavy を並べて描き、シェーダが縁からの距離に応じて混ぜる。
 * - フィル・上部の光・内側の光・縁 (リム) はこれまでどおり Compose 側で描く。
 *
 * 効果は形や設定が変わったときだけ作り直し、位置が変わったとき (スクロール中) は層の中身を描き直すだけにする。
 */
@RequiresApi(33)
internal class GlassRefraction {
    /**
     * Dev-Dev 版は光学に基づく新しいシェーダ ([SOURCE_OPTICS]) を使う。作れなかった端末では従来のシェーダに戻す。
     */
    private val optics: Boolean
    private val shader: RuntimeShader

    init {
        val o = if (LiquidTuning.enabled) {
            runCatching { RuntimeShader(SOURCE_OPTICS) }.onFailure { Log.w("LiquidGlass", "optics shader unavailable", it) }.getOrNull()
        } else {
            null
        }
        optics = o != null
        shader = o ?: RuntimeShader(SOURCE)
    }

    private var key: EffectKey? = null
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null

    fun effect(k: EffectKey): androidx.compose.ui.graphics.RenderEffect {
        effect?.let { if (k == key) return it }
        if (optics) return opticsEffect(k)
        shader.setFloatUniform("origin", k.originX, k.originY)
        shader.setFloatUniform("size", k.width, k.height)
        shader.setFloatUniform("radii", k.r0, k.r1, k.r2, k.r3)
        shader.setFloatUniform("bendHeight", k.bendHeight.coerceAtLeast(0.001f))
        shader.setFloatUniform("bendAmount", k.bendAmount)
        shader.setFloatUniform("split", k.split)
        shader.setFloatUniform("heavyOffset", k.heavyOffset)
        shader.setFloatUniform("heavyMix", k.heavyMix)
        shader.setFloatUniform("edgeClear", k.edgeClear)
        shader.setFloatUniform("edgeLight", k.edgeLight)
        // 作った時点の uniform が効果に取り込まれるので、値を変えたら作り直す
        val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
        val combined = if (k.blurRadius > 0.5f) {
            // 先にぼかしてから曲げる (createChainEffect は inner → outer の順)
            RenderEffect.createChainEffect(lens, RenderEffect.createBlurEffect(k.blurRadius, k.blurRadius, Shader.TileMode.CLAMP))
        } else {
            lens
        }
        return combined.asComposeRenderEffect().also {
            key = k
            effect = it
        }
    }

    /**
     * 新しいシェーダの効果を作る。曲がる量 (bendAmount) は従来の「縁でいちばん大きくずれる量」なので、
     * 屈折で同じだけずれるガラスの厚みに直して渡す (縁で面がほぼ垂直のとき、ずれ ≈ 厚み × √(1 − η²) / η、η = 1/n)。
     */
    private fun opticsEffect(k: EffectKey): androidx.compose.ui.graphics.RenderEffect {
        val o = LiquidTuning.optics
        val eta = 1f / o.ior
        val thickness = k.bendAmount * eta / sqrt(1f - eta * eta)
        shader.setFloatUniform("origin", k.originX, k.originY)
        shader.setFloatUniform("size", k.width, k.height)
        shader.setFloatUniform("radii", k.r0, k.r1, k.r2, k.r3)
        shader.setFloatUniform("bendHeight", k.bendHeight.coerceAtLeast(0.001f))
        shader.setFloatUniform("thickness", thickness)
        shader.setFloatUniform("eta", eta)
        // 高コントラスト (split = 0) では色を分けない
        shader.setFloatUniform("etaR", if (k.split > 0f) 1f / o.iorRed else eta)
        shader.setFloatUniform("etaB", if (k.split > 0f) 1f / o.iorBlue else eta)
        shader.setFloatUniform("surfaceExp", o.surfaceExponent.coerceAtLeast(1.5f))
        shader.setFloatUniform("heavyOffset", k.heavyOffset)
        shader.setFloatUniform("heavyMix", k.heavyMix)
        shader.setFloatUniform("edgeClear", k.edgeClear)
        shader.setFloatUniform("edgeLight", k.edgeLight)
        shader.setFloatUniform("f0", o.fresnelF0)
        shader.setFloatUniform("light", k.lightX, k.lightY, k.lightZ)
        shader.setFloatUniform("specular", if (k.split > 0f) o.specular else o.specular * 0.5f)
        shader.setFloatUniform("specPower", o.specularPower)
        val lens = RenderEffect.createRuntimeShaderEffect(shader, "content")
        val combined = if (k.blurRadius > 0.5f) {
            RenderEffect.createChainEffect(lens, RenderEffect.createBlurEffect(k.blurRadius, k.blurRadius, Shader.TileMode.CLAMP))
        } else {
            lens
        }
        return combined.asComposeRenderEffect().also {
            key = k
            effect = it
        }
    }

    companion object {
        /**
         * Dev-Dev 版のシェーダ。従来のシェーダ ([SOURCE]) と同じ形の求め方 (角丸四角の距離と勾配) と同じ 2 段階のぼかしを使い、
         * 曲がり・色の分散・縁の光を光学の式に置き換えた:
         * - 縁の断面 h(u) = (1 − (1 − u)^p)^(1/p) の傾きから面の向き N を出す (u は縁で 0、内側で 1)
         * - 真上からの視線をスネルの法則 (refract) で曲げ、ガラスの底 (厚み) まで進んだ位置の背景を読む [物理]
         * - 色の分散: 赤・緑・青で屈折率を変える (アッベ数から) [物理]
         * - 縁の光: フレネル反射 (Schlick 近似) F = F0 + (1 − F0)(1 − cosθ)⁵ [物理]
         * - ハイライト: 光の向きと面の向きによる鏡面反射 (Blinn-Phong) [推定]
         */
        private const val SOURCE_OPTICS = """
uniform shader content;
uniform float2 origin;
uniform float2 size;
uniform float4 radii;
uniform float bendHeight;
uniform float thickness;
uniform float eta;
uniform float etaR;
uniform float etaB;
uniform float surfaceExp;
uniform float heavyOffset;
uniform float heavyMix;
uniform float edgeClear;
uniform float edgeLight;
uniform float f0;
uniform float3 light;
uniform float specular;
uniform float specPower;

float radiusAt(float2 p, float4 r) {
    if (p.x >= 0.0) return p.y <= 0.0 ? r.y : r.z;
    return p.y <= 0.0 ? r.x : r.w;
}

float sdRoundedRect(float2 p, float2 halfSize, float radius) {
    float2 q = abs(p) - (halfSize - float2(radius));
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

float2 gradRoundedRect(float2 p, float2 halfSize, float radius) {
    float2 q = abs(p) - (halfSize - float2(radius));
    if (q.x >= 0.0 || q.y >= 0.0) return sign(p) * normalize(max(q, 0.0) + 1e-4);
    float gx = step(q.y, q.x);
    return sign(p) * float2(gx, 1.0 - gx);
}

half4 back(float2 p, float w) {
    half4 c = content.eval(p);
    if (heavyOffset > 0.0 && w > 0.0) c = mix(c, content.eval(p + float2(heavyOffset, 0.0)), half(w));
    return c;
}

// 真上 (画面の手前) からの視線を面 N で屈折させ、ガラスの底まで進んだときの横のずれ
float2 refractOffset(float3 N, float e) {
    float3 T = refract(float3(0.0, 0.0, -1.0), N, e);
    return T.xy / max(-T.z, 0.05) * thickness;
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 c = coord - origin - halfSize;
    float radius = radiusAt(c, radii);
    float depth = -sdRoundedRect(c, halfSize, radius);
    if (depth <= 0.0 || depth >= bendHeight) return back(coord, heavyMix);

    // t: 縁で 1、帯の内側の端で 0
    float t = 1.0 - depth / bendHeight;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 n = normalize(gradRoundedRect(c, halfSize, gradRadius) + 0.15 * normalize(c + 1e-4));

    // 断面 h(u) = (1 - (1-u)^p)^(1/p) の傾き dh/du (u = 1 - t)。面の高さは厚み、帯の幅は bendHeight
    float u = max(1.0 - t, 1e-3);
    float a = pow(1.0 - u, surfaceExp - 1.0);
    float b = max(1.0 - a * (1.0 - u), 1e-4);
    float slope = min(a * pow(b, 1.0 / surfaceExp - 1.0) * thickness / bendHeight, 60.0);
    // 面の向き: 縁ほど外へ傾く
    float3 N = normalize(float3(n * slope, 1.0));

    float w = heavyMix * (1.0 - edgeClear * t * t);
    half4 g = back(coord + refractOffset(N, eta), w);
    half4 col = half4(
        back(coord + refractOffset(N, etaR), w).r,
        g.g,
        back(coord + refractOffset(N, etaB), w).b,
        g.a);

    // フレネル反射 (Schlick)。視線と面のなす角の余弦は N.z。縁ほど強く映り込む
    float F = f0 + (1.0 - f0) * pow(1.0 - N.z, 5.0);
    float fn = (F - f0) / (1.0 - f0);
    // 映り込む周りの明るさ: 光の来る側の縁ほど明るい (従来と同じ配分)
    float lit = 0.45 + 0.55 * max(dot(n, normalize(light.xy + 1e-4)), 0.0);
    // ハイライト: 光と視線の中間の向きに面が向いたところ。帯の内側の端で 0 になるように弱める
    float3 H = normalize(light + float3(0.0, 0.0, 1.0));
    float spec = pow(max(dot(N, H), 0.0), specPower) * specular * smoothstep(0.0, 0.25, t);
    col.rgb += half3(edgeLight * fn * lit + spec) * col.a;
    return col;
}
"""

        private const val SOURCE = """
uniform shader content;
uniform float2 origin;
uniform float2 size;
uniform float4 radii;
uniform float bendHeight;
uniform float bendAmount;
uniform float split;
uniform float heavyOffset;
uniform float heavyMix;
uniform float edgeClear;
uniform float edgeLight;

// 角ごとの半径 (左上・右上・右下・左下)
float radiusAt(float2 p, float4 r) {
    if (p.x >= 0.0) return p.y <= 0.0 ? r.y : r.z;
    return p.y <= 0.0 ? r.x : r.w;
}

// 角丸四角の符号付き距離 (内側が負)
float sdRoundedRect(float2 p, float2 halfSize, float radius) {
    float2 q = abs(p) - (halfSize - float2(radius));
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}

// 距離の勾配 = 縁の外向きの向き
float2 gradRoundedRect(float2 p, float2 halfSize, float radius) {
    float2 q = abs(p) - (halfSize - float2(radius));
    if (q.x >= 0.0 || q.y >= 0.0) return sign(p) * normalize(max(q, 0.0) + 1e-4);
    float gx = step(q.y, q.x);
    return sign(p) * float2(gx, 1.0 - gx);
}

// 後ろの色。heavyOffset > 0 のときは層の右側に強ぼかしの写しがあり、w の割合で混ぜる
half4 back(float2 p, float w) {
    half4 c = content.eval(p);
    if (heavyOffset > 0.0 && w > 0.0) c = mix(c, content.eval(p + float2(heavyOffset, 0.0)), half(w));
    return c;
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 c = coord - origin - halfSize;
    float radius = radiusAt(c, radii);
    float depth = -sdRoundedRect(c, halfSize, radius);
    // ガラスの外 (呼び出し側で切り抜く) と、縁から離れた内側は曲げない
    if (depth <= 0.0 || depth >= bendHeight) return back(coord, heavyMix);

    // 縁に近いほど 1。円弧のカーブで、縁のごく近くで急に曲がる (厚みのあるガラスの縁の見え方)
    float t = 1.0 - depth / bendHeight;
    float d = (1.0 - sqrt(max(1.0 - t * t, 0.0))) * bendAmount;
    // 角では勾配を少し大きな半径で取り、曲がる向きを滑らかにする
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 n = normalize(gradRoundedRect(c, halfSize, gradRadius) + 0.15 * normalize(c + 1e-4));
    // 内側へ曲げる (縁には少し内側の景色が映る)
    float2 bend = -n * d;
    // 縁ほど弱いぼかしを読む (縁のごく近くに寄せるため 2 乗)
    float w = heavyMix * (1.0 - edgeClear * t * t);

    // 色の分散: 曲がりの大きさに比例して R と B を前後にずらす
    half4 g = back(coord + bend, w);
    half4 col = half4(
        back(coord + bend * (1.0 + split), w).r,
        g.g,
        back(coord + bend * (1.0 - split), w).b,
        g.a);

    // 縁の光 (フレネル): 縁に近いほど明るく、左上からの光を受ける側を強める
    float lit = 0.45 + 0.55 * max(dot(n, normalize(float2(-1.0, -1.4))), 0.0);
    col.rgb += half3(edgeLight * t * t * t * lit) * col.a;
    return col;
}
"""
    }
}
