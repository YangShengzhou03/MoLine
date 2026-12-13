package com.yangshengzhou.moline.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.data.Thumbnails
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.theme.LeafAlpha

/**
 * 图纸缩略图：异步加载并缓存（[Thumbnails]），未就绪时显示品牌蓝文件占位图标。
 * 封面容器比例由调用方用 [androidx.compose.foundation.layout.aspectRatio] 控制。
 */
@Composable
fun ThumbImage(
    uri: String,
    contentDescription: String?,
    client: ParserClient,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val fallback = remember { Thumbnails.defaultTypeface(context) }
    var bitmap by remember(uri) { mutableStateOf(Thumbnails.getCached(uri)) }
    LaunchedEffect(uri) {
        if (bitmap == null) {
            Thumbnails.load(context, client, uri, fallback)?.let { bitmap = it }
        }
    }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                // Fit 而非 Crop：缩略图必须完整呈现图纸（裁边会误导用户以为图面缺失）
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = LeafAlpha.Inactive),
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
