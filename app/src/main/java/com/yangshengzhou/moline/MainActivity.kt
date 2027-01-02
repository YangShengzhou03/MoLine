package com.yangshengzhou.moline

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.yangshengzhou.moline.data.CrashLog
import com.yangshengzhou.moline.data.SettingsRepository
import com.yangshengzhou.moline.data.ThemeMode
import com.yangshengzhou.moline.data.locale
import com.yangshengzhou.moline.parser.ParserClient
import com.yangshengzhou.moline.ui.app.ExternalRef
import com.yangshengzhou.moline.ui.app.LeafApp
import com.yangshengzhou.moline.ui.app.LeafThemeHooks
import com.yangshengzhou.moline.ui.theme.MolineTheme
import java.util.Locale

/**
 * 唯一 Activity：只负责进程级的三件事——
 * 语言上下文（ADR-004）、主题/常亮状态、外部「打开方式」唤起（ADR-033）。
 * 页面与业务在 `ui.app.LeafApp` 及其持有者里。
 */
class MainActivity : ComponentActivity() {

    /**
     * 应用内语言（ADR-004）：默认跟随系统；用户选择中文 / English 后按所选语言
     * 包装 Context，文案立即切换，无需系统级权限、无需联网。
     * attachBaseContext 在 Activity 创建与 recreate 时都会调用，切换语言即重建即可生效。
     */
    override fun attachBaseContext(newBase: Context) {
        val locale = SettingsRepository(newBase).language.locale
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(locale)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private val parserClient by lazy { ParserClient(this) }

    /** 外部唤起携带的图纸引用：onCreate 与 onNewIntent 统一写入。 */
    private var externalRef by mutableStateOf<ExternalRef?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        intent?.data?.let { externalRef = ExternalRef(it.toString()) }
        setContent {
            val context = LocalContext.current
            val settings = remember { SettingsRepository(context) }
            var themeMode by remember { mutableStateOf(settings.themeMode) }
            var languageMode by remember { mutableStateOf(settings.language) }
            var keepScreenOn by remember { mutableStateOf(settings.keepScreenOn) }

            // 查看图纸时屏幕常亮（设置项实时生效）
            LaunchedEffect(keepScreenOn) {
                if (keepScreenOn) {
                    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            val darkTheme = when (themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            val hooks = LeafThemeHooks(
                themeMode = themeMode,
                languageMode = languageMode,
                keepScreenOn = keepScreenOn,
                onThemeChange = {
                    themeMode = it
                    settings.themeMode = it
                },
                onLanguageChange = {
                    languageMode = it
                    settings.language = it
                    recreate()
                },
                onKeepScreenOnChange = {
                    keepScreenOn = it
                    settings.keepScreenOn = it
                },
            )
            MolineTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LeafApp(
                        parserClient = parserClient,
                        settingsRepo = settings,
                        hooks = hooks,
                        externalRef = externalRef,
                        onExternalHandled = { externalRef = null },
                    )
                }
            }
        }
    }

    /** 应用已在运行时再次从文件管理器打开图纸：复用实例直接加载（singleTask，ADR-033）。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            intent.data?.let { externalRef = ExternalRef(it.toString()) }
        }
    }
}
