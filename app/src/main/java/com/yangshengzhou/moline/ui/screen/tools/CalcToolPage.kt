package com.yangshengzhou.moline.ui.screen.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.component.LeafTopBar
import com.yangshengzhou.moline.ui.navigation.LeafPage
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/** 计算工具箱单个功能页：顶栏返回 + 单一功能卡片，聚焦输入。 */
@Composable
fun CalcToolPage(page: LeafPage, measureDecimals: Int, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LeafTopBar(
            title = stringResource(page.labelRes),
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = LeafSpacing.ContentBottom),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH),
                verticalArrangement = Arrangement.spacedBy(LeafSpacing.Section),
            ) {
                when (page) {
                    LeafPage.CALC_EXPR -> ExprSection(measureDecimals)
                    LeafPage.CALC_SCALE -> ScaleSection(measureDecimals)
                    LeafPage.CALC_CONVERT -> ConvertSection(measureDecimals)
                    LeafPage.CALC_DMS -> DmsSection(measureDecimals)
                    LeafPage.CALC_ENGINEER -> EngineerSection(measureDecimals)
                    LeafPage.CALC_GEO -> GeoSection(measureDecimals)
                    else -> Unit
                }
            }
        }
    }
}

