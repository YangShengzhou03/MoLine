package com.yangshengzhou.moline.ui.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.theme.LeafRadius

/** 上次崩溃日志：仅本地导出，不自动上传。 */
@Composable
fun CrashLogDialog(
    onExport: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = {},
        shape = LeafRadius.Dialog,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.crash_title)) },
        text = {
            Text(
                text = stringResource(R.string.crash_text),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        confirmButton = {
            TextButton(onClick = onExport) { Text(stringResource(R.string.crash_export)) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.crash_close)) }
        },
    )
}


