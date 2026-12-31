package com.aa.launcher.settings.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
import com.aa.launcher.ui.theme.IosColors
import kotlinx.coroutines.launch

// ---- バージョン (端末の「デバイスについて」画面を参考にした、このランチャーの版の画面) ----------------------

/**
 * 名前「LiqLass Launcher」と版の見出し。ユーザーの用意した画像 (`liqlass_hero`。右上が黒、左下が水色の玉) を敷き、
 * 文字はその上に、枠を付けずに描く (画像に文字は入れない)。文字は右上の黒い所に右寄せで置き、読みやすいよう薄い影だけ付ける。
 * 名前は「LiqLass」を太く大きく、「Launcher」を少し小さく並べ、版はアプリの版 (BuildConfig) から毎回作る。
 */
@Composable
internal fun LiqLassHero(modifier: Modifier = Modifier, compact: Boolean = false) {
    Box(
        modifier
            .fillMaxWidth()
            .height(if (compact) 176.dp else 216.dp)
            .clip(RoundedCornerShape(26.dp)),
    ) {
        Image(
            painterResource(R.drawable.liqlass_hero),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 18.dp, vertical = if (compact) 14.dp else 18.dp),
            horizontalAlignment = Alignment.End,
        ) {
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
                textAlign = TextAlign.End,
            )
            Text(
                stringResource(R.string.version_label, UpdateChecker.currentVersion),
                style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp, fontWeight = FontWeight.Medium, shadow = shadow),
                textAlign = TextAlign.End,
            )
        }
    }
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
            stringResource(
                when {
                    BuildConfig.DYNAMIC_ISLAND -> R.string.version_edition_island
                    BuildConfig.DEV_DEV -> R.string.version_edition_devdev
                    else -> R.string.version_edition_standard
                },
            ),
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
