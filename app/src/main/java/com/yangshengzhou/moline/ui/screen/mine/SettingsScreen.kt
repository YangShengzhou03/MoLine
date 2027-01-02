package com.yangshengzhou.moline.ui.screen.mine

import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.BuildConfig
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.data.FontStore
import com.yangshengzhou.moline.data.LanguageMode
import com.yangshengzhou.moline.data.ThemeMode
import com.yangshengzhou.moline.engine.MeasureUnit
import com.yangshengzhou.moline.ui.component.LeafRowDivider
import com.yangshengzhou.moline.ui.component.LeafTintedIconCircle
import com.yangshengzhou.moline.ui.component.LeafTopBar
import com.yangshengzhou.moline.ui.component.formatBytes
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafAlpha
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置子页分类：外部可直接指定起始分类（如「我 → 隐私清单」直达隐私子页）。 */
enum class SettingsSection {
    APPEARANCE, MEASURE, GENERAL, DATA,
    ABOUT, PRIVACY, LICENSE, OPENSOURCE, PERMISSIONS,
}

/**
 * 设置页（ADR-027 / ADR-029）：两级结构。
 * 主页为分组列表项（外观 / 测量与导出 / 通用 / 数据），每行展示当前值摘要；
 * 点击进入对应子页修改具体设置项。返回键逐级回退（子页 → 列表 → 我页）。
 * 全部为真实生效的功能项，无占位开关。
 */
@Composable
fun SettingsScreen(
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
    recordCount: Int,
    onClearHistory: () -> Unit,
    onBack: () -> Unit,
    section: SettingsSection?,
    onSectionChange: (SettingsSection?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 子页返回键先回设置列表，再由外层（我页）继续回退
    androidx.activity.compose.BackHandler(enabled = section != null) {
        onSectionChange(null)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .background(MaterialTheme.colorScheme.background),
    ) {
        LeafTopBar(
            title = stringResource(
                if (section == null) R.string.settings_title else section!!.titleRes(),
            ),
            flat = true,
            navigation = {
                // 设置列表页返回「我」页；子页返回设置列表
                IconButton(onClick = {
                    if (section == null) onBack() else onSectionChange(null)
                }) { BackIcon() }
            },
        )
        Crossfade(targetState = section, label = "settingsSection") { current ->
            when (current) {
                SettingsSection.APPEARANCE -> AppearancePane(
                    themeMode = themeMode,
                    showGrid = showGrid,
                    lineWidths = lineWidths,
                    textScale = textScale,
                    fontStore = fontStore,
                    fontMap = fontMap,
                    importedFonts = importedFonts,
                    onThemeChange = onThemeChange,
                    onShowGridChange = onShowGridChange,
                    onLineWidthsChange = onLineWidthsChange,
                    onTextScaleChange = onTextScaleChange,
                    onFontMapChange = onFontMapChange,
                    onImportedFontsChange = onImportedFontsChange,
                )
                SettingsSection.MEASURE -> MeasurePane(
                    measureUnit = measureUnit,
                    exportFactor = exportFactor,
                    measureDecimals = measureDecimals,
                    onUnitChange = onUnitChange,
                    onFactorChange = onFactorChange,
                    onMeasureDecimalsChange = onMeasureDecimalsChange,
                )
                SettingsSection.GENERAL -> GeneralPane(
                    keepScreenOn = keepScreenOn,
                    languageMode = languageMode,
                    onKeepScreenOnChange = onKeepScreenOnChange,
                    onLanguageChange = onLanguageChange,
                )
                SettingsSection.DATA -> DataPane(
                    thumbCacheSize = thumbCacheSize,
                    recordCount = recordCount,
                    onClearThumbCache = onClearThumbCache,
                    onClearHistory = onClearHistory,
                )
                SettingsSection.ABOUT -> AboutPane()
                SettingsSection.PRIVACY -> LegalPane(R.array.privacy_sections)
                SettingsSection.LICENSE -> LegalPane(R.array.license_sections)
                SettingsSection.OPENSOURCE -> LegalPane(R.array.opensource_sections)
                SettingsSection.PERMISSIONS -> LegalPane(R.array.permissions_sections)
                null -> SettingsHome(
                    themeMode = themeMode,
                    measureUnit = measureUnit,
                    exportFactor = exportFactor,
                    measureDecimals = measureDecimals,
                    showGrid = showGrid,
                    keepScreenOn = keepScreenOn,
                    thumbCacheSize = thumbCacheSize,
                    languageMode = languageMode,
                    onOpenSection = onSectionChange,
                )
            }
        }
    }
}

// region 主页：分组列表

@Composable
private fun SettingsHome(
    themeMode: ThemeMode,
    measureUnit: MeasureUnit,
    exportFactor: Int,
    measureDecimals: Int,
    showGrid: Boolean,
    keepScreenOn: Boolean,
    languageMode: LanguageMode,
    thumbCacheSize: Long?,
    onOpenSection: (SettingsSection) -> Unit,
) {
    val appearanceSummary = stringResource(themeMode.labelRes()) + " · " +
        stringResource(if (showGrid) R.string.settings_grid_on else R.string.settings_grid_off)
    val measureSummary = stringResource(measureUnit.labelRes()) + " · " + factorLabel(exportFactor) + " · " +
        decimalsLabel(measureDecimals)
    val generalSummary = stringResource(languageMode.labelRes()) + " · " +
        stringResource(if (keepScreenOn) R.string.settings_on else R.string.settings_off)
    val dataSummary = thumbCacheSize?.let { formatBytes(it) }
        ?: stringResource(R.string.settings_cache_calculating)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LeafSpacing.ScreenH)
            .padding(top = 8.dp, bottom = LeafSpacing.ContentBottom),
        verticalArrangement = Arrangement.spacedBy(LeafSpacing.Section),
    ) {
            SettingGroupCard {
                SettingsEntry(
                    icon = Icons.Rounded.Palette,
                    titleRes = R.string.settings_group_appearance,
                    summary = appearanceSummary,
                    onClick = { onOpenSection(SettingsSection.APPEARANCE) },
                )
                LeafRowDivider(startIndent = 62)
                SettingsEntry(
                    icon = Icons.Rounded.Straighten,
                    titleRes = R.string.settings_measure_export,
                    summary = measureSummary,
                    onClick = { onOpenSection(SettingsSection.MEASURE) },
                )
            }
            SettingGroupCard {
                SettingsEntry(
                    icon = Icons.Rounded.Tune,
                    titleRes = R.string.settings_group_general,
                    summary = generalSummary,
                    onClick = { onOpenSection(SettingsSection.GENERAL) },
                )
                LeafRowDivider(startIndent = 62)
                SettingsEntry(
                    icon = Icons.Rounded.Cached,
                    titleRes = R.string.settings_group_data,
                    summary = dataSummary,
                    onClick = { onOpenSection(SettingsSection.DATA) },
                )
            }
        SettingGroupCard {
            SettingsEntry(
                icon = Icons.Rounded.Info,
                titleRes = R.string.settings_about,
                summary = stringResource(R.string.version, BuildConfig.VERSION_NAME),
                onClick = { onOpenSection(SettingsSection.ABOUT) },
            )
            LeafRowDivider(startIndent = 62)
            SettingsEntry(
                icon = Icons.Rounded.PrivacyTip,
                titleRes = R.string.settings_privacy,
                summary = stringResource(R.string.settings_summary_offline),
                onClick = { onOpenSection(SettingsSection.PRIVACY) },
            )
            LeafRowDivider(startIndent = 62)
            SettingsEntry(
                icon = Icons.Rounded.Description,
                titleRes = R.string.settings_license,
                summary = stringResource(R.string.settings_license_summary),
                onClick = { onOpenSection(SettingsSection.LICENSE) },
            )
            LeafRowDivider(startIndent = 62)
            SettingsEntry(
                icon = Icons.Rounded.Code,
                titleRes = R.string.settings_opensource,
                summary = stringResource(R.string.settings_opensource_summary),
                onClick = { onOpenSection(SettingsSection.OPENSOURCE) },
            )
            LeafRowDivider(startIndent = 62)
            SettingsEntry(
                icon = Icons.Rounded.VerifiedUser,
                titleRes = R.string.settings_permissions,
                summary = stringResource(R.string.settings_summary_noperm),
                onClick = { onOpenSection(SettingsSection.PERMISSIONS) },
            )
        }
    }
}

/** 列表组卡：白底圆角卡，行间以 hairline 分隔。 */
@Composable
private fun SettingGroupCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = LeafRadius.Card,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column { content() }
    }
}

/** 列表行：图标圆底 + 标题 + 当前值摘要 + 右箭头，整行可点。 */
@Composable
private fun SettingsEntry(
    icon: ImageVector,
    @StringRes titleRes: Int,
    summary: String,
    onClick: () -> Unit,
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
            Text(text = stringResource(titleRes), style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = LeafAlpha.Inactive),
            modifier = Modifier.size(24.dp),
        )
    }
}

// endregion

// region 子页：外观 / 测量与导出 / 通用 / 数据

@Composable
private fun AppearancePane(
    themeMode: ThemeMode,
    showGrid: Boolean,
    lineWidths: Boolean,
    textScale: Int,
    fontStore: FontStore,
    fontMap: Map<String, String>,
    importedFonts: List<String>,
    onThemeChange: (ThemeMode) -> Unit,
    onShowGridChange: (Boolean) -> Unit,
    onLineWidthsChange: (Boolean) -> Unit,
    onTextScaleChange: (Int) -> Unit,
    onFontMapChange: (Map<String, String>) -> Unit,
    onImportedFontsChange: (List<String>) -> Unit,
) {
    PaneColumn {
        SettingCard(title = stringResource(R.string.settings_theme_mode)) {
            SegmentedRow(
                options = listOf(
                    stringResource(R.string.settings_theme_system) to ThemeMode.SYSTEM,
                    stringResource(R.string.settings_theme_light) to ThemeMode.LIGHT,
                    stringResource(R.string.settings_theme_dark) to ThemeMode.DARK,
                ),
                selected = themeMode,
            ) { onThemeChange(it) }
        }
        SettingCard(title = null) {
            SwitchRow(
                title = stringResource(R.string.settings_show_grid),
                subtitle = stringResource(R.string.settings_show_grid_hint),
                checked = showGrid,
                onChange = onShowGridChange,
            )
        }
        SettingCard(title = stringResource(R.string.settings_line_widths)) {
            SegmentedRow(
                options = listOf(
                    stringResource(R.string.settings_line_widths_on) to true,
                    stringResource(R.string.settings_line_widths_off) to false,
                ),
                selected = lineWidths,
            ) { onLineWidthsChange(it) }
        }
        SettingCard(title = stringResource(R.string.settings_text_scale)) {
            SegmentedRow(
                options = (1..3).map { textScaleLabel(it) to it },
                selected = textScale,
            ) { onTextScaleChange(it) }
        }
        FontPane(
            fontStore = fontStore,
            fontMap = fontMap,
            importedFonts = importedFonts,
            onFontMapChange = onFontMapChange,
            onImportedFontsChange = onImportedFontsChange,
        )
    }
}

/** 文字倍率档位标签。 */
@Composable
private fun textScaleLabel(scale: Int): String = when (scale) {
    1 -> stringResource(R.string.settings_text_scale_standard)
    2 -> stringResource(R.string.settings_text_scale_large)
    else -> stringResource(R.string.settings_text_scale_xlarge)
}

/**
 * 字体替换：导入 TTF/OTF/TTC 到私有目录，并按「源字体名 → 目标」建立替换规则。
 * 规则变化即时生效（查看页下一帧用新解析器重绘）。
 */
@Composable
private fun FontPane(
    fontStore: FontStore,
    fontMap: Map<String, String>,
    importedFonts: List<String>,
    onFontMapChange: (Map<String, String>) -> Unit,
    onImportedFontsChange: (List<String>) -> Unit,
) {
    var showAdd by remember { mutableStateOf(false) }
    var sourceInput by remember { mutableStateOf("") }
    var targetInput by remember { mutableStateOf("") }
    var importFailed by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            // 拷贝与目录扫描放 IO 线程，避免大文件阻塞主线程导致 ANR。
            scope.launch {
                val name = withContext(Dispatchers.IO) { fontStore.import(uri) }
                if (name == null) {
                    importFailed = true
                } else {
                    importFailed = false
                    onImportedFontsChange(withContext(Dispatchers.IO) { fontStore.fonts() })
                }
            }
        }
    }

    SettingCard(title = stringResource(R.string.settings_font_title)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.settings_font_imported),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                Text(stringResource(R.string.settings_font_import))
            }
        }
        if (importFailed) {
            Text(
                text = stringResource(R.string.settings_font_import_failed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (importedFonts.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_font_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            importedFonts.forEach { name ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        // 字体目录可能很大，删除与重新列举都放 IO 线程
                        scope.launch {
                            val remaining = withContext(Dispatchers.IO) {
                                fontStore.delete(name)
                                fontStore.fonts()
                            }
                            onImportedFontsChange(remaining)
                            onFontMapChange(fontMap.filterValues { it != name })
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }

    SettingCard(title = stringResource(R.string.settings_font_map)) {
        Text(
            text = stringResource(R.string.settings_font_map_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (fontMap.isNotEmpty()) {
            fontMap.forEach { (src, target) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "$src → $target",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        onFontMapChange(fontMap - src)
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
        TextButton(onClick = {
            sourceInput = ""
            targetInput = ""
            showAdd = true
        }) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.settings_font_add))
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            shape = LeafRadius.Dialog,
            tonalElevation = 0.dp,
            title = { Text(stringResource(R.string.settings_font_add)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = sourceInput,
                        onValueChange = { sourceInput = it },
                        label = { Text(stringResource(R.string.settings_font_source)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    // 目标字体只允许从内置 / 已导入字体中选择，杜绝系统字族
                    var targetMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedTextField(
                            value = targetInput,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.settings_font_target)) },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = { targetMenu = true }) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDropDown,
                                        contentDescription = null,
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        DropdownMenu(
                            expanded = targetMenu,
                            onDismissRequest = { targetMenu = false },
                        ) {
                            importedFonts.forEach { name ->
                                DropdownMenuItem(
                                    text = { Text(name) },
                                    onClick = {
                                        targetInput = name
                                        targetMenu = false
                                    },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val src = sourceInput.trim().uppercase()
                        val target = targetInput.trim()
                        if (src.isNotEmpty() && target.isNotEmpty()) {
                            onFontMapChange(fontMap + (src to target))
                        }
                        showAdd = false
                    },
                ) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/** 测量小数位档位标签。 */
@Composable
private fun decimalsLabel(decimals: Int): String = when (decimals) {
    0 -> stringResource(R.string.settings_decimals_integer)
    1 -> stringResource(R.string.settings_decimals_one)
    else -> stringResource(R.string.settings_decimals_two)
}

@Composable
private fun MeasurePane(
    measureUnit: MeasureUnit,
    exportFactor: Int,
    measureDecimals: Int,
    onUnitChange: (MeasureUnit) -> Unit,
    onFactorChange: (Int) -> Unit,
    onMeasureDecimalsChange: (Int) -> Unit,
) {
    PaneColumn {
        SettingCard(title = stringResource(R.string.settings_measure_unit)) {
            SegmentedRow(
                options = listOf(MeasureUnit.MM, MeasureUnit.CM, MeasureUnit.M, MeasureUnit.IN)
                    .map { stringResource(it.labelRes()) to it },
                selected = measureUnit,
            ) { onUnitChange(it) }
        }
        SettingCard(title = stringResource(R.string.settings_export_factor)) {
            SegmentedRow(
                options = (1..3).map { factorLabel(it) to it },
                selected = exportFactor,
            ) { onFactorChange(it) }
        }
        SettingCard(title = stringResource(R.string.settings_measure_decimals)) {
            SegmentedRow(
                options = listOf(
                    decimalsLabel(0) to 0,
                    decimalsLabel(1) to 1,
                    decimalsLabel(2) to 2,
                ),
                selected = measureDecimals,
            ) { onMeasureDecimalsChange(it) }
        }
    }
}

@Composable
private fun GeneralPane(
    keepScreenOn: Boolean,
    languageMode: LanguageMode,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onLanguageChange: (LanguageMode) -> Unit,
) {
    PaneColumn {
        // 无组标题：顶栏已是「通用」，卡内直接排布避免重复
        SettingCard(title = null) {
            Text(
                text = stringResource(R.string.settings_language),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.settings_language_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            SegmentedRow(
                options = listOf(
                    stringResource(R.string.settings_language_system) to LanguageMode.SYSTEM,
                    stringResource(R.string.settings_language_zh) to LanguageMode.CHINESE,
                    stringResource(R.string.settings_language_en) to LanguageMode.ENGLISH,
                ),
                selected = languageMode,
                onSelect = onLanguageChange,
            )
            Spacer(Modifier.height(16.dp))
            SwitchRow(
                title = stringResource(R.string.settings_keep_screen_on),
                subtitle = stringResource(R.string.settings_keep_screen_on_hint),
                checked = keepScreenOn,
                onChange = onKeepScreenOnChange,
            )
        }
    }
}

@Composable
private fun DataPane(
    thumbCacheSize: Long?,
    recordCount: Int,
    onClearThumbCache: () -> Unit,
    onClearHistory: () -> Unit,
) {
    PaneColumn {
        // 无组标题：顶栏已是「数据」，卡内直接排布避免重复
        SettingCard(title = null) {
            Text(
                text = stringResource(R.string.settings_cache_usage),
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = thumbCacheSize?.let { formatBytes(it) }
                    ?: stringResource(R.string.settings_cache_calculating),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_cache_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            // 缓存为 0 时按钮置灰：没有可清的内容就不给可点入口
            ClearCacheButton(
                enabled = thumbCacheSize != null && thumbCacheSize > 0L,
                onClick = onClearThumbCache,
            )
        }
        SettingCard(title = stringResource(R.string.more_records_title)) {
            Text(
                text = pluralStringResource(R.plurals.settings_records_count, recordCount, recordCount),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_records_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            ClearCacheButton(
                enabled = recordCount > 0,
                onClick = onClearHistory,
            )
        }
    }
}

/** 清除缓存主按钮：全宽品牌蓝胶囊，无缓存内容时置灰。 */
@Composable
private fun ClearCacheButton(enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = LeafRadius.Control,
        color = if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.settings_clear_now),
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
        )
    }
}

// endregion

// region 子页：关于墨线 / 政策文本页

/** 关于墨线：品牌标识 + 版本 + 简介 + 许可（原独立关于页并入设置，ADR-031）。 */
@Composable
private fun AboutPane() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LeafSpacing.ScreenH)
            .padding(top = 8.dp, bottom = LeafSpacing.ContentBottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(20.dp))
        // 应用图标：与桌面图标同一张图，圆角由图标自带
        Image(
            painter = painterResource(R.drawable.ic_app_logo),
            contentDescription = null,
            modifier = Modifier.size(80.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        SettingGroupCard {
            Text(
                text = stringResource(R.string.more_about_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        SettingGroupCard {
            Text(
                text = stringResource(R.string.more_license_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        SettingGroupCard {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.about_values_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(12.dp))
                ValueRow(stringResource(R.string.value_free_title), stringResource(R.string.value_free_desc))
                ValueRow(stringResource(R.string.value_offline_title), stringResource(R.string.value_offline_desc))
                ValueRow(stringResource(R.string.value_privacy_title), stringResource(R.string.value_privacy_desc))
                ValueRow(stringResource(R.string.value_craft_title), stringResource(R.string.value_craft_desc))
            }
        }
    }
}

/** 价值观条目：标题品牌色加粗 + 描述灰字。 */
@Composable
private fun ValueRow(title: String, desc: String) {
    Row(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = desc,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 法律合规页（ADR-036）：多节「标题|正文」结构，白卡逐节承载。 */
@Composable
private fun LegalPane(@ArrayRes sectionsRes: Int) {
    val sections = stringArrayResource(sectionsRes)
    PaneColumn {
        sections.forEach { entry ->
            val sep = entry.indexOf('|')
            val title = if (sep >= 0) entry.substring(0, sep) else entry
            val body = if (sep >= 0) entry.substring(sep + 1) else ""
            SettingGroupCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// endregion

// region 通用控件

/** 子页内容容器：统一水平内边距与纵向排布。 */
@Composable
private fun PaneColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LeafSpacing.ScreenH)
            .padding(top = 8.dp, bottom = LeafSpacing.ContentBottom),
        verticalArrangement = Arrangement.spacedBy(LeafSpacing.Section),
    ) {
        content()
    }
}

@Composable
private fun SettingCard(title: String?, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = LeafRadius.Card,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

/**
 * 分段选择：直接使用 Material3 的 SegmentedButton 组件，
 * 颜色沿用品牌主题（选中 = primary 底 + onPrimary 字），不再手搓 Surface 分段块。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SegmentedRow(
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (label, value) ->
            val active = selected == value
            SegmentedButton(
                selected = active,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primary,
                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                // 去掉默认对勾，避免长文案（如「按图纸线宽 / Use Line Weights」）被裁切
                icon = {},
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
            )
        }
    }
}

/** 开关行：标题 + 说明 + Switch，整行可点。 */
@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

// endregion

@Composable
private fun BackIcon() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = stringResource(R.string.back),
    )
}

private fun SettingsSection.titleRes(): Int = when (this) {
    SettingsSection.APPEARANCE -> R.string.settings_group_appearance
    SettingsSection.MEASURE -> R.string.settings_measure_export
    SettingsSection.GENERAL -> R.string.settings_group_general
    SettingsSection.DATA -> R.string.settings_group_data
    SettingsSection.ABOUT -> R.string.settings_about
    SettingsSection.PRIVACY -> R.string.settings_privacy
    SettingsSection.LICENSE -> R.string.settings_license
    SettingsSection.OPENSOURCE -> R.string.settings_opensource
    SettingsSection.PERMISSIONS -> R.string.settings_permissions
}

@androidx.annotation.StringRes
private fun MeasureUnit.labelRes(): Int = when (this) {
    MeasureUnit.MM -> R.string.unit_mm
    MeasureUnit.CM -> R.string.unit_cm
    MeasureUnit.M -> R.string.unit_m
    MeasureUnit.IN -> R.string.unit_in
}

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

@Composable
private fun LanguageMode.labelRes(): Int = when (this) {
    LanguageMode.SYSTEM -> R.string.settings_language_system
    LanguageMode.CHINESE -> R.string.settings_language_zh
    LanguageMode.ENGLISH -> R.string.settings_language_en
}

@Composable
private fun factorLabel(factor: Int): String = when (factor) {
    1 -> stringResource(R.string.settings_factor_scale, 1)
    2 -> stringResource(R.string.settings_factor_scale, 2)
    else -> stringResource(R.string.settings_factor_scale, 3)
}



