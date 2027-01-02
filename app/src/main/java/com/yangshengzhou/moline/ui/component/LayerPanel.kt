package com.yangshengzhou.moline.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.core.Layer

/** 图层列表面板：显示图层名、实体数量与可见性开关，可滚动并关闭。 */
@Composable
fun LayerPanel(
    modifier: Modifier = Modifier,
    layers: List<Layer>,
    hiddenLayers: Set<Int>,
    entityCounts: IntArray = IntArray(0),
    /** 传了就在图层名前画一个颜色点，颜色由调用方按画布底色解析 */
    swatch: ((Layer) -> Color)? = null,
    onToggle: (Int, Boolean) -> Unit,
    onClose: () -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = stringResource(R.string.layer), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            for (layer in layers) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = !hiddenLayers.contains(layer.index),
                        onCheckedChange = { onToggle(layer.index, it) },
                        modifier = Modifier.semantics { contentDescription = layer.name },
                    )
                    if (swatch != null) {
                        Box(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(swatch(layer)),
                        )
                    }
                    Text(
                        text = layer.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // 实体数量：隐藏/冻结层灰显，帮助用户判断哪些层值得开关
                    val count = entityCounts.getOrNull(layer.index) ?: 0
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        }
    }
}

