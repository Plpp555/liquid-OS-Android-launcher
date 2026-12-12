package com.aa.launcher.ui.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import com.aa.launcher.BuildConfig

/**
 * Liquid Glass の「縁の屈折」と「色の分散」を AGSL (RuntimeShader, Android 13 以降) で描く試作。
 *
 * 2 つの公開プロジェクトの考え方を組み合わせ、このランチャーの良いところはそのまま残している:
 * - 角丸四角の距離関数 (SDF) とその勾配、縁の曲がり方 (円弧のカーブ) は
 *   Kyant0/AndroidLiquidGlass (Apache License 2.0, Copyright 2025 Kyant) の lens シェーダに基づく。
 * - 色の分散は bilalgursen/liquid-glass (MIT, Copyright 2026 Bilal Abdullah Gürşen) の
 *   3 回読み (R/G/B をずらす) を使う。Kyant 版の 7 回読みより軽く、ぼかした背景では見分けが付かない。
 * - 縁ではぼかしを弱める (bilalgursen/liquid-glass の frostEdge の考え方)。強いぼかしの上では曲がりがほとんど見えないため、
 *   縁の帯では弱ぼかし (light) の割合を増やす。中央は設定どおりのぼかしのまま。
 * - ぼかしはシェーダで毎回計算せず (参考プロジェクトは 32 回読み)、壁紙を変えたときに 1 度だけ作る
 *   このランチャーの 2 段階ぼかし (Backdrop.light / heavy) を読む。1 画素あたりの読み込みは内側で 2 回、縁で 6 回。
 * - フィル・上部の光・内側の光・縁 (リム) はこれまでどおり Compose 側で描く (シェーダは背景だけを担当する)。
 *
 * 位置やサイズが変わったときだけ値を入れ直し、静止中は何も計算しない (呼び出し側の LiquidGlassNode と同じ方針)。
 */
@RequiresApi(33)
internal class GlassRefraction {
    private val shader = RuntimeShader(SOURCE)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).also { it.shader = shader }

    private var lightBitmap: Bitmap? = null
    private var heavyBitmap: Bitmap? = null
    private var lightShader: BitmapShader? = null
    private var heavyShader: BitmapShader? = null
    private val lightRect = RectF()
    private val heavyRect = RectF()
    private val matrix = Matrix()

    /** 形と効き具合。サイズやパラメータが変わったときだけ呼ぶ。radii は左上・右上・右下・左下の角の半径 (px)。 */
    fun setShape(
        width: Float,
        height: Float,
        radii: FloatArray,
        bendHeight: Float,
        bendAmount: Float,
        split: Float,
        heavyMix: Float,
        edgeClear: Float,
        edgeLight: Float,
    ) {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("radii", radii[0], radii[1], radii[2], radii[3])
        shader.setFloatUniform("bendHeight", bendHeight.coerceAtLeast(0.001f))
        shader.setFloatUniform("bendAmount", bendAmount)
        shader.setFloatUniform("split", split)
        shader.setFloatUniform("heavyMix", heavyMix)
        shader.setFloatUniform("edgeClear", edgeClear)
        shader.setFloatUniform("edgeLight", edgeLight)
    }

    /**
     * 背景 (弱ぼかし / 強ぼかし) と、それぞれをこの要素の座標のどこに置くか。
     * 前回と同じなら何もしない (スクロール中など位置が変わったときだけ入れ直す)。
     */
    fun setBackdrop(light: Bitmap, lightDst: RectF, heavy: Bitmap, heavyDst: RectF) {
        var changed = false
        if (light !== lightBitmap) {
            lightBitmap = light
            lightShader = BitmapShader(light, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            lightRect.setEmpty()
        }
        if (heavy !== heavyBitmap) {
            heavyBitmap = heavy
            heavyShader = BitmapShader(heavy, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            heavyRect.setEmpty()
        }
        if (lightDst != lightRect) {
            lightRect.set(lightDst)
            place(lightShader!!, light, lightDst)
            changed = true
        }
        if (heavyDst != heavyRect) {
            heavyRect.set(heavyDst)
            place(heavyShader!!, heavy, heavyDst)
            changed = true
        }
        // 子シェーダは設定した時点の内容で取り込まれるので、置き場所を変えたら入れ直す
        if (changed) {
            shader.setInputShader("light", lightShader!!)
            shader.setInputShader("heavy", heavyShader!!)
        }
    }

    private fun place(target: BitmapShader, bitmap: Bitmap, dst: RectF) {
        matrix.setScale(dst.width() / bitmap.width, dst.height() / bitmap.height)
        matrix.postTranslate(dst.left, dst.top)
        target.setLocalMatrix(matrix)
    }

    /** 呼び出し側でガラスの形に切り抜いた状態で、要素全体を塗る。 */
    fun draw(canvas: Canvas, width: Float, height: Float) {
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    companion object {
        /**
         * 試作は標準版 (ノッチなし) の debug ビルドだけで有効。公開版と Island 版はこれまでの描き方のまま。
         * シェーダの作成に失敗した端末では、以後これまでの描き方に戻す。
         */
        @Volatile
        var enabled: Boolean = BuildConfig.DEBUG && !BuildConfig.DYNAMIC_ISLAND

        fun createOrNull(): GlassRefraction? =
            runCatching { GlassRefraction() }.getOrElse {
                enabled = false
                null
            }

        private const val SOURCE = """
uniform shader light;
uniform shader heavy;
uniform float2 size;
uniform float4 radii;
uniform float bendHeight;
uniform float bendAmount;
uniform float split;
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

half3 back(float2 p, float heavyWeight) {
    return mix(light.eval(p).rgb, heavy.eval(p).rgb, half(heavyWeight));
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 c = coord - halfSize;
    float radius = radiusAt(c, radii);
    float depth = -sdRoundedRect(c, halfSize, radius);
    // 縁から離れた内側は曲げない (読み込み 2 回だけ)
    if (depth >= bendHeight) return half4(back(coord, heavyMix), 1.0);

    // 縁に近いほど 1。円弧のカーブで、縁のごく近くで急に曲がる (厚みのあるガラスの縁の見え方)
    float t = 1.0 - clamp(depth / bendHeight, 0.0, 1.0);
    float d = (1.0 - sqrt(max(1.0 - t * t, 0.0))) * bendAmount;
    // 角では勾配を少し大きな半径で取り、曲がる向きを滑らかにする
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 n = normalize(gradRoundedRect(c, halfSize, gradRadius) + 0.15 * normalize(c + 1e-4));
    float2 bend = n * d;
    // 縁ほど弱いぼかしを読む (曲がりと色の分散が見えるように)
    // (縁のごく近くに寄せるため 2 乗。1.3 乗では帯全体がくっきりして輪のように見えた)
    float hw = heavyMix * (1.0 - edgeClear * t * t);

    // 色の分散: 曲がりの大きさに比例して R と B を前後にずらす
    half3 col = half3(
        back(coord + bend * (1.0 + split), hw).r,
        back(coord + bend, hw).g,
        back(coord + bend * (1.0 - split), hw).b);

    // 縁の光 (フレネル): 縁に近いほど明るく、左上からの光を受ける側を強める
    float lit = 0.45 + 0.55 * max(dot(n, normalize(float2(-1.0, -1.4))), 0.0);
    col += half3(edgeLight * t * t * t * lit);
    return half4(col, 1.0);
}
"""
    }
}
