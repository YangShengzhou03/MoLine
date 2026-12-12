package com.yangshengzhou.moline.ui.screen

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.FontStore
import com.yangshengzhou.moline.data.LanguageMode
import com.yangshengzhou.moline.data.ThemeMode
import com.yangshengzhou.moline.engine.MeasureUnit
import com.yangshengzhou.moline.ui.LeafGroupCard
import com.yangshengzhou.moline.ui.LeafTintedIconCircle
import com.yangshengzhou.moline.ui.LeafTopBar
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/**
 * 我页（ADR-025 全量重写）：
 * Hero 资料卡（圆角 Logo + 应用名 + 标语 + 统计徽标）
 * → 四宫格快捷功能（设置 / 帮助 / 清除记录 / 关于）
 * → 版本页脚。子页（设置 / 帮助 / 关于）以页面态覆盖。
 */
@Composable
fun MoreScreen(
    measureUnit: MeasureUnit,
    exportFactor: Int,
    themeMode: ThemeMode,
    keepScreenOn: Boolean,
    languageMode: LanguageMode,
    thumbCacheSize: Long?,
    showGrid: Boolean,
    lineWidths: Boolean,
    textScale: Int,
    measureDecimals: Int,
    fontStore: FontStore,
    fontMap: Map<String, String>,
    importedFonts: List<String>,
    onUnitChange: (MeasureUnit) -> Unit,
    onFactorChange: (Int) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (LanguageMode) -> Unit,
    onShowGridChange: (Boolean) -> Unit,
    onLineWidthsChange: (Boolean) -> Unit,
    onTextScaleChange: (Int) -> Unit,
    onMeasureDecimalsChange: (Int) -> Unit,
    onFontMapChange: (Map<String, String>) -> Unit,
    onImportedFontsChange: (List<String>) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onClearThumbCache: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by rememberSaveable { mutableStateOf(MorePage.MAIN) }
    var showClear by rememberSaveable { mutableStateOf(false) }

    // 子页（设置/帮助/关于）下返回键先回到「我」主区，再由外层返回首页。
    androidx.activity.compose.BackHandler(enabled = page != MorePage.MAIN) {
        page = MorePage.MAIN
    }

    when (page) {
        // 设置页为两级结构（ADR-029/031），自含顶栏、返回钮与内部子页导航
        MorePage.SETTINGS -> SettingsScreen(
            measureUnit = measureUnit,
            exportFactor = exportFactor,
            themeMode = themeMode,
            keepScreenOn = keepScreenOn,
            languageMode = languageMode,
            thumbCacheSize = thumbCacheSize,
            showGrid = showGrid,
            lineWidths = lineWidths,
            textScale = textScale,
            measureDecimals = measureDecimals,
            fontStore = fontStore,
            fontMap = fontMap,
            importedFonts = importedFonts,
            onUnitChange = onUnitChange,
            onFactorChange = onFactorChange,
            onThemeChange = onThemeChange,
            onLanguageChange = onLanguageChange,
            onShowGridChange = onShowGridChange,
            onLineWidthsChange = onLineWidthsChange,
            onTextScaleChange = onTextScaleChange,
            onMeasureDecimalsChange = onMeasureDecimalsChange,
            onFontMapChange = onFontMapChange,
            onImportedFontsChange = onImportedFontsChange,
            onKeepScreenOnChange = onKeepScreenOnChange,
            onClearThumbCache = onClearThumbCache,
            onBack = { page = MorePage.MAIN },
        )
        MorePage.HELP -> SubPage(R.string.help_title, onBack = { page = MorePage.MAIN }) {
            HelpScreen()
        }
        MorePage.FEEDBACK -> SubPage(R.string.feedback_title, onBack = { page = MorePage.MAIN }) {
            FeedbackScreen()
        }
        MorePage.MAIN -> MainContent(
            modifier = modifier,
            onSettings = { page = MorePage.SETTINGS },
            onHelp = { page = MorePage.HELP },
            onFeedback = { page = MorePage.FEEDBACK },
            onClear = { showClear = true },
        )
    }

    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            shape = LeafRadius.Dialog,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.more_clear_history)) },
            text = { Text(stringResource(R.string.clear_history_text)) },
            confirmButton = {
                TextButton(onClick = {
                    onClearHistory()
                    showClear = false
                }) { Text(stringResource(R.string.clear_history_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showClear = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun MainContent(
    onSettings: () -> Unit,
    onHelp: () -> Unit,
    onFeedback: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        // 无顶栏（ADR-026）：内容从 Hero 卡开始
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = LeafSpacing.ContentBottom),
        ) {
            Spacer(Modifier.height(8.dp))

            // Hero 资料卡：圆形 Logo + 应用名 + 标语 + 统计徽标
            LeafGroupCard(modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH)) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = LeafSpacing.CardInner,
                        vertical = 14.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 56dp 圆角应用图标（蓝图 M）
                    Image(
                        painter = painterResource(R.mipmap.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(LeafRadius.Card),
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.more_tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(LeafSpacing.Section))

            // 四宫格快捷功能：图标圆底在上、文字在下（主流「我」页宫格样式）
            LeafGroupCard(modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                ) {
                    QuickAction(
                        icon = Icons.Rounded.Settings,
                        labelRes = R.string.settings_title,
                        onClick = onSettings,
                        modifier = Modifier.weight(1f),
                    )
                    QuickAction(
                        icon = Icons.AutoMirrored.Rounded.HelpOutline,
                        labelRes = R.string.more_help,
                        onClick = onHelp,
                        modifier = Modifier.weight(1f),
                    )
                    QuickAction(
                        icon = Icons.Rounded.DeleteOutline,
                        labelRes = R.string.more_clear_history,
                        onClick = onClear,
                        modifier = Modifier.weight(1f),
                    )
                    QuickAction(
                        icon = Icons.Rounded.Feedback,
                        labelRes = R.string.feedback_title,
                        onClick = onFeedback,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** 宫格项：浅蓝圆形图标底 + 标签，整块可点（无 ripple，避免高亮溢出圆角）。 */
@Composable
private fun QuickAction(
    icon: ImageVector,
    @StringRes labelRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
    ) {
        LeafTintedIconCircle(icon = icon, circleSize = 44, iconSize = 22)
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun SubPage(
    @StringRes titleRes: Int,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .background(MaterialTheme.colorScheme.background),
    ) {
        LeafTopBar(
            title = stringResource(titleRes),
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
        content()
    }
}

private enum class MorePage { MAIN, SETTINGS, HELP, FEEDBACK }
