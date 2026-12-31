package com.aa.launcher.ui.tuning

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import com.aa.launcher.ui.theme.LocalLauncherSettings

/*
 * オーバーレイ (メニュー・フォルダ・シート・コントロールセンターなど) の出入りの動き。
 * 標準版・Island 版は Compose の既定 (今までどおり) のまま。Dev-Dev 版は長さと弾みで指定したばね (LiquidTuning.motion) を使う:
 * - 透明度は弾ませない (smooth と同じ弾み 0)。1 を超えて戻る動きは見えず、終わりが遅く見えるだけのため
 * - 大きさと位置は、入りは ui (小さな弾み)、出は弾みなし。視差効果を減らすでは弾みをなくす (WWDC25)
 * - アニメーション速度の設定で長さを変える
 * - ばねは途中で向きが変わっても位置と速度を引き継ぐ (開いている途中で閉じても動きが途切れない)
 */

@Composable
private fun enterSpring(): FluidSpring {
    val s = LocalLauncherSettings.current
    return LiquidTuning.motion.ui.scaled(s.animationSpeed).calm(s.reduceMotion)
}

@Composable
private fun calmSpring(): FluidSpring {
    val s = LocalLauncherSettings.current
    return LiquidTuning.motion.ui.copy(bounce = 0f).scaled(s.animationSpeed)
}

@Composable
fun fluidFadeIn(): EnterTransition =
    if (LiquidTuning.enabled) fadeIn(calmSpring().spec()) else fadeIn()

@Composable
fun fluidFadeOut(): ExitTransition =
    if (LiquidTuning.enabled) fadeOut(calmSpring().spec()) else fadeOut()

@Composable
fun fluidScaleIn(initialScale: Float = 0f, transformOrigin: TransformOrigin = TransformOrigin.Center): EnterTransition =
    if (LiquidTuning.enabled) {
        scaleIn(enterSpring().spec(), initialScale, transformOrigin)
    } else {
        scaleIn(initialScale = initialScale, transformOrigin = transformOrigin)
    }

@Composable
fun fluidScaleOut(targetScale: Float = 0f, transformOrigin: TransformOrigin = TransformOrigin.Center): ExitTransition =
    if (LiquidTuning.enabled) {
        scaleOut(calmSpring().spec(), targetScale, transformOrigin)
    } else {
        scaleOut(targetScale = targetScale, transformOrigin = transformOrigin)
    }

@Composable
fun fluidSlideInVertically(initialOffsetY: (fullHeight: Int) -> Int): EnterTransition =
    if (LiquidTuning.enabled) {
        slideInVertically(enterSpring().spec(IntOffset(1, 1)), initialOffsetY)
    } else {
        slideInVertically(initialOffsetY = initialOffsetY)
    }

@Composable
fun fluidSlideOutVertically(targetOffsetY: (fullHeight: Int) -> Int): ExitTransition =
    if (LiquidTuning.enabled) {
        slideOutVertically(calmSpring().spec(IntOffset(1, 1)), targetOffsetY)
    } else {
        slideOutVertically(targetOffsetY = targetOffsetY)
    }
