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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aa.launcher.BuildConfig
import com.aa.launcher.R
import com.aa.launcher.core.UpdateChecker
import com.aa.launcher.settings.Route
import com.aa.launcher.settings.SettingsNav
import com.aa.launcher.ui.glass.GlassParams
import com.aa.launcher.ui.glass.GlassSource
import com.aa.launcher.ui.glass.LocalGlassParams
import com.aa.launcher.ui.glass.LocalGlassSource
import com.aa.launcher.ui.glass.glassSource
import com.aa.launcher.ui.glass.liquidGlass
import com.aa.launcher.ui.glass.rememberGlassSource
import com.aa.launcher.ui.theme.IosColors
import com.aa.launcher.ui.theme.LocalLauncherSettings
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// ---- バージョン (端末の「デバイスについて」画面を参考にした、このランチャーの版の画面) ----------------------

/**
 * 名前「LiqLass Launcher」と版を、光る玉の絵の上の Liquid Glass の板に載せた見出し。
 * 絵は黒地に大きな 2 つのガラスの玉 (手前の淡い水色と、奥の深い青) が重なり、縁が光るもの。画像は使わず描く。
 * 板は絵を層に記録して曲げて写す (Android 13 以降の試作ビルド)。それ以外では暗めのすりガラス風の膜で描く。
 * 名前は「LiqLass」を太く大きく、「Launcher」を少し小さく並べる。
 */
@Composable
internal fun LiqLassHero(modifier: Modifier = Modifier, compact: Boolean = false) {
    val settings = LocalLauncherSettings.current
    val source = rememberGlassSource(!settings.reduceTransparency)
    Box(
        modifier
            .fillMaxWidth()
            .height(if (compact) 176.dp else 216.dp)
            .clip(RoundedCornerShape(26.dp)),
        contentAlignment = Alignment.Center,
    ) {
        HeroArt(Modifier.matchParentSize().glassSource(source))
        HeroPlate(source, settings.increaseContrast, Modifier.padding(horizontal = 16.dp)) {
            val name = stringResource(R.string.version_os_name)
            val split = name.indexOf(' ')
            val shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 1f), 10f)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontSize = if (compact) 30.sp else 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)) {
                        append(if (split > 0) name.substring(0, split) else name)
                    }
                    if (split > 0) {
                        withStyle(SpanStyle(fontSize = if (compact) 21.sp else 24.sp, fontWeight = FontWeight.Medium)) {
                            append(name.substring(split))
                        }
                    }
                },
                style = TextStyle(color = Color.White, shadow = shadow),
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.version_label, UpdateChecker.currentVersion),
                style = TextStyle(color = Color.White.copy(alpha = 0.82f), fontSize = 15.sp, fontWeight = FontWeight.Medium, shadow = shadow),
            )
        }
    }
}

/**
 * 名前を載せる Liquid Glass の板 (触っても動かない)。後ろの絵の層があれば liquidGlass で絵をぼかして縁で曲げ、
 * なければ暗い膜を塗る。どちらも上側の光と、左上が明るい縁を描く。
 */
@Composable
private fun HeroPlate(source: GlassSource?, contrast: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val lens = source != null
    val params = GlassParams(dark = true, opacity = 0.2f, increaseContrast = contrast, refraction = true)
    CompositionLocalProvider(LocalGlassSource provides source, LocalGlassParams provides params) {
        Column(
            modifier
                .then(if (lens) Modifier.liquidGlass(shape, rim = false) else Modifier)
                .drawWithCache {
                    val r = CornerRadius(24.dp.toPx())
                    val fill = Brush.verticalGradient(
                        if (lens) {
                            listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.04f))
                        } else {
                            listOf(Color(0xFF0B1530).copy(alpha = 0.55f), Color(0xFF0B1530).copy(alpha = 0.42f))
                        },
                    )
                    val sheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.Transparent), endY = size.height * 0.5f)
                    val rimWidth = (if (contrast) 1.5f else 1f).dp.toPx()
                    val rim = Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.6f),
                        0.5f to Color.White.copy(alpha = 0.06f),
                        1f to Color.White.copy(alpha = 0.28f),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    onDrawBehind {
                        drawRoundRect(fill, cornerRadius = r)
                        drawRoundRect(sheen, cornerRadius = r)
                        val inset = rimWidth / 2f
                        drawRoundRect(
                            rim,
                            topLeft = Offset(inset, inset),
                            size = Size(size.width - rimWidth, size.height - rimWidth),
                            cornerRadius = CornerRadius(r.x - inset),
                            style = Stroke(rimWidth),
                        )
                    }
                }
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            content()
        }
    }
}

/**
 * 見出しの後ろの絵。黒地に光るガラスの玉が 2 つ重なる。変わらない絵なので、大きさが決まったときに一度だけ
 * CPU でビットマップに描き、以後はそれを貼るだけにする。大きな円とグラデーションを GPU で毎回描くと、エミュレータで
 * 円に沿った点の列が出たり、エミュレータが落ちたりしたため (端末の GPU による違いもなくなる)。
 */
@Composable
private fun HeroArt(modifier: Modifier) {
    Canvas(
        modifier.drawWithCache {
            val bw = ceil(size.width).toInt()
            val bh = ceil(size.height).toInt()
            if (bw <= 0 || bh <= 0) return@drawWithCache onDrawBehind {}
            val w = size.width
            val h = size.height
            val px = 1.dp.toPx()
            val back = HeroOrb(Offset(w * 0.63f, h * 0.84f), h * 0.60f, body = Color(0xFF1C4FE0), glow = Color(0xFF2F6BFF), rim = Color(0xFF8DB6FF))
            val front = HeroOrb(Offset(w * 0.39f, h * 0.30f), h * 0.56f, body = Color(0xFF7CC8FF), glow = Color(0xFF8FD3FF), rim = Color(0xFFE6F6FF))
            val ambient = Brush.radialGradient(
                listOf(Color(0xFF0B2350).copy(alpha = 0.55f), Color.Transparent),
                center = Offset(w * 0.5f, h * 0.55f),
                radius = max(w, h) * 0.75f,
            )
            val frontPath = Path().apply { addOval(Rect(front.center, front.radius)) }
            val backPath = Path().apply { addOval(Rect(back.center, back.radius)) }
            val overlap = Path().apply { op(frontPath, backPath, PathOperation.Intersect) }
            val overlapGlow = Brush.radialGradient(
                listOf(Color(0xFFBFE6FF).copy(alpha = 0.30f), Color(0xFF4F8BFF).copy(alpha = 0.10f), Color.Transparent),
                center = Offset((front.center.x + back.center.x) / 2f, (front.center.y + back.center.y) / 2f),
                radius = min(front.radius, back.radius),
            )
            val flares = orbIntersections(front, back).map { at ->
                at to Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), Color(0xFF9FD8FF).copy(alpha = 0.35f), Color.Transparent), at, 14f * px)
            }
            val orbs = listOf(back, front).map { it to it.brushes() }
            val art = ImageBitmap(bw, bh)
            CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(art), size) {
                drawRect(Color(0xFF010205))
                drawRect(ambient)
                orbs.forEach { (orb, b) -> drawOrb(orb, b, px) }
                // 重なった所は光が足されて明るく、交わる 2 点はきらりと光る
                drawPath(overlap, overlapGlow, blendMode = BlendMode.Screen)
                drawPath(overlap, Color(0xFFDDF2FF).copy(alpha = 0.55f), style = Stroke(1.2f * px), blendMode = BlendMode.Screen)
                flares.forEach { (at, b) -> drawCircle(b, 14f * px, at, blendMode = BlendMode.Screen) }
            }
            onDrawBehind { drawImage(art) }
        },
    ) {}
}

/** 光るガラスの玉 (中心・半径・中の色・外の光・縁の色)。 */
private class HeroOrb(val center: Offset, val radius: Float, val body: Color, val glow: Color, val rim: Color) {
    class Brushes(val halo: Brush, val fill: Brush, val caustic: Brush, val specular: Brush, val rim: Brush)

    fun brushes(): Brushes {
        val r = radius
        val haloR = r * 1.42f
        val edge = r / haloR
        return Brushes(
            // 縁の外へにじむ光
            halo = Brush.radialGradient(
                0f to glow.copy(alpha = 0f),
                edge * 0.82f to glow.copy(alpha = 0.06f),
                edge to glow.copy(alpha = 0.55f),
                1f to glow.copy(alpha = 0f),
                center = center,
                radius = haloR,
            ),
            // 中は暗めに透け、縁に近いほど明るい (フレネル)
            fill = Brush.radialGradient(
                0f to body.copy(alpha = 0.10f),
                0.55f to body.copy(alpha = 0.22f),
                0.82f to body.copy(alpha = 0.55f),
                0.95f to lerp(body, Color.White, 0.45f).copy(alpha = 0.85f),
                1f to Color.White.copy(alpha = 0.92f),
                center = center,
                radius = r,
            ),
            // 下の内側に集まる光
            caustic = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.32f), rim.copy(alpha = 0.10f), Color.Transparent),
                center = center + Offset(0f, r * 0.80f),
                radius = r * 0.62f,
            ),
            // 左上の映り込み (玉の上は見出しの外に出ることがあるので、見える高さに置く)
            specular = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
                center = center + Offset(-r * 0.46f, -r * 0.42f),
                radius = r * 0.30f,
            ),
            // 縁の線 (上と右下が明るい)
            rim = Brush.sweepGradient(
                0f to rim.copy(alpha = 0.55f),
                0.25f to rim.copy(alpha = 0.95f),
                0.5f to rim.copy(alpha = 0.45f),
                0.75f to Color.White.copy(alpha = 1f),
                1f to rim.copy(alpha = 0.55f),
                center = center,
            ),
        )
    }
}

private fun DrawScope.drawOrb(orb: HeroOrb, b: HeroOrb.Brushes, px: Float) {
    val c = orb.center
    val r = orb.radius
    drawCircle(b.halo, r * 1.42f, c)
    drawCircle(b.fill, r, c, blendMode = BlendMode.Screen)
    // 内側の光は玉の形に切り抜く
    drawCircle(b.caustic, r * 0.62f, c + Offset(0f, r * 0.80f), blendMode = BlendMode.Screen)
    drawOval(b.specular, Offset(c.x - r * 0.76f, c.y - r * 0.57f), Size(r * 0.60f, r * 0.30f), blendMode = BlendMode.Screen)
    // 縁は少し色が分かれる (赤みと青みを左右にずらす)
    drawCircle(Color(0xFFFF6A9A).copy(alpha = 0.22f), r + 1.2f * px, c + Offset(1.2f * px, 0f), style = Stroke(1.2f * px), blendMode = BlendMode.Screen)
    drawCircle(Color(0xFF3CF0FF).copy(alpha = 0.26f), r + 1.2f * px, c - Offset(1.2f * px, 0f), style = Stroke(1.2f * px), blendMode = BlendMode.Screen)
    drawCircle(b.rim, r - 0.75f * px, c, style = Stroke(1.5f * px), blendMode = BlendMode.Screen)
}

/** 2 つの玉の縁が交わる点 (交わらなければ空)。 */
private fun orbIntersections(a: HeroOrb, b: HeroOrb): List<Offset> {
    val d = (b.center - a.center).getDistance()
    if (d <= 0f || d >= a.radius + b.radius || d <= abs(a.radius - b.radius)) return emptyList()
    val along = (a.radius * a.radius - b.radius * b.radius + d * d) / (2f * d)
    val half = sqrt(max(a.radius * a.radius - along * along, 0f))
    val dir = (b.center - a.center) / d
    val mid = a.center + dir * along
    val perp = Offset(-dir.y, dir.x)
    return listOf(mid + perp * half, mid - perp * half)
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

/** 画面の主な操作のボタン (アップデート)。アクセントの色で塗った丸いボタン。 */
@Composable
private fun PrimaryButton(title: String, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .height(52.dp)
            .clip(CircleShape)
            .background(accent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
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
