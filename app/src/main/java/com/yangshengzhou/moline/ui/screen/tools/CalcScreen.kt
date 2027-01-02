package com.yangshengzhou.moline.ui.screen.tools

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import android.graphics.Typeface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Architecture
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.calc.CalcEngine
import com.yangshengzhou.moline.ui.component.LeafGroupCard
import com.yangshengzhou.moline.ui.component.ConvertSection
import com.yangshengzhou.moline.ui.component.LeafLinkRow
import com.yangshengzhou.moline.ui.component.LeafTintedIconCircle
import com.yangshengzhou.moline.ui.navigation.LeafPage
import com.yangshengzhou.moline.ui.component.LeafTopBar
import com.yangshengzhou.moline.ui.theme.LeafAlpha
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import com.yangshengzhou.moline.ui.theme.LeafType
import java.util.Locale
import kotlin.math.abs

/** 工具箱入口：图纸转换卡片 + 六项工程计算，各自独立成页，避免单页堆叠过长。 */
@Composable
fun CalcScreen(
    onOpen: (LeafPage) -> Unit,
    modifier: Modifier = Modifier,
    fontResolver: ((String) -> Typeface?)? = null,
    fallbackTypeface: Typeface? = null,
) {
    val entries = listOf(
        CalcEntry(LeafPage.CALC_EXPR, Icons.Rounded.Functions, R.string.calc_expr, R.string.calc_expr_desc),
        CalcEntry(LeafPage.CALC_SCALE, Icons.Rounded.Straighten, R.string.calc_scale, R.string.calc_scale_desc),
        CalcEntry(LeafPage.CALC_CONVERT, Icons.Rounded.SwapHoriz, R.string.calc_convert, R.string.calc_convert_desc),
        CalcEntry(LeafPage.CALC_DMS, Icons.Rounded.Explore, R.string.calc_dms, R.string.calc_dms_desc),
        CalcEntry(LeafPage.CALC_ENGINEER, Icons.Rounded.Architecture, R.string.calc_engineer, R.string.calc_engineer_desc),
        CalcEntry(LeafPage.CALC_GEO, Icons.Rounded.Category, R.string.calc_geo, R.string.calc_geo_desc),
    )
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        // 扁平顶栏：融入灰底画布（ADR-026），与首页观感一致
        LeafTopBar(title = stringResource(R.string.tab_tools), flat = true)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = LeafSpacing.ContentBottom),
        ) {
            ConvertSection(
                modifier = Modifier.padding(top = 8.dp),
                fontResolver = fontResolver,
                fallbackTypeface = fallbackTypeface,
            )
            Spacer(Modifier.height(16.dp))
            LeafGroupCard(modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH)) {
                Column {
                    entries.forEachIndexed { index, entry ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(entry.page) }
                                .padding(horizontal = LeafSpacing.CardInner, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LeafTintedIconCircle(icon = entry.icon, circleSize = 40, iconSize = 20)
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(entry.titleRes),
                                    style = LeafType.RowTitle,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = stringResource(entry.descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            LeafGroupCard(modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH)) {
                LeafLinkRow(
                    icon = Icons.Rounded.StarBorder,
                    title = stringResource(R.string.tools_favorites_title),
                    trailing = stringResource(R.string.tools_favorites_desc),
                    onClick = { onOpen(LeafPage.FAVORITE) },
                )
            }
        }
    }
}

private data class CalcEntry(
    val page: LeafPage,
    val icon: ImageVector,
    @StringRes val titleRes: Int,
    @StringRes val descRes: Int,
)

// ---- 表达式计算器 ----

private val exprKeys = listOf(
    "(" to "(", ")" to ")",
    "+" to "+", "-" to "-", "×" to "×", "÷" to "÷",
    "^" to "^", "%" to "%", "!" to "!",
    "π" to "π", "e" to "e",
    "sin(" to "sin(", "cos(" to "cos(", "tan(" to "tan(",
    "√(" to "sqrt(", "ln(" to "ln(", "log(" to "log(",
)

@Composable
internal fun ExprSection(measureDecimals: Int) {
    var text by remember { mutableStateOf("") }

    LeafGroupCard {
        Column(modifier = Modifier.padding(LeafSpacing.CardInner)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.calc_expr),
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = { text = "" }) {
                    Text(stringResource(R.string.calc_clear))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((label, insert) in exprKeys) {
                    OutlinedButton(
                        onClick = { text += insert },
                        shape = LeafRadius.Control,
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = LeafRadius.Control,
                colors = leafFieldColors(),
                placeholder = { Text(stringResource(R.string.calc_expr_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            )
            val result = CalcEngine.evalExpression(text)
            if (text.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                if (result != null) {
                    ResultBlock(listOf(formatNumber(result, measureDecimals)))
                } else {
                    Text(
                        text = stringResource(R.string.calc_expr_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

// ---- 比例尺换算 ----

@Composable
internal fun ScaleSection(measureDecimals: Int) {
    var toActual by remember { mutableStateOf(true) }
    var ratioText by remember { mutableStateOf("1:100") }
    var mapMm by remember { mutableStateOf("") }
    var actualM by remember { mutableStateOf("") }

    LeafGroupCard {
        Column(modifier = Modifier.padding(LeafSpacing.CardInner)) {
            Text(
                text = stringResource(R.string.calc_scale),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindChip(R.string.calc_scale_to_actual, toActual) { toActual = true }
                KindChip(R.string.calc_scale_to_map, !toActual) { toActual = false }
            }
            Spacer(Modifier.height(12.dp))
            NumberField(
                label = stringResource(R.string.calc_scale_ratio),
                value = ratioText,
                onValueChange = { ratioText = it },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (toActual) {
                NumberField(
                    label = stringResource(R.string.calc_scale_map_len),
                    value = mapMm,
                    onValueChange = { mapMm = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                NumberField(
                    label = stringResource(R.string.calc_scale_actual_len),
                    value = actualM,
                    onValueChange = { actualM = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.calc_scale_presets),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (n in listOf(50, 100, 200, 500, 1000, 2000)) {
                    OutlinedButton(
                        onClick = { ratioText = "1:$n" },
                        shape = LeafRadius.Control,
                    ) {
                        Text("1:$n", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            val ratio = CalcEngine.parseScaleRatio(ratioText)
            val rows = mutableListOf<String>()
            if (ratio != null) {
                if (toActual) {
                    val mm = mapMm.toDoubleOrNull()
                    if (mm != null) {
                        val actualMm = CalcEngine.scaleActual(mm, ratio)
                        rows += stringResource(R.string.calc_scale_actual_result) + " " +
                            formatNumber(actualMm, measureDecimals) + " mm = " +
                            formatNumber(actualMm / 1000.0, measureDecimals) + " m"
                    }
                } else {
                    val m = actualM.toDoubleOrNull()
                    if (m != null) {
                        val mapMmValue = CalcEngine.scaleMap(m * 1000.0, ratio)
                        rows += stringResource(R.string.calc_scale_map_result) + " " +
                            formatNumber(mapMmValue, measureDecimals) + " mm"
                    }
                }
            }
            if (rows.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                ResultBlock(rows)
            }
        }
    }
}

// ---- 单位换算 ----

@Composable
internal fun ConvertSection(measureDecimals: Int) {
    var kind by remember { mutableStateOf(CalcEngine.ConvertKind.LENGTH) }
    var valueText by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("mm") }
    var to by remember { mutableStateOf("cm") }

    LeafGroupCard {
        Column(modifier = Modifier.padding(LeafSpacing.CardInner)) {
            Text(
                text = stringResource(R.string.calc_convert),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindChip(R.string.calc_kind_length, kind == CalcEngine.ConvertKind.LENGTH) {
                    kind = CalcEngine.ConvertKind.LENGTH
                    from = CalcEngine.units(kind).first()
                    to = CalcEngine.units(kind).elementAtOrElse(1) { from }
                }
                KindChip(R.string.calc_kind_area, kind == CalcEngine.ConvertKind.AREA) {
                    kind = CalcEngine.ConvertKind.AREA
                    from = CalcEngine.units(kind).first()
                    to = CalcEngine.units(kind).elementAtOrElse(1) { from }
                }
                KindChip(R.string.calc_kind_angle, kind == CalcEngine.ConvertKind.ANGLE) {
                    kind = CalcEngine.ConvertKind.ANGLE
                    from = CalcEngine.units(kind).first()
                    to = CalcEngine.units(kind).elementAtOrElse(1) { from }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = valueText,
                onValueChange = { valueText = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = LeafRadius.Control,
                colors = leafFieldColors(),
                placeholder = { Text(stringResource(R.string.calc_value)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UnitPicker(
                    label = stringResource(R.string.calc_from),
                    selected = from,
                    options = CalcEngine.units(kind),
                    onSelect = { from = it },
                    modifier = Modifier.weight(1f),
                )
                UnitPicker(
                    label = stringResource(R.string.calc_to),
                    selected = to,
                    options = CalcEngine.units(kind),
                    onSelect = { to = it },
                    modifier = Modifier.weight(1f),
                )
            }
            val result = valueText.toDoubleOrNull()
            if (result != null) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = LeafRadius.Control,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = formatNumber(CalcEngine.convert(result, kind, from, to), measureDecimals) + " " + unitLabel(to),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            } else if (valueText.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.calc_invalid),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

// ---- 度分秒 ----

@Composable
internal fun DmsSection(measureDecimals: Int) {
    var toDecimal by remember { mutableStateOf(true) }
    var degText by remember { mutableStateOf("") }
    var minText by remember { mutableStateOf("") }
    var secText by remember { mutableStateOf("") }
    var decText by remember { mutableStateOf("") }

    LeafGroupCard {
        Column(modifier = Modifier.padding(LeafSpacing.CardInner)) {
            Text(
                text = stringResource(R.string.calc_dms),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindChip(R.string.calc_dms_to_decimal, toDecimal) { toDecimal = true }
                KindChip(R.string.calc_dms_to_dms, !toDecimal) { toDecimal = false }
            }
            Spacer(Modifier.height(12.dp))
            if (toDecimal) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(
                        stringResource(R.string.calc_dms_degree), degText, { degText = it }, Modifier.weight(1f),
                    )
                    NumberField(
                        stringResource(R.string.calc_dms_minute), minText, { minText = it }, Modifier.weight(1f),
                    )
                    NumberField(
                        stringResource(R.string.calc_dms_second), secText, { secText = it }, Modifier.weight(1f),
                    )
                }
                val d = degText.toDoubleOrNull()
                val m = minText.toDoubleOrNull()
                val s = secText.toDoubleOrNull()
                if (d != null && m != null && s != null) {
                    Spacer(Modifier.height(12.dp))
                    ResultBlock(
                        listOf(
                            stringResource(R.string.calc_dms_result_decimal) + " " +
                                formatNumber(CalcEngine.dmsToDeg(d, m, s), measureDecimals) + "°",
                        ),
                    )
                }
            } else {
                NumberField(
                    label = stringResource(R.string.calc_dms_decimal),
                    value = decText,
                    onValueChange = { decText = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                val v = CalcEngine.parseDms(decText)
                if (v != null) {
                    Spacer(Modifier.height(12.dp))
                    ResultBlock(listOf(CalcEngine.formatDms(v, measureDecimals)))
                }
            }
        }
    }
}

// ---- 工程计算 ----

@Composable
internal fun EngineerSection(measureDecimals: Int) {
    var polar by remember { mutableStateOf(true) }

    LeafGroupCard {
        Column(modifier = Modifier.padding(LeafSpacing.CardInner)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindChip(R.string.calc_polar, polar) { polar = true }
                KindChip(R.string.calc_inverse, !polar) { polar = false }
            }
            Spacer(Modifier.height(12.dp))
            if (polar) PolarForm(measureDecimals) else InverseForm(measureDecimals)
        }
    }
}

@Composable
private fun PolarForm(measureDecimals: Int) {
    var x by remember { mutableStateOf("") }
    var y by remember { mutableStateOf("") }
    var dist by remember { mutableStateOf("") }
    var az by remember { mutableStateOf("") }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NumberField(stringResource(R.string.calc_x1), x, { x = it }, Modifier.weight(1f))
        NumberField(stringResource(R.string.calc_y1), y, { y = it }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NumberField(stringResource(R.string.calc_dist), dist, { dist = it }, Modifier.weight(1f))
        NumberField(stringResource(R.string.calc_azimuth), az, { az = it }, Modifier.weight(1f))
    }
    val xv = x.toDoubleOrNull(); val yv = y.toDoubleOrNull()
    val dv = dist.toDoubleOrNull(); val av = az.toDoubleOrNull()
    if (xv != null && yv != null && dv != null && av != null) {
        Spacer(Modifier.height(12.dp))
        ResultBlock(
            listOf(
                stringResource(R.string.calc_result_x) + " " +
                    formatNumber(CalcEngine.polarX(xv, yv, dv, av), measureDecimals),
                stringResource(R.string.calc_result_y) + " " +
                    formatNumber(CalcEngine.polarY(xv, yv, dv, av), measureDecimals),
            ),
        )
    } else {
        Spacer(Modifier.height(12.dp))
        PendingHint()
    }
}

@Composable
private fun InverseForm(measureDecimals: Int) {
    var x1 by remember { mutableStateOf("") }
    var y1 by remember { mutableStateOf("") }
    var x2 by remember { mutableStateOf("") }
    var y2 by remember { mutableStateOf("") }

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NumberField(stringResource(R.string.calc_x1), x1, { x1 = it }, Modifier.weight(1f))
        NumberField(stringResource(R.string.calc_y1), y1, { y1 = it }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        NumberField(stringResource(R.string.calc_x2), x2, { x2 = it }, Modifier.weight(1f))
        NumberField(stringResource(R.string.calc_y2), y2, { y2 = it }, Modifier.weight(1f))
    }
    val a = x1.toDoubleOrNull(); val b = y1.toDoubleOrNull()
    val c = x2.toDoubleOrNull(); val d = y2.toDoubleOrNull()
    if (a != null && b != null && c != null && d != null) {
        Spacer(Modifier.height(12.dp))
        ResultBlock(
            listOf(
                stringResource(R.string.calc_dist) + " " +
                    formatNumber(CalcEngine.distance(a, b, c, d), measureDecimals),
                stringResource(R.string.calc_azimuth) + " " +
                    formatNumber(CalcEngine.azimuthDeg(a, b, c, d), measureDecimals),
            ),
        )
    } else {
        Spacer(Modifier.height(12.dp))
        PendingHint()
    }
}

// ---- 几何与结构 ----

@Composable
internal fun GeoSection(measureDecimals: Int) {
    var mode by remember { mutableIntStateOf(0) }

    LeafGroupCard {
        Column(modifier = Modifier.padding(LeafSpacing.CardInner)) {
            Text(
                text = stringResource(R.string.calc_geo),
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KindChip(R.string.calc_geo_triangle, mode == 0) { mode = 0 }
                KindChip(R.string.calc_geo_circle, mode == 1) { mode = 1 }
                KindChip(R.string.calc_geo_steel, mode == 2) { mode = 2 }
            }
            Spacer(Modifier.height(12.dp))
            when (mode) {
                0 -> TriangleForm(measureDecimals)
                1 -> CircleForm(measureDecimals)
                else -> SteelForm(measureDecimals)
            }
        }
    }
}

@Composable
private fun TriangleForm(measureDecimals: Int) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    var c by remember { mutableStateOf("") }
    var includedC by remember { mutableStateOf("") }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(stringResource(R.string.calc_geo_side_a), a, { a = it }, Modifier.weight(1f))
        NumberField(stringResource(R.string.calc_geo_side_b), b, { b = it }, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(stringResource(R.string.calc_geo_side_c), c, { c = it }, Modifier.weight(1f))
        NumberField(stringResource(R.string.calc_geo_included_c), includedC, { includedC = it }, Modifier.weight(1f))
    }
    val av = a.toDoubleOrNull()
    val bv = b.toDoubleOrNull()
    val cv = c.toDoubleOrNull()
    val ang = includedC.toDoubleOrNull()
    val rows = mutableListOf<String>()
    if (av != null && bv != null && ang != null) {
        CalcEngine.lawOfCosines(av, bv, ang)?.let {
            rows += stringResource(R.string.calc_geo_third_side) + " " + formatNumber(it, measureDecimals)
        }
    }
    val area = if (av != null && bv != null && cv != null) {
        CalcEngine.triangleArea(av, bv, cv)
    } else {
        null
    }
    if (av != null && bv != null && cv != null) {
        CalcEngine.angleBySides(av, bv, cv)?.let {
            rows += stringResource(R.string.calc_geo_angle_a) + " " + formatNumber(it, measureDecimals) + "°"
        }
        CalcEngine.angleBySides(bv, av, cv)?.let {
            rows += stringResource(R.string.calc_geo_angle_b) + " " + formatNumber(it, measureDecimals) + "°"
        }
        CalcEngine.angleBySides(cv, av, bv)?.let {
            rows += stringResource(R.string.calc_geo_angle_c) + " " + formatNumber(it, measureDecimals) + "°"
        }
    }
    val shownArea = area ?: if (av != null && bv != null && ang != null) {
        CalcEngine.triangleAreaSas(av, bv, ang)
    } else {
        null
    }
    shownArea?.let {
        rows += stringResource(R.string.calc_geo_area) + " " + formatNumber(it, measureDecimals)
    }
    if (rows.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        ResultBlock(rows)
    }
}

@Composable
private fun CircleForm(measureDecimals: Int) {
    var r by remember { mutableStateOf("") }
    var angle by remember { mutableStateOf("") }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(stringResource(R.string.calc_geo_radius), r, { r = it }, Modifier.weight(1f))
        NumberField(stringResource(R.string.calc_geo_center_angle), angle, { angle = it }, Modifier.weight(1f))
    }
    val rv = r.toDoubleOrNull()
    val av = angle.toDoubleOrNull()
    if (rv != null && rv >= 0.0) {
        val rows = mutableListOf<String>()
        rows += stringResource(R.string.calc_geo_circle_circum) + " " +
            formatNumber(CalcEngine.circleCircumference(rv), measureDecimals)
        rows += stringResource(R.string.calc_geo_circle_area) + " " +
            formatNumber(CalcEngine.circleArea(rv), measureDecimals)
        if (av != null) {
            CalcEngine.arcLength(rv, av)?.let {
                rows += stringResource(R.string.calc_geo_arc_length) + " " + formatNumber(it, measureDecimals)
            }
            CalcEngine.sectorArea(rv, av)?.let {
                rows += stringResource(R.string.calc_geo_sector_area) + " " + formatNumber(it, measureDecimals)
            }
        }
        Spacer(Modifier.height(12.dp))
        ResultBlock(rows)
    }
}

@Composable
private fun SteelForm(measureDecimals: Int) {
    var type by remember { mutableIntStateOf(0) }
    var diameter by remember { mutableStateOf("") }
    var outer by remember { mutableStateOf("") }
    var wall by remember { mutableStateOf("") }
    var thick by remember { mutableStateOf("") }
    var width by remember { mutableStateOf("") }
    var length by remember { mutableStateOf("") }
    var qty by remember { mutableStateOf("1") }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KindChip(R.string.calc_steel_bar, type == 0) { type = 0 }
        KindChip(R.string.calc_steel_plate, type == 1) { type = 1 }
        KindChip(R.string.calc_steel_pipe, type == 2) { type = 2 }
    }
    Spacer(Modifier.height(12.dp))
    val rows = mutableListOf<String>()
    when (type) {
        0 -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    stringResource(R.string.calc_steel_diameter), diameter, { diameter = it }, Modifier.weight(1f),
                )
                NumberField(
                    stringResource(R.string.calc_steel_length), length, { length = it }, Modifier.weight(1f),
                )
            }
            val d = diameter.toDoubleOrNull()
            if (d != null && d > 0.0) {
                val perMeter = CalcEngine.steelRoundKgPerM(d)
                rows += stringResource(R.string.calc_steel_per_meter) + " " + formatNumber(perMeter, measureDecimals)
                length.toDoubleOrNull()?.let {
                    rows += stringResource(R.string.calc_steel_total) + " " +
                        formatNumber(perMeter * it, measureDecimals) + " kg"
                }
            }
        }
        1 -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    stringResource(R.string.calc_steel_length), length, { length = it }, Modifier.weight(1f),
                )
                NumberField(
                    stringResource(R.string.calc_steel_width), width, { width = it }, Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    stringResource(R.string.calc_steel_thick), thick, { thick = it }, Modifier.weight(1f),
                )
                NumberField(
                    stringResource(R.string.calc_steel_qty), qty, { qty = it }, Modifier.weight(1f),
                )
            }
            val l = length.toDoubleOrNull()
            val w = width.toDoubleOrNull()
            val t = thick.toDoubleOrNull()
            // 尺寸与数量必须为正，拒绝负值/零导致的负重量输出。
            if (l != null && w != null && t != null && l > 0 && w > 0 && t > 0) {
                val sheet = CalcEngine.steelPlateKg(l, w, t)
                rows += stringResource(R.string.calc_steel_sheet) + " " + formatNumber(sheet, measureDecimals) + " kg"
                qty.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                    rows += stringResource(R.string.calc_steel_total) + " " +
                        formatNumber(sheet * it, measureDecimals) + " kg"
                }
            }
        }
        else -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(
                    stringResource(R.string.calc_steel_outer), outer, { outer = it }, Modifier.weight(1f),
                )
                NumberField(
                    stringResource(R.string.calc_steel_wall), wall, { wall = it }, Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            NumberField(
                label = stringResource(R.string.calc_steel_length),
                value = length,
                onValueChange = { length = it },
                modifier = Modifier.fillMaxWidth(),
            )
            val o = outer.toDoubleOrNull()
            val wv = wall.toDoubleOrNull()
            // 外径、壁厚必须为正且壁厚小于外径；长度必须为正。
            if (o != null && wv != null && o > 0 && wv > 0 && wv < o) {
                val perMeter = CalcEngine.steelPipeKgPerM(o, wv)
                rows += stringResource(R.string.calc_steel_per_meter) + " " + formatNumber(perMeter, measureDecimals)
                length.toDoubleOrNull()?.takeIf { it > 0 }?.let {
                    rows += stringResource(R.string.calc_steel_total) + " " +
                        formatNumber(perMeter * it, measureDecimals) + " kg"
                }
            }
        }
    }
    if (rows.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        ResultBlock(rows)
    }
}

// ---- 通用组件 ----

@Composable
private fun ResultBlock(rows: List<String>) {
    Surface(
        shape = LeafRadius.Control,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            rows.forEachIndexed { index, row ->
                if (index > 0) Spacer(Modifier.height(4.dp))
                Text(
                    text = row,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** 数字格式化：过大/过小走科学计数，其余去掉多余的尾零。 */
private fun formatNumber(v: Double, decimals: Int): String = when {
    v.isNaN() || v.isInfinite() -> "-"
    abs(v) >= 1e12 || (abs(v) < 1e-6 && v != 0.0) -> String.format(Locale.US, "%.6e", v)
    else -> String.format(Locale.US, "%.${decimals}f", v).let {
        // decimals=0 时结果形如 "1000"，直接去尾零会把整数位裁掉（1000→1、0→空）。
        if (decimals == 0) it else it.trimEnd('0').trimEnd('.')
    }
}

@Composable
private fun unitLabel(key: String): String = when (key) {
    "mu" -> stringResource(R.string.calc_unit_mu)
    else -> key
}

@Composable
private fun KindChip(@androidx.annotation.StringRes labelRes: Int, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(stringResource(labelRes)) },
        shape = LeafRadius.Control,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    )
}

@Composable
private fun leafFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = LeafAlpha.Strong),
)

@Composable
private fun NumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = true,
        shape = LeafRadius.Control,
        colors = leafFieldColors(),
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun PendingHint() {
    Text(
        text = stringResource(R.string.calc_wait_input),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun UnitPicker(
    label: String,
    selected: String,
    options: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        OutlinedButton(
            onClick = { expanded = true },
            shape = LeafRadius.Control,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(unitLabel(selected))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (opt in options) {
                DropdownMenuItem(
                    text = { Text(unitLabel(opt)) },
                    onClick = {
                        onSelect(opt)
                        expanded = false
                    },
                )
            }
        }
    }
}

