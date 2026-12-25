package com.yangshengzhou.moline.ui.screen

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.BuildConfig
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.FontStore
import com.yangshengzhou.moline.data.LanguageMode
import com.yangshengzhou.moline.data.ThemeMode
import com.yangshengzhou.moline.engine.MeasureUnit
import com.yangshengzhou.moline.ui.LeafGroupCard
import com.yangshengzhou.moline.ui.LeafRowDivider
import com.yangshengzhou.moline.ui.LeafTintedIconCircle
import com.yangshengzhou.moline.ui.LeafTopBar
import com.yangshengzhou.moline.ui.formatBytes
import com.yangshengzhou.moline.ui.theme.LeafAlpha
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/**
 * 我页：单机离线工具的本机信息页。
 * 无账号体系，故不设资料卡与宫格，改为「应用标识 + 支持格式 + 工作台 + 本机数据」的扁平列表，
 * 信息密度对齐专业 CAD 工具的设置入口。子页（设置 / 帮助 / 反馈）以页面态覆盖。
 */
@Composable
fun MoreScreen(
    measureUnit: MeasureUnit,
    exportFactor: Int,
    themeMode: ThemeMode,
    keepScreenOn: Boolean,
    languageMode: LanguageMode,
    thumbCacheSize: Long?,
    recordCount: Int,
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
    var showClearHistory by rememberSaveable { mutableStateOf(false) }

    // 子页（设置/帮助/反馈）下返回键先回到「我」主区，再由外层返回首页。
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
            thumbCacheSize = thumbCacheSize,
            recordCount = recordCount,
            onSettings = { page = MorePage.SETTINGS },
            onHelp = { page = MorePage.HELP },
            onFeedback = { page = MorePage.FEEDBACK },
            onClearCache = onClearThumbCache,
            onClearHistory = { showClearHistory = true },
            modifier = modifier,
        )
    }

    if (showClearHistory) {
        AlertDialog(
            onDismissRequest = { showClearHistory = false },
            shape = LeafRadius.Dialog,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.more_clear_history)) },
            text = { Text(stringResource(R.string.clear_history_text)) },
            confirmButton = {
                TextButton(onClick = {
                    onClearHistory()
                    showClearHistory = false
                }) { Text(stringResource(R.string.clear_history_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistory = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainContent(
    thumbCacheSize: Long?,
    recordCount: Int,
    onSettings: () -> Unit,
    onHelp: () -> Unit,
    onFeedback: () -> Unit,
    onClearCache: () -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LeafSpacing.ScreenH)
            .padding(top = 8.dp, bottom = LeafSpacing.ContentBottom),
        verticalArrangement = Arrangement.spacedBy(LeafSpacing.Section),
    ) {
        IdentityHeader()

        // 支持格式：本机直接可开的图纸与图片格式，替代主流「我」页的装饰性资料卡
        LeafGroupCard {
            Column(modifier = Modifier.padding(LeafSpacing.CardInner)) {
                Text(
                    text = stringResource(R.string.more_section_formats),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SUPPORTED_FORMATS.forEach { FormatBadge(it) }
                }
            }
        }

        LeafGroupCard {
            ListRow(
                icon = Icons.Rounded.Settings,
                title = stringResource(R.string.settings_title),
                summary = stringResource(R.string.more_settings_summary),
                onClick = onSettings,
            ) {
                Chevron()
            }
            LeafRowDivider(startIndent = 62)
            ListRow(
                icon = Icons.AutoMirrored.Rounded.HelpOutline,
                title = stringResource(R.string.more_help),
                summary = stringResource(R.string.more_help_summary),
                onClick = onHelp,
            ) {
                Chevron()
            }
            LeafRowDivider(startIndent = 62)
            ListRow(
                icon = Icons.Rounded.Feedback,
                title = stringResource(R.string.feedback_title),
                summary = stringResource(R.string.more_feedback_summary),
                onClick = onFeedback,
            ) {
                Chevron()
            }
        }

        LeafGroupCard {
            ListRow(
                icon = Icons.Rounded.Cached,
                title = stringResource(R.string.more_cache_title),
                summary = thumbCacheSize?.let { formatBytes(it) }
                    ?: stringResource(R.string.settings_cache_calculating),
                onClick = onClearCache,
            ) {
                ClearLabel()
            }
            LeafRowDivider(startIndent = 62)
            ListRow(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.more_records_title),
                summary = pluralStringResource(R.plurals.more_records_count, recordCount, recordCount),
                onClick = onClearHistory,
            ) {
                ClearLabel()
            }
        }

        Text(
            text = stringResource(R.string.more_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        )
    }
}

/** 应用标识：图标 + 名称 + 版本 + 一句话定位，无账号资料卡。 */
@Composable
private fun IdentityHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.mipmap.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier
                .size(44.dp)
                .clip(LeafRadius.Card),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.more_identity),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FormatBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = LeafAlpha.Hairline)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** 列表行：图标圆底 + 标题/摘要 + 尾部动作，整行可点。 */
@Composable
private fun ListRow(
    icon: ImageVector,
    title: String,
    summary: String,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeafTintedIconCircle(icon = icon, circleSize = 38, iconSize = 20)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

@Composable
private fun Chevron() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = LeafAlpha.Inactive),
        modifier = Modifier.size(24.dp),
    )
}

@Composable
private fun ClearLabel() {
    Text(
        text = stringResource(R.string.more_clear),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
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

/** 本机可直接打开的图纸 / 图片 / 压缩包格式（与 ParserService 支持表一致）。 */
private val SUPPORTED_FORMATS = listOf("DWG", "DXF", "PLT", "NC", "PTS", "PNG", "JPG", "PDF", "ZIP")

private enum class MorePage { MAIN, SETTINGS, HELP, FEEDBACK }