package com.yangshengzhou.moline.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R

/**
 * 启动页（ADR-025）：墨黑整屏（#1F2329）+ 白色圆角底 Logo + 应用名 + 标语 + 版权。
 *
 * 图标严格居中于屏幕中心，应用名 / 标语 / 版权在图标下方渐现，
 * 观感为「一个连续的开屏」而非两段启动页。
 * 冷启动展示约 1.1s 后自动进入首页；期间后台解析已开始，无形等待。
 */
@Composable
fun SplashScreen(modifier: Modifier = Modifier) {
    var textShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { textShown = true }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorResource(R.color.splash_bg)),
    ) {
        // 白色圆角底 + 蓝图 M 应用图标：严格居中，与图标本身的圆角矩形呼应
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color.White.copy(alpha = 0.92f),
            modifier = Modifier
                .align(Alignment.Center)
                .size(120.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(R.mipmap.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(72.dp),
                )
            }
        }
        // 应用名与标语：图标正下方渐现（图标中心 = 屏幕中心；
        // 文字块整体仍居中对齐后用 offset 下移，使其顶缘落在图标底缘之下）
        AnimatedVisibility(
            visible = textShown,
            enter = fadeIn(animationSpec = tween(durationMillis = 300)),
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = 110.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.more_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.75f),
                )
            }
        }
        // 底部版权信息：同步渐现
        AnimatedVisibility(
            visible = textShown,
            enter = fadeIn(animationSpec = tween(durationMillis = 300)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Text(
                text = stringResource(R.string.splash_copyright),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 48.dp),
            )
        }
    }
}
