package com.aa.launcher.settings.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aa.launcher.BuildConfig
import com.aa.launcher.R
import com.aa.launcher.core.UpdateChecker
import com.aa.launcher.settings.Route
import com.aa.launcher.settings.SettingsNav
import com.aa.launcher.ui.glass.GlassButton
import com.aa.launcher.ui.glass.LocalGlassSource
import com.aa.launcher.ui.glass.glassSource
import com.aa.launcher.ui.glass.rememberGlassSource
import com.aa.launcher.ui.theme.IosColors
import com.aa.launcher.ui.theme.LocalLauncherSettings
import kotlinx.coroutines.launch

// ---- バージョン (端末の「デバイスについて」画面を参考にした、このランチャーの版の画面) ----------------------

/**
 * 名前「LiqLass Launcher」と版を、色の流れる絵の上の Liquid Glass に載せた見出し。
 * ガラスは絵を層に記録して曲げて写す (Android 13 以降の試作ビルド)。それ以外では暗めのすりガラス風の膜で描く。
 * 絵は止まっていて、ガラスに触ると「ぷるん」と動き、引っ張ると少し伸びる。
 */
@Composable
internal fun LiqLassHero(modifier: Modifier = Modifier, compact: Boolean = false) {
    val settings = LocalLauncherSettings.current
    val accent = Color(settings.accentColor)
    val source = rememberGlassSource(!settings.reduceTransparency)
    Box(
        modifier
            .fillMaxWidth()
            .height(if (compact) 176.dp else 216.dp)
            .clip(RoundedCornerShape(26.dp)),
        contentAlignment = Alignment.Center,
    ) {
        HeroArt(accent, Modifier.matchParentSize().glassSource(source))
        CompositionLocalProvider(LocalGlassSource provides source) {
            GlassButton(
                onClick = null,
                shape = RoundedCornerShape(24.dp),
                frosted = true,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 26.dp, vertical = 14.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), 8f)
                    Text(
                        stringResource(R.string.version_os_name),
                        style = TextStyle(color = Color.White, fontSize = if (compact) 26.sp else 30.sp, fontWeight = FontWeight.Bold, shadow = shadow),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        stringResource(R.string.version_label, UpdateChecker.currentVersion),
                        style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp, fontWeight = FontWeight.Medium, shadow = shadow),
                    )
                }
            }
        }
    }
}

/** 見出しの後ろの絵。深い青の上に色の玉と、屈折が分かるよう細い輪と点を描く (変わらないので一度だけ組み立てる)。 */
@Composable
private fun HeroArt(accent: Color, modifier: Modifier) {
    Canvas(
        modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val base = Brush.linearGradient(listOf(Color(0xFF0B1E4D), Color(0xFF2A0F5C)), start = Offset.Zero, end = Offset(w, h))
            val blobs = listOf(
                Triple(accent, Offset(w * 0.16f, h * 0.30f), h * 0.62f),
                Triple(Color(0xFF00D5FF), Offset(w * 0.84f, h * 0.18f), h * 0.58f),
                Triple(Color(0xFFFF4FA3), Offset(w * 0.72f, h * 0.98f), h * 0.66f),
                Triple(Color(0xFFFFB340), Offset(w * 0.26f, h * 1.02f), h * 0.48f),
            ).map { (c, at, r) -> Triple(Brush.radialGradient(listOf(c.copy(alpha = 0.95f), c.copy(alpha = 0f)), at, r), at, r) }
            val dot = 1.2.dp.toPx()
            val step = 14.dp.toPx()
            val ring = 1.5.dp.toPx()
            onDrawBehind {
                drawRect(base)
                blobs.forEach { (b, at, r) -> drawCircle(b, r, at) }
                val c = Offset(w / 2f, h / 2f)
                drawCircle(Color.White.copy(alpha = 0.28f), h * 0.40f, c, style = Stroke(ring))
                drawCircle(Color.White.copy(alpha = 0.18f), h * 0.62f, c, style = Stroke(ring))
                var y = step / 2f
                while (y < h) {
                    var x = step / 2f
                    while (x < w) {
                        drawCircle(Color.White.copy(alpha = 0.14f), dot, Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
        },
    ) {}
}

@Composable
internal fun VersionContent(nav: SettingsNav) {
    val state by UpdateChecker.state.collectAsState()
    LaunchedEffect(Unit) { UpdateChecker.check() }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 22.dp)) {
        LiqLassHero()
    }
    SettingsGroup {
        NavRow(
            stringResource(R.string.update),
            Icons.Rounded.SystemUpdate,
            IosColors.Gray,
            value = updateStatusText(state),
        ) { nav.push(Route.Update) }
    }
    SettingsGroup {
        ValueRow(stringResource(R.string.about_version), BuildConfig.VERSION_NAME)
        ValueRow(
            stringResource(R.string.version_edition),
            stringResource(if (BuildConfig.DYNAMIC_ISLAND) R.string.version_edition_island else R.string.version_edition_standard),
        )
        ValueRow(
            stringResource(R.string.version_build),
            stringResource(if (BuildConfig.DEBUG) R.string.version_build_test else R.string.version_build_release),
        )
        ValueRow(stringResource(R.string.version_android), "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        ValueRow(stringResource(R.string.version_device), Build.MODEL)
    }
    SettingsGroup(footer = stringResource(R.string.version_copyright)) {
        ValueRow(stringResource(R.string.version_license), "MIT License")
    }
}

@Composable
private fun updateStatusText(state: UpdateChecker.State): String = stringResource(
    when (state) {
        UpdateChecker.State.Idle, UpdateChecker.State.Checking -> R.string.update_checking
        is UpdateChecker.State.Latest -> R.string.update_latest
        is UpdateChecker.State.Available -> R.string.update_available
        UpdateChecker.State.Failed -> R.string.update_failed
    },
)

// ---- アップデート ---------------------------------------------------------------

@Composable
internal fun UpdateContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by UpdateChecker.state.collectAsState()
    LaunchedEffect(Unit) { UpdateChecker.check() }
    val current = UpdateChecker.currentVersion

    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 22.dp)) {
        LiqLassHero(compact = true)
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (val s = state) {
            UpdateChecker.State.Idle, UpdateChecker.State.Checking -> {
                CircularProgressIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp)
                Spacer(Modifier.height(12.dp))
                StatusTitle(stringResource(R.string.update_checking))
            }
            is UpdateChecker.State.Available -> {
                StatusTitle(stringResource(R.string.update_available))
                Spacer(Modifier.height(6.dp))
                StatusLine(stringResource(R.string.update_new_version, s.version) + (s.date?.let { "  ·  $it" } ?: ""), SettingsColors.label())
                StatusLine(stringResource(R.string.update_current_version, current), SettingsColors.secondary())
            }
            is UpdateChecker.State.Latest -> {
                Icon(Icons.Rounded.CheckCircle, null, tint = IosColors.Green, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(10.dp))
                StatusTitle(stringResource(R.string.update_latest))
                Spacer(Modifier.height(6.dp))
                StatusLine(stringResource(R.string.update_current_version, current), SettingsColors.secondary())
            }
            UpdateChecker.State.Failed -> {
                Icon(Icons.Rounded.CloudOff, null, tint = SettingsColors.secondary(), modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(10.dp))
                StatusTitle(stringResource(R.string.update_failed))
                Spacer(Modifier.height(6.dp))
                StatusLine(stringResource(R.string.update_failed_footer), SettingsColors.secondary())
            }
        }
    }

    val available = state as? UpdateChecker.State.Available
    if (available != null) {
        PrimaryButton(stringResource(R.string.update_button)) { openUrl(context, available.url) }
        if (available.notes.isNotBlank()) {
            SettingsGroup(header = stringResource(R.string.update_whats_new)) {
                Text(
                    available.notes,
                    color = SettingsColors.label(),
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
    }
    if (state is UpdateChecker.State.Latest || state is UpdateChecker.State.Failed) {
        SettingsGroup {
            ButtonRow(stringResource(R.string.update_check_again), { scope.launch { UpdateChecker.check(force = true) } })
            if (state is UpdateChecker.State.Failed) {
                ButtonRow(stringResource(R.string.update_open_releases), { openUrl(context, UpdateChecker.RELEASES_URL) })
            }
        }
    }
    SettingsFooterText(stringResource(R.string.update_footer))
}

@Composable
private fun StatusTitle(text: String) {
    Text(text, color = SettingsColors.label(), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
}

@Composable
private fun StatusLine(text: String, color: Color) {
    Text(text, color = color, fontSize = 15.sp, textAlign = TextAlign.Center)
}

/** 画面の主な操作のボタン (アップデート)。Liquid Glass ボタンがオンなら色付きのガラス、オフなら塗りのボタン。 */
@Composable
private fun PrimaryButton(title: String, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val glass = LocalLauncherSettings.current.glassButtons
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.Center) {
        if (glass) {
            GlassButton(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                tint = accent,
            ) {
                Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(CircleShape)
                    .background(accent)
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    Spacer(Modifier.height(4.dp))
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.error_generic, Toast.LENGTH_SHORT).show()
    }
}
