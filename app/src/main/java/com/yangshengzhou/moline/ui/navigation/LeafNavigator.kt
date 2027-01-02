package com.yangshengzhou.moline.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * 页面栈（ADR-024）：栈顶即当前页，返回键出栈。
 *
 * 底栏一级页入栈即重置（`reset`），二级页 / 覆盖页压栈，
 * 这样多层跳转后返回不会串页，也不必用「记住来源页」的零散变量。
 */
@Stable
class LeafNavigator(start: LeafPage) {

    var stack: List<LeafPage> by mutableStateOf(listOf(start))
        private set

    /** 当前页（栈顶）。 */
    val page: LeafPage get() = stack.last()

    /** 回到一级页：清空栈。 */
    fun reset(target: LeafPage) {
        stack = listOf(target)
    }

    /** 前进：一级页重置栈，其余压栈。 */
    fun go(target: LeafPage) {
        if (page == target) return
        stack = if (target.isTabRoot) listOf(target) else stack + target
    }

    /** 置顶替换（查看页解析后判定为栅格 / 压缩包时用）。 */
    fun replaceTop(target: LeafPage) {
        stack = stack.dropLast(1) + target
    }

    /** 出栈；已是根页则返回 false（交给系统处理返回）。 */
    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack = stack.dropLast(1)
        if (page == LeafPage.SPLASH) reset(LeafPage.HOME)
        return true
    }

    /** 直接还原整条栈（进程重建恢复用）。 */
    internal fun restore(pages: List<LeafPage>) {
        stack = pages
    }
}

/** 进程重建后恢复页面栈（存枚举名，避免依赖枚举序号）。 */
private val LeafNavigatorSaver: Saver<LeafNavigator, List<String>> = Saver(
    save = { navigator -> navigator.stack.map(LeafPage::name) },
    restore = { saved ->
        val pages = saved.mapNotNull { name -> LeafPage.entries.firstOrNull { it.name == name } }
        LeafNavigator(pages.firstOrNull() ?: LeafPage.SPLASH).apply {
            if (pages.isNotEmpty()) restore(pages)
        }
    },
)

@Composable
fun rememberLeafNavigator(start: LeafPage = LeafPage.SPLASH): LeafNavigator =
    rememberSaveable(saver = LeafNavigatorSaver) { LeafNavigator(start) }
