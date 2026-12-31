package com.aa.launcher.core

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import com.aa.launcher.R
import com.aa.launcher.settings.WallpaperCrop
import com.aa.launcher.settings.WallpaperSource
import com.aa.launcher.ui.tuning.LiquidTuning
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** 背景ぼかし (Liquid Glass の下地) 用の高速ボックスブラー (3 回でガウス近似)。 */
object BlurUtils {
    fun blur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        repeat(3) {
            boxH(pixels, tmp, w, h, radius)
            boxV(tmp, pixels, w, h, radius)
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun boxH(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = 2 * r + 1
        for (y in 0 until h) {
            var ra = 0; var rr = 0; var rg = 0; var rb = 0
            val row = y * w
            for (i in -r..r) {
                val p = src[row + i.coerceIn(0, w - 1)]
                ra += p ushr 24; rr += (p shr 16) and 0xFF; rg += (p shr 8) and 0xFF; rb += p and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = ((ra / div) shl 24) or ((rr / div) shl 16) or ((rg / div) shl 8) or (rb / div)
                val pOut = src[row + (x - r).coerceIn(0, w - 1)]
                val pIn = src[row + (x + r + 1).coerceIn(0, w - 1)]
                ra += (pIn ushr 24) - (pOut ushr 24)
                rr += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                rg += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                rb += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }

    private fun boxV(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = 2 * r + 1
        for (x in 0 until w) {
            var ra = 0; var rr = 0; var rg = 0; var rb = 0
            for (i in -r..r) {
                val p = src[i.coerceIn(0, h - 1) * w + x]
                ra += p ushr 24; rr += (p shr 16) and 0xFF; rg += (p shr 8) and 0xFF; rb += p and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = ((ra / div) shl 24) or ((rr / div) shl 16) or ((rg / div) shl 8) or (rb / div)
                val pOut = src[(y - r).coerceIn(0, h - 1) * w + x]
                val pIn = src[(y + r + 1).coerceIn(0, h - 1) * w + x]
                ra += (pIn ushr 24) - (pOut ushr 24)
                rr += ((pIn shr 16) and 0xFF) - ((pOut shr 16) and 0xFF)
                rg += ((pIn shr 8) and 0xFF) - ((pOut shr 8) and 0xFF)
                rb += (pIn and 0xFF) - (pOut and 0xFF)
            }
        }
    }
}

/** 内蔵の壁紙 (コードで生成するグラデーション)。 */
object BuiltinWallpapers {

    data class Blob(val cx: Float, val cy: Float, val r: Float, val color: Int)

    data class Spec(@StringRes val name: Int, val base: IntArray, val blobs: List<Blob>)

    val all: List<Spec> = listOf(
        Spec(
            R.string.wp_liquid_blue,
            intArrayOf(0xFF0B1E5B.toInt(), 0xFF1D4ED8.toInt(), 0xFF0EA5E9.toInt()),
            listOf(Blob(0.15f, 0.2f, 0.55f, 0xCC38BDF8.toInt()), Blob(0.85f, 0.55f, 0.6f, 0xAA6366F1.toInt()), Blob(0.3f, 0.95f, 0.5f, 0x9922D3EE.toInt())),
        ),
        Spec(
            R.string.wp_sunrise,
            intArrayOf(0xFFFF7A59.toInt(), 0xFFFF4F8B.toInt(), 0xFF7C3AED.toInt()),
            listOf(Blob(0.8f, 0.15f, 0.5f, 0xCCFFD166.toInt()), Blob(0.1f, 0.6f, 0.6f, 0xAAFF5DA2.toInt()), Blob(0.7f, 0.95f, 0.55f, 0x995B21B6.toInt())),
        ),
        Spec(
            R.string.wp_aurora,
            intArrayOf(0xFF042F2E.toInt(), 0xFF0F766E.toInt(), 0xFF4C1D95.toInt()),
            listOf(Blob(0.2f, 0.25f, 0.55f, 0xBB34D399.toInt()), Blob(0.9f, 0.45f, 0.5f, 0xAA22D3EE.toInt()), Blob(0.4f, 0.85f, 0.6f, 0xAAA855F7.toInt())),
        ),
        Spec(
            R.string.wp_bloom,
            intArrayOf(0xFFFDE2E4.toInt(), 0xFFFBCFE8.toInt(), 0xFFE9D5FF.toInt()),
            listOf(Blob(0.25f, 0.3f, 0.5f, 0xCCF472B6.toInt()), Blob(0.8f, 0.6f, 0.55f, 0xAAC084FC.toInt()), Blob(0.2f, 0.9f, 0.45f, 0x99FDA4AF.toInt())),
        ),
        Spec(
            R.string.wp_graphite,
            intArrayOf(0xFF1C1C1E.toInt(), 0xFF2C2C2E.toInt(), 0xFF000000.toInt()),
            listOf(Blob(0.2f, 0.2f, 0.5f, 0x66636366.toInt()), Blob(0.85f, 0.7f, 0.55f, 0x553A3A3C.toInt())),
        ),
        Spec(
            R.string.wp_ocean_night,
            intArrayOf(0xFF020617.toInt(), 0xFF1E1B4B.toInt(), 0xFF0C4A6E.toInt()),
            listOf(Blob(0.75f, 0.2f, 0.45f, 0x993B82F6.toInt()), Blob(0.2f, 0.7f, 0.55f, 0x886366F1.toInt()), Blob(0.6f, 1.0f, 0.5f, 0x7706B6D4.toInt())),
        ),
        Spec(
            R.string.wp_meadow,
            intArrayOf(0xFFD9F99D.toInt(), 0xFF4ADE80.toInt(), 0xFF0F766E.toInt()),
            listOf(Blob(0.8f, 0.2f, 0.5f, 0xBBFDE047.toInt()), Blob(0.15f, 0.5f, 0.55f, 0x9922C55E.toInt()), Blob(0.6f, 0.95f, 0.5f, 0x8814B8A6.toInt())),
        ),
        Spec(
            R.string.wp_ember,
            intArrayOf(0xFF450A0A.toInt(), 0xFFB91C1C.toInt(), 0xFFF59E0B.toInt()),
            listOf(Blob(0.25f, 0.25f, 0.5f, 0xAAF97316.toInt()), Blob(0.85f, 0.6f, 0.55f, 0x99DC2626.toInt()), Blob(0.3f, 0.95f, 0.5f, 0x88FBBF24.toInt())),
        ),
    )

    fun render(index: Int, width: Int, height: Int): Bitmap {
        val spec = all[index.coerceIn(all.indices)]
        val bmp = createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1))
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        p.shader = LinearGradient(0f, 0f, width * 0.35f, height.toFloat(), spec.base, null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        val m = max(width, height).toFloat()
        for (b in spec.blobs) {
            p.shader = RadialGradient(b.cx * width, b.cy * height, b.r * m, intArrayOf(b.color, b.color and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        }
        // うっすらとした光の帯 (Liquid Glass の映り込み風)
        p.shader = LinearGradient(0f, height * 0.25f, width.toFloat(), height * 0.55f, intArrayOf(0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        return bmp
    }
}

/**
 * Liquid Glass の下地にする壁紙 (画面サイズにスケールして描く)。
 * - [light]: 画面の 1/2 解像度・弱いぼかし。クリア寄りのときに背景がはっきり、かつ粗くならずに見える
 * - [heavy]: 画面の 1/4 解像度・強いぼかし。色合い寄りのとき、および文字を載せるパネルで使う
 * どちらも GPU 上の HARDWARE ビットマップ (Java ヒープを消費しない)。
 */
/**
 * ガラス素材用のぼかした壁紙。[luma] は Dev-Dev 版だけが作る、壁紙の明るさの粗い表 (見やすさの自動補正に使う)。
 */
data class Backdrop(val light: ImageBitmap, val heavy: ImageBitmap, val luma: LumaGrid? = null)

/**
 * 壁紙の相対輝度 (0〜1、線形の明るさ) を升目ごとに並べた表。[heavy] のぼかした壁紙と同じ範囲を覆う。
 * 相対輝度は WCAG / Rec.709 の式 (sRGB を線形に戻して 0.2126R + 0.7152G + 0.0722B)。
 */
class LumaGrid(val columns: Int, val rows: Int, val values: FloatArray) {
    companion object {
        fun from(bmp: Bitmap, columns: Int): LumaGrid {
            val cols = columns.coerceAtLeast(2)
            val rows = (cols * bmp.height / bmp.width.toFloat()).toInt().coerceAtLeast(2)
            val tiny = bmp.scale(cols, rows)
            val px = IntArray(cols * rows)
            tiny.getPixels(px, 0, cols, 0, 0, cols, rows)
            return LumaGrid(cols, rows, FloatArray(px.size) { ColorUtils.calculateLuminance(px[it] or 0xFF000000.toInt()).toFloat() })
        }
    }
}

data class WallpaperState(
    /** ランチャー自身が描く壁紙。null の場合はシステム壁紙をウィンドウ越しに表示する。 */
    val image: ImageBitmap? = null,
    /** ガラス素材用のぼかし済み背景。読めない場合 (Android 13+ のシステム壁紙など) は null。 */
    val backdrop: Backdrop? = null,
    val averageColor: Int = 0xFF3A3A3C.toInt(),
    val isDark: Boolean = true,
)

class WallpaperRepository(private val context: Context, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(WallpaperState())
    val state: StateFlow<WallpaperState> = _state.asStateFlow()

    /** 写真壁紙の元画像 (切り抜かずに保存し、表示する画面に合わせて [WallpaperCropMath] で切り抜く)。 */
    private val sourceFile get() = File(context.filesDir, "wallpaper_source.jpg")
    /** 選んだばかりで、編集画面で「設定」を押す前の写真。キャンセルすれば前の写真のまま。 */
    private val pendingFile get() = File(context.filesDir, "wallpaper_pending.jpg")
    /** 以前の形式 (取り込み時に画面サイズで切り抜いたもの)。元画像がなければこれを元画像として使う。 */
    private val legacyFile get() = File(context.filesDir, "wallpaper_custom.jpg")
    private var lastKey: String? = null
    private var job: Job? = null
    private var currentSource = WallpaperSource.BUILTIN
    private var currentBuiltin = 0
    private var currentCrop = WallpaperCrop()
    /** 壁紙を作る大きさ。ホーム画面の実際の大きさ (setViewSize) が分かるまでは [screenSize]。 */
    private var buildSize: Pair<Int, Int>? = null

    init {
        // システム壁紙の変更を検知する。リスナーは Android 8.1 以降、それより前は壁紙変更のブロードキャスト
        val onChanged = { if (currentSource == WallpaperSource.SYSTEM) refresh(currentSource, currentBuiltin, currentCrop, force = true) }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                WallpaperManager.getInstance(context).addOnColorsChangedListener({ _, _ -> onChanged() }, Handler(Looper.getMainLooper()))
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(
                    object : BroadcastReceiver() {
                        override fun onReceive(c: Context?, intent: Intent?) = onChanged()
                    },
                    IntentFilter(Intent.ACTION_WALLPAPER_CHANGED),
                )
            }
        }
    }

    fun refresh(source: WallpaperSource, builtin: Int, crop: WallpaperCrop = currentCrop, force: Boolean = false) {
        currentSource = source
        currentBuiltin = builtin
        currentCrop = crop
        val (w, h) = targetSize()
        val key = "$source:$builtin:${sourcePhoto()?.lastModified()}:$crop:${w}x$h"
        if (!force && key == lastKey) return
        lastKey = key
        job?.cancel()
        job = scope.launch {
            val st = withContext(Dispatchers.Default) { runCatching { build(source, builtin, crop, w, h) }.getOrDefault(WallpaperState()) }
            _state.value = st
        }
    }

    /**
     * ホーム画面の実際の大きさ。折りたたみの開閉や画面の回転で縦横比・大きさが大きく変わったら、その画面に合わせて壁紙を作り直す
     * (以前は作ったときの大きさのまま拡大され、Liquid Glass の透かし位置もずれていた)。小さな差では作り直さない。
     */
    fun setViewSize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val (cw, ch) = targetSize()
        val aspect = w.toFloat() / h
        val current = cw.toFloat() / ch
        val aspectChanged = abs(aspect - current) / current > 0.08f
        val sizeChanged = abs(w - cw) > cw * 0.25f || abs(h - ch) > ch * 0.25f
        if (!aspectChanged && !sizeChanged) return
        buildSize = w to h
        refresh(currentSource, currentBuiltin, currentCrop)
    }

    private fun targetSize(): Pair<Int, Int> = buildSize ?: screenSize()

    private fun sourcePhoto(): File? = sourceFile.takeIf { it.exists() } ?: legacyFile.takeIf { it.exists() }

    fun screenSize(): Pair<Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        val (w, h) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
        // 縦向き基準
        return minOf(w, h) to maxOf(w, h)
    }

    private fun build(source: WallpaperSource, builtin: Int, crop: WallpaperCrop, w: Int, h: Int): WallpaperState {
        return when (source) {
            WallpaperSource.BUILTIN -> fromBitmap(BuiltinWallpapers.render(builtin, w / 2, h / 2), w, h, showImage = true)
            WallpaperSource.CUSTOM -> {
                val bmp = sourcePhoto()?.let { decodeCropped(it, w, h, crop) }
                if (bmp != null) fromBitmap(bmp, w, h, showImage = true) else fromBitmap(BuiltinWallpapers.render(builtin, w / 2, h / 2), w, h, showImage = true)
            }
            WallpaperSource.SYSTEM -> {
                val wm = WallpaperManager.getInstance(context)
                // Android 13 以降は権限がないと読めないことが多い。その場合はぼかし無しのガラスになる。
                val drawable = runCatching { wm.drawable }.getOrNull()
                val bmp = drawable?.let { d -> runCatching { centerCrop(d.toBitmap(), w / 2, h / 2) }.getOrNull() }
                // 壁紙の色 (WallpaperColors) は Android 8.1 以降
                val primary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    runCatching { wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb() }.getOrNull()
                } else {
                    null
                } ?: 0xFF3A3A3C.toInt()
                if (bmp != null) {
                    fromBitmap(bmp, w, h, showImage = false)
                } else {
                    WallpaperState(image = null, backdrop = null, averageColor = primary, isDark = ColorUtils.calculateLuminance(primary) < 0.5)
                }
            }
        }
    }

    private fun fromBitmap(bmp: Bitmap, w: Int, h: Int, showImage: Boolean): WallpaperState {
        // 弱ぼかし: 画面の 1/2 解像度。クリア寄りでぼかしが弱くても拡大時に粗さが出ない
        val light = BlurUtils.blur(bmp.scale((w / 2).coerceAtLeast(8), (h / 2).coerceAtLeast(8)), 3)
        // 強ぼかし: 1/4 解像度で十分 (従来の 1/6・半径 10 と同等の効き具合で、より滑らか)
        val heavySource = bmp.scale((w / 4).coerceAtLeast(8), (h / 4).coerceAtLeast(8))
        val heavy = BlurUtils.blur(heavySource, 15)
        val avg = average(heavySource)
        return WallpaperState(
            image = if (showImage) bmp.toGpu().asImageBitmap() else null,
            backdrop = Backdrop(
                light.toGpu().asImageBitmap(),
                heavy.toGpu().asImageBitmap(),
                luma = if (LiquidTuning.enabled) LumaGrid.from(heavy, LiquidTuning.legibility.gridColumns) else null,
            ),
            averageColor = avg,
            isDark = ColorUtils.calculateLuminance(avg) < 0.55,
        )
    }

    /** 描画専用のビットマップを GPU メモリへ移す (Java ヒープの節約とテクスチャ転送の削減)。HARDWARE は Android 8.0 以降。 */
    private fun Bitmap.toGpu(): Bitmap =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: this else this

    private fun average(bmp: Bitmap): Int {
        val tiny = bmp.scale(1, 1)
        return tiny.getPixel(0, 0) or 0xFF000000.toInt()
    }

    private fun centerCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val scale = max(w.toFloat() / src.width, h.toFloat() / src.height)
        val sw = (w / scale).roundToInt().coerceAtMost(src.width)
        val sh = (h / scale).roundToInt().coerceAtMost(src.height)
        val left = (src.width - sw) / 2
        val top = (src.height - sh) / 2
        val out = createBitmap(w, h)
        Canvas(out).drawBitmap(src, Rect(left, top, left + sw, top + sh), RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** 元画像から、画面 (w×h) に表示する範囲 ([WallpaperCropMath.rect]) を切り抜いて w×h にする。 */
    private fun decodeCropped(file: File, w: Int, h: Int, crop: WallpaperCrop): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val rect = WallpaperCropMath.rect(bounds.outWidth, bounds.outHeight, w, h, crop)
        var sample = 1
        while (rect.width() / (sample * 2) >= w && rect.height() / (sample * 2) >= h) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val sx = bmp.width / bounds.outWidth.toFloat()
        val sy = bmp.height / bounds.outHeight.toFloat()
        val src = Rect(
            (rect.left * sx).roundToInt(),
            (rect.top * sy).roundToInt(),
            (rect.right * sx).roundToInt().coerceAtMost(bmp.width),
            (rect.bottom * sy).roundToInt().coerceAtMost(bmp.height),
        )
        val out = createBitmap(w, h)
        Canvas(out).drawBitmap(bmp, src, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /**
     * 選んだ写真を取り込む (切り抜かずに、長辺 [MAX_PHOTO_SIDE] までに縮小して保存)。
     * この時点では壁紙は変わらない。編集画面で位置を決めて [commitPendingPhoto] したときに使われる。
     */
    suspend fun importPhoto(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) decodeWithImageDecoder(uri) else decodeLegacy(uri) ?: return@runCatching false
            pendingFile.outputStream().use { decoded.compress(Bitmap.CompressFormat.JPEG, 94, it) }
            true
        }.getOrDefault(false)
    }

    /** 編集画面で「設定」を押したとき: 選んだ写真を壁紙の元画像にする。 */
    suspend fun commitPendingPhoto(): Boolean = withContext(Dispatchers.IO) {
        if (!pendingFile.exists()) return@withContext sourcePhoto() != null
        sourceFile.delete()
        val ok = pendingFile.renameTo(sourceFile)
        if (ok) legacyFile.delete()
        ok
    }

    /** 編集画面でキャンセルしたとき: 選んだ写真を捨てる (前の壁紙のまま)。 */
    fun discardPendingPhoto() {
        pendingFile.delete()
    }

    /** 編集画面に表示する写真 (選んだばかりの写真か、今の元画像)。長辺 [maxSide] 程度に縮小して読む。 */
    suspend fun loadPhotoForEditor(pending: Boolean, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        val file = if (pending) pendingFile.takeIf { it.exists() } else sourcePhoto()
        file ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val s = (MAX_PHOTO_SIDE.toFloat() / max(info.size.width, info.size.height)).coerceAtMost(1f)
            decoder.setTargetSize((info.size.width * s).roundToInt().coerceAtLeast(1), (info.size.height * s).roundToInt().coerceAtLeast(1))
        }
    }

    /** Android 8.1 以前: BitmapFactory で縮小して読み、EXIF の向きを反映する (ImageDecoder は自動で反映する)。 */
    private fun decodeLegacy(uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        val orientation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val swap = orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_ROTATE_270
        val srcW = if (swap) bounds.outHeight else bounds.outWidth
        val srcH = if (swap) bounds.outWidth else bounds.outHeight
        var sample = 1
        while (max(srcW, srcH) / (sample * 2) >= MAX_PHOTO_SIDE) sample *= 2
        val bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bmp
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)
    }

    /** 現在のランチャー壁紙をシステム壁紙 (ホーム/ロック) にも設定する。 */
    suspend fun applyToSystem(source: WallpaperSource, builtin: Int, flags: Int, crop: WallpaperCrop): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val (w, h) = screenSize()
            val bmp = when (source) {
                WallpaperSource.CUSTOM -> sourcePhoto()?.let { decodeCropped(it, w, h, crop) } ?: BuiltinWallpapers.render(builtin, w, h)
                else -> BuiltinWallpapers.render(builtin, w, h)
            }
            val manager = WallpaperManager.getInstance(context)
            // ホーム/ロックを分けて設定できるのは Android 7.0 以降 (6.0 は 1 枚の壁紙が両方に使われる)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) manager.setBitmap(bmp, null, true, flags) else manager.setBitmap(bmp)
            true
        }.getOrDefault(false)
    }

    fun hasCustomPhoto(): Boolean = sourcePhoto() != null

    fun previewBuiltin(index: Int, w: Int, h: Int): Bitmap = BuiltinWallpapers.render(index, w, h)

    companion object {
        /** 取り込む写真の長辺の上限 (大きな画面で拡大しても粗くならず、メモリも使いすぎない)。 */
        const val MAX_PHOTO_SIDE = 3200

        fun isLight(color: Int) = ColorUtils.calculateLuminance(color) > 0.6 || Color.alpha(color) < 80
    }
}

/** 写真壁紙の切り抜き範囲の計算 (壁紙の作成と編集画面で共通)。 */
object WallpaperCropMath {
    /**
     * 画面 (w×h) に表示する、元画像 (iw×ih) の範囲 (元画像の座標)。
     * 拡大率 1 で画面を覆う最小の範囲 (中央切り抜きと同じ大きさ) になり、中心は写真の外に出ないように寄せる。
     */
    fun rect(iw: Int, ih: Int, w: Int, h: Int, crop: WallpaperCrop): RectF {
        val base = min(iw / w.toFloat(), ih / h.toFloat())
        val scale = base / crop.zoom.coerceAtLeast(1f)
        val cw = w * scale
        val ch = h * scale
        val cx = (crop.cx * iw).coerceIn(cw / 2f, iw - cw / 2f)
        val cy = (crop.cy * ih).coerceIn(ch / 2f, ih - ch / 2f)
        return RectF(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f)
    }
}
