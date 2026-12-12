package com.yangshengzhou.moline.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.ui.theme.LeafRadius

/**
 * 统一空态：以「折角图纸」线稿替代通用浅色圆形大图标，贴合 CAD 看图场景。
 * 线稿 + 图标 + 标题 + 说明 + 胶囊主操作，纯色无渐变。
 */
@Composable
fun EmptyState(
    title: String,
    hint: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Description,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val lineColor = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // 折角图纸线稿：外框 + 右上折角 + 两条示意线，图标落在纸面中央
        Box(
            modifier = Modifier.size(104.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(96.dp)) {
                val w = size.width
                val h = size.height
                val fold = 18.dp.toPx()
                val stroke = 1.5.dp.toPx()
                val radius = 8.dp.toPx()
                // 纸面轮廓（右上留折角）
                val outline = Path().apply {
                    moveTo(0f, radius)
                    quadraticTo(0f, 0f, radius, 0f)
                    lineTo(w - fold, 0f)
                    lineTo(w, fold)
                    lineTo(w, h - radius)
                    quadraticTo(w, h, w - radius, h)
                    lineTo(radius, h)
                    quadraticTo(0f, h, 0f, h - radius)
                    close()
                }
                drawPath(outline, lineColor.copy(alpha = 0.55f), style = Stroke(stroke))
                // 折角折线
                drawLine(
                    color = lineColor.copy(alpha = 0.55f),
                    start = Offset(w - fold, 0f),
                    end = Offset(w - fold, fold),
                    strokeWidth = stroke,
                )
                drawLine(
                    color = lineColor.copy(alpha = 0.55f),
                    start = Offset(w - fold, fold),
                    end = Offset(w, fold),
                    strokeWidth = stroke,
                )
                // 纸面示意横线（左上两道短横，像图纸标注）
                val lineAlpha = 0.28f
                drawLine(
                    color = lineColor.copy(alpha = lineAlpha),
                    start = Offset(w * 0.12f, h * 0.24f),
                    end = Offset(w * 0.46f, h * 0.24f),
                    strokeWidth = stroke,
                )
                drawLine(
                    color = lineColor.copy(alpha = lineAlpha),
                    start = Offset(w * 0.12f, h * 0.32f),
                    end = Offset(w * 0.36f, h * 0.32f),
                    strokeWidth = stroke,
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction, shape = LeafRadius.Capsule) {
                Text(actionLabel)
            }
        }
    }
}
