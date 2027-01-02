package com.yangshengzhou.moline.ui.screen.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.component.LeafAvatar
import com.yangshengzhou.moline.ui.component.LeafLinkRow
import com.yangshengzhou.moline.ui.component.LeafMemberCard
import com.yangshengzhou.moline.ui.component.LeafPageHeader
import com.yangshengzhou.moline.ui.component.LeafSectionHeader
import com.yangshengzhou.moline.ui.component.LeafStat
import com.yangshengzhou.moline.ui.component.LeafStatStrip
import com.yangshengzhou.moline.ui.theme.LeafColors
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSizes
import com.yangshengzhou.moline.ui.theme.LeafSpacing

/**
 * 我页（原型第三屏）：登录头 → 会员金卡 → 三格统计 → 会员服务分组卡 → 更多服务。
 */
@Composable
fun ProfileScreen(
    drawingCount: Int,
    userName: String?,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onMember: () -> Unit,
    onOrders: () -> Unit,
    onRights: () -> Unit,
    onFaq: () -> Unit,
    onAi: () -> Unit,
    onPrivacy: () -> Unit,
    onSettings: () -> Unit,
    onHelp: () -> Unit,
    onAbout: () -> Unit,
    onDrawings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LeafColors.topMist()),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(bottom = LeafSpacing.ContentBottom),
        ) {
            item("header") {
                Column {
                    Spacer(Modifier.height(18.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = userName == null, onClick = onLogin),
                    ) {
                        LeafPageHeader(
                            title = userName ?: stringResource(R.string.me_login),
                            subtitle = if (userName == null) {
                                stringResource(R.string.login_subtitle)
                            } else {
                                stringResource(R.string.me_logged_in)
                            },
                            avatarSize = LeafSizes.AvatarLg,
                            avatar = { LeafAvatar(size = LeafSizes.AvatarLg) },
                            onAvatarClick = if (userName == null) onLogin else onLogout,
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    LeafMemberCard(
                        title = stringResource(R.string.me_member_title),
                        subtitle = stringResource(R.string.me_member_subtitle),
                        prices = listOf(
                            stringResource(R.string.me_price_month),
                            stringResource(R.string.me_price_year),
                            stringResource(R.string.me_price_life),
                        ),
                        priceNote = stringResource(R.string.me_price_note),
                        corner = stringResource(R.string.me_member_corner),
                        onOpen = onMember,
                    )
                    Spacer(Modifier.height(18.dp))
                    LeafStatStrip(
                        stats = listOf(
                            LeafStat("不限", stringResource(R.string.me_stat_unlimited)),
                            LeafStat(SUPPORTED_FORMATS.toString(), stringResource(R.string.me_stat_formats)),
                            LeafStat(drawingCount.toString(), stringResource(R.string.me_stat_drawings)),
                        ),
                        onStatClick = { index -> if (index == 2) onDrawings() },
                    )
                    Spacer(Modifier.height(18.dp))
                }
            }
            item("member-links") {
                Surface(
                    shape = LeafRadius.Card,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = LeafSpacing.ScreenH),
                ) {
                    Column {
                        LeafLinkRow(
                            icon = Icons.Rounded.WorkspacePremium,
                            title = stringResource(R.string.me_menu_member),
                            trailing = stringResource(R.string.me_member_off),
                            showDivider = true,
                            onClick = onMember,
                        )
                        LeafLinkRow(
                            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                            title = stringResource(R.string.me_menu_orders),
                            showDivider = true,
                            onClick = onOrders,
                        )
                        LeafLinkRow(
                            icon = Icons.Rounded.Diamond,
                            title = stringResource(R.string.me_menu_rights),
                            onClick = onRights,
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
                LeafSectionHeader(title = stringResource(R.string.me_more_services))
                Spacer(Modifier.height(12.dp))
            }
            item("services") {
                Surface(
                    shape = LeafRadius.Card,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = LeafSpacing.ScreenH),
                ) {
                    Column {
                        LeafLinkRow(
                            icon = Icons.Rounded.AutoFixHigh,
                            title = stringResource(R.string.home_quick_ai),
                            trailing = stringResource(R.string.me_vip_only),
                            showDivider = true,
                            onClick = onAi,
                        )
                        LeafLinkRow(
                            icon = Icons.AutoMirrored.Rounded.HelpOutline,
                            title = stringResource(R.string.me_menu_faq),
                            showDivider = true,
                            onClick = onFaq,
                        )
                        LeafLinkRow(
                            icon = Icons.Rounded.PrivacyTip,
                            title = stringResource(R.string.me_privacy),
                            showDivider = true,
                            onClick = onPrivacy,
                        )
                        LeafLinkRow(
                            icon = Icons.Rounded.Settings,
                            title = stringResource(R.string.me_settings),
                            showDivider = true,
                            onClick = onSettings,
                        )
                        LeafLinkRow(
                            icon = Icons.Rounded.ChatBubbleOutline,
                            title = stringResource(R.string.me_help),
                            showDivider = true,
                            onClick = onHelp,
                        )
                        LeafLinkRow(
                            icon = Icons.Rounded.Info,
                            title = stringResource(R.string.me_about),
                            showDivider = userName != null,
                            onClick = onAbout,
                        )
                        if (userName != null) {
                            LeafLinkRow(
                                icon = Icons.AutoMirrored.Rounded.Logout,
                                title = stringResource(R.string.me_logout),
                                onClick = onLogout,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 可打开的图纸格式数，与 ParseSupport 的判定表一致。 */
private const val SUPPORTED_FORMATS = 14
