package com.yangshengzhou.moline.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.LeafGroupCard
import com.yangshengzhou.moline.ui.LeafRowDivider

/** 帮助条目：标题资源 to 正文资源，序号由 forEachIndexed 生成。 */
private val helpItems = listOf(
    R.string.help_gesture_title to R.string.help_gesture_text,
    R.string.help_canvas_title to R.string.help_canvas_text,
    R.string.help_measure_title to R.string.help_measure_text,
    R.string.help_inspect_title to R.string.help_inspect_text,
    R.string.help_annotate_title to R.string.help_annotate_text,
    R.string.help_search_title to R.string.help_search_text,
    R.string.help_layout_title to R.string.help_layout_text,
    R.string.help_compare_title to R.string.help_compare_text,
    R.string.help_export_title to R.string.help_export_text,
    R.string.help_library_title to R.string.help_library_text,
)

/** 帮助页（ADR-015）：手势、画布、测量、属性、导出、图纸库说明，分组卡片布局。 */
@Composable
fun HelpScreen(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        LeafGroupCard {
            helpItems.forEachIndexed { index, (titleRes, textRes) ->
                if (index > 0) LeafRowDivider()
                HelpItem(index, titleRes, textRes)
            }
        }
    }
}

@Composable
private fun HelpItem(index: Int, @androidx.annotation.StringRes titleRes: Int, @androidx.annotation.StringRes textRes: Int) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary,
            ) {
                Text(
                    text = (index + 1).toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Spacer(Modifier.size(10.dp))
            Text(text = stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
