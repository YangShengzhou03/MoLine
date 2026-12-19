package com.yangshengzhou.moline.ui.screen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.LeafTopBar
import com.yangshengzhou.moline.ui.theme.LeafRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/**
 * 栅格查看屏：位图（PNG/JPG/BMP/WEBP/GIF）与 PDF。
 * 与矢量管线完全独立——栅格内容不做测量/图层/BOM，只做缩放、平移与翻页。
 */
@Composable
fun RasterViewerScreen(
    file: File,
    kind: String,
    name: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        // 顶栏与其他页统一（flat 灰底融合画布），返回钮带无障碍描述
        LeafTopBar(
            title = name,
            flat = true,
            navigation = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
            },
        )

        if (kind == "PDF") {
            PdfContent(file)
        } else {
            ImageContent(file, kind)
        }
    }
}

@Composable
private fun ImageContent(file: File, kind: String) {
    var loading by remember(file) { mutableStateOf(true) }
    val decoded = produceState<DecodedImage?>(null, file) {
        val result = withContext(Dispatchers.IO) { decodeSampled(file, MAX_DIMENSION) }
        val old = value
        value = result
        loading = false
        // 切换文件/重新解码后回收旧位图，避免大图累积导致 OOM
        old?.bitmap?.takeIf { !it.isRecycled }?.let { runCatching { it.recycle() } }
    }.value

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator()
        } else if (decoded == null) {
            Text(
                text = stringResource(
                    if (unsupportedByOs(kind)) R.string.raster_unsupported_os else R.string.raster_error,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            ZoomableImage(decoded.bitmap)
            InfoBadge(
                text = stringResource(R.string.raster_info_image, kind, decoded.width, decoded.height),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .navigationBarsPadding(),
            )
        }
    }
}

/** 底部信息胶囊：半透明底 + 圆角，浮于画布之上；位置由调用方通过 [modifier] 指定。 */
@Composable
private fun InfoBadge(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                LeafRadius.Capsule,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/**
     * 缩放/平移查看器：双指缩放、拖动平移，支持 90° 步进旋转；
     * 右下角提供旋转与复位两个操作。
     */
@Composable
private fun ZoomableImage(bitmap: Bitmap) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var rotation by remember { mutableFloatStateOf(0f) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
                    offset = Offset(offset.x + pan.x, offset.y + pan.y)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    rotationZ = rotation
                    translationX = offset.x
                    translationY = offset.y
                },
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .navigationBarsPadding(),
        ) {
            // 旋转：横向长图查看时切换方向
            IconButton(
                onClick = { rotation = (rotation + 90f) % 360f },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                    contentDescription = stringResource(R.string.raster_rotate),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 复位视图：双指缩放/平移/旋转后一键回到适应屏幕
            IconButton(
                onClick = {
                    scale = 1f
                    offset = Offset.Zero
                    rotation = 0f
                },
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = stringResource(R.string.raster_reset),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PdfContent(file: File) {
    var handle by remember(file) { mutableStateOf<PdfHandle?>(null) }
    var failed by remember(file) { mutableStateOf(false) }
    DisposableEffect(file) {
        val h = runCatching {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            try {
                PdfHandle(PdfRenderer(pfd), pfd)
            } catch (t: Throwable) {
                // 渲染器创建失败时关闭描述符，避免泄漏
                runCatching { pfd.close() }
                throw t
            }
        }.getOrNull()
        handle = h
        failed = h == null
        onDispose { h?.close() }
    }

    val pdf = handle
    if (pdf == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (failed) {
                Text(
                    text = stringResource(R.string.raster_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
            } else {
                CircularProgressIndicator()
            }
        }
        return
    }

    var pageIndex by remember(file) { mutableIntStateOf(0) }
    var loading by remember(file, pageIndex) { mutableStateOf(true) }
    val page = produceState<Bitmap?>(null, pageIndex, pdf) {
        loading = true
        val rendered = withContext(Dispatchers.IO) {
            runCatching { pdf.withLock { renderPage(pdf.renderer, pageIndex) } }.getOrNull()
        }
        val old = value
        value = rendered
        loading = false
        // 翻页后回收上一页位图，避免长文档累积导致 OOM
        if (old != null && old !== rendered) {
            runCatching { old.recycle() }
        }
    }.value
    // 退出页签/翻页时回收当前页位图（produceState 已回收旧值，isRecycled 防重复）
    DisposableEffect(pdf, pageIndex) {
        onDispose {
            page?.takeIf { !it.isRecycled }?.let { runCatching { it.recycle() } }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            CircularProgressIndicator()
        } else if (page == null) {
            Text(
                text = stringResource(R.string.raster_error),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            ZoomableImage(page)
        }

        // 底部信息：格式 + 页数；多页时再附页码翻页条
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            InfoBadge(text = stringResource(R.string.raster_info_pdf, "PDF", pdf.pageCount))
            if (pdf.pageCount > 1) {
                Row(
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            LeafRadius.Capsule,
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = { if (pageIndex > 0) pageIndex-- },
                        enabled = pageIndex > 0,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = stringResource(R.string.raster_prev))
                    }
                    Text(
                        text = stringResource(R.string.raster_page, pageIndex + 1, pdf.pageCount),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    FilledTonalIconButton(
                        onClick = { if (pageIndex < pdf.pageCount - 1) pageIndex++ },
                        enabled = pageIndex < pdf.pageCount - 1,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.ChevronRight, contentDescription = stringResource(R.string.raster_next))
                    }
                }
            }
        }
    }
}

/** PDF 渲染句柄：页面渲染期间持有渲染器与文件描述符，退出时统一释放。 */
private class PdfHandle(val renderer: PdfRenderer, private val pfd: ParcelFileDescriptor) {
    val pageCount: Int = renderer.pageCount

    /**
     * PdfRenderer 非线程安全：页面 render 与退出时的 close 必须串行化，
     * 否则组合退出瞬间若渲染仍在进行，两个线程会并发操作同一 native 句柄导致原生崩溃。
     */
    private val lock = Any()

    fun <T> withLock(block: () -> T): T = synchronized(lock) { block() }

    fun close() = withLock {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

private const val MAX_DIMENSION = 2560
private const val MIN_SCALE = 0.4f
private const val MAX_SCALE = 10f

/** 解码结果：位图 + 原始像素尺寸（信息条展示用）。 */
private class DecodedImage(val bitmap: Bitmap, val width: Int, val height: Int)

/** 当前系统版本是否不支持该图片格式（HEIF 需 API 28+，AVIF 需 API 31+）。 */
private fun unsupportedByOs(kind: String): Boolean = when (kind) {
    "HEIF" -> Build.VERSION.SDK_INT < Build.VERSION_CODES.P
    "AVIF" -> Build.VERSION.SDK_INT < Build.VERSION_CODES.S
    else -> false
}

/** 按最大边长降采样解码，避免大图直接 OOM；失败返回 null。 */
private fun decodeSampled(file: File, maxDim: Int): DecodedImage? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    val longest = max(bounds.outWidth, bounds.outHeight)
    while (longest / sample > maxDim) sample *= 2
    // 先按采样解码；若仍 OOM，逐级加大采样重试
    var attempt = sample
    repeat(4) {
        val bmp = runCatching {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = attempt },
            )
        }.getOrNull()
        if (bmp != null) return DecodedImage(bmp, bounds.outWidth, bounds.outHeight)
        attempt *= 2
    }
    return null
}

/** 渲染单页为位图：长边限制在 [MAX_DIMENSION]，白底。 */
private fun renderPage(renderer: PdfRenderer, index: Int): Bitmap {
    val page = renderer.openPage(index)
    try {
        val scale = minOf(1f, MAX_DIMENSION.toFloat() / max(page.width, page.height))
        val w = (page.width * scale).toInt().coerceAtLeast(1)
        val h = (page.height * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bmp
    } finally {
        page.close()
    }
}
