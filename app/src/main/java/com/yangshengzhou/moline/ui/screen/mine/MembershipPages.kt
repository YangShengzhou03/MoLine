package com.yangshengzhou.moline.ui.screen.mine

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.component.EmptyState
import com.yangshengzhou.moline.ui.component.LeafGroupCard
import com.yangshengzhou.moline.ui.component.LeafLinkRow
import com.yangshengzhou.moline.ui.component.LeafMemberCard
import com.yangshengzhou.moline.ui.component.LeafSubPage
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import com.yangshengzhou.moline.ui.theme.LeafType

/**
 * 会员中心：金卡 + 权益清单 + 三档套餐。创始内测期全部 0 元，
 * 点击开通弹「创始内测」提示，保留付费心智与后续接入支付的入口。
 */
@Composable
fun MembershipScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val claim: () -> Unit = {
        Toast.makeText(context, R.string.toast_member_pending, Toast.LENGTH_SHORT).show()
    }
    LeafSubPage(title = stringResource(R.string.me_menu_member), onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = LeafSpacing.ContentBottom),
        ) {
            Spacer(Modifier.height(16.dp))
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
                onOpen = claim,
            )
            Spacer(Modifier.height(20.dp))
            LeafGroupCard(modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH)) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    MemberBenefits()
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.member_plan_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH),
            )
            Spacer(Modifier.height(10.dp))
            LeafGroupCard(modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH)) {
                Column {
                    LeafLinkRow(
                        icon = Icons.Rounded.Payments,
                        title = stringResource(R.string.member_plan_month),
                        trailing = stringResource(R.string.member_price_month),
                        showDivider = true,
                        onClick = claim,
                    )
                    LeafLinkRow(
                        icon = Icons.Rounded.Payments,
                        title = stringResource(R.string.member_plan_year),
                        trailing = stringResource(R.string.member_price_year),
                        showDivider = true,
                        onClick = claim,
                    )
                    LeafLinkRow(
                        icon = Icons.Rounded.Payments,
                        title = stringResource(R.string.member_plan_life),
                        trailing = stringResource(R.string.member_price_life),
                        onClick = claim,
                    )
                }
            }
        }
    }
}

/** 权益说明：权益清单 + 创始价说明。 */
@Composable
fun RightsScreen(onBack: () -> Unit) {
    LeafSubPage(title = stringResource(R.string.me_menu_rights), onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = LeafSpacing.ContentBottom),
        ) {
            Spacer(Modifier.height(16.dp))
            LeafGroupCard(modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH)) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    MemberBenefits()
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.member_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = LeafSpacing.ScreenH),
            )
        }
    }
}

/** 我的订单：创始内测期无付费，空态占位。 */
@Composable
fun OrdersScreen(onBack: () -> Unit) {
    LeafSubPage(title = stringResource(R.string.me_menu_orders), onBack = onBack) {
        EmptyState(
            title = stringResource(R.string.orders_empty_title),
            hint = stringResource(R.string.orders_empty_hint),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 会员权益清单：会员中心与权益说明共用同一份内容。 */
@Composable
private fun MemberBenefits() {
    val benefits = listOf(
        R.string.member_benefit_view to R.string.member_benefit_view_desc,
        R.string.member_benefit_format to R.string.member_benefit_format_desc,
        R.string.member_benefit_export to R.string.member_benefit_export_desc,
        R.string.member_benefit_convert to R.string.member_benefit_convert_desc,
        R.string.member_benefit_support to R.string.member_benefit_support_desc,
    )
    benefits.forEach { (titleRes, descRes) ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LeafSpacing.CardInner, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(titleRes), style = LeafType.RowTitle)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(descRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
