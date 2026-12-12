# 墨线 Moline

免费离线的 Android CAD 看图工具：打开 DWG / DXF 图纸，缩放平移查看、测量长度 / 面积 / 角度、查看实体属性与图层、导出 PNG。**免费 · 离线 · 无广告 · 零权限 · 零第三方依赖。**

## 功能总览

- **首页图纸库**：最近 / 收藏双页签，DWG / DXF 格式筛选，双列文件卡片；长按卡片进入多选模式（底部操作栏替换导航栏：删除 / 分享 / 转PDF）；独立搜索页实时过滤，带搜索历史（最近 10 条，可一键清除）。
- **查看页**：全屏看图（双指捏合缩放 / 单指平移带惯性 / 双击放大，图纸方向恒定不旋转）；测量工具含两点长度、连续测量、面积 / 周长、点到线距离、直径，支持对象捕捉（端点 / 中点 / 交点 / 圆心）；实体属性拾取、图层显隐、批注标记、图纸内文字搜索、PaperSpace 布局页签、图纸对比（叠加第二张图纸，按包围盒中心对齐）；导出 PNG（1x / 2x / 3x）、PDF，以及「纸张出图」（A0~A4、1:1~1:1000，PNG / PDF）；大图纸自动启用快速模式。加载中不设「取消」按钮，左滑返回即取消。
- **计算页**：工程单位换算（长度 / 面积 / 角度）与坐标正反算（极坐标 / 坐标反算）。
- **我页**：设置中心（测量单位、导出倍率、主题模式、图纸底色、屏幕常亮、清除缩略图缓存）、帮助、清除记录、关于。
- **新建图纸**：底栏中央加号弹出「新建 / 打开」菜单，可新建空白图纸进入查看页。
- **崩溃兜底**：主进程未处理异常写入本地日志，下次启动询问是否导出（分享 / 关闭），零权限、不自动上传。
- **多语言**：中文（默认）与英文界面，全部文案走 `strings.xml` 资源化。
- **冷启动**：品牌启动页；外部文件管理器唤起时启动页覆盖解析等待。

## 技术架构

Kotlin + Jetpack Compose（Material3），单 Activity + 枚举页面态导航（`LeafPage`），Crossfade 页面过渡。

| 模块 | 职责 |
|---|---|
| `app` | 全部 UI（Compose 界面、导航、设置、缩略图缓存、仓库层） |
| `parser` | DWG / DXF 解析（独立进程 `ParserClient`，避免大文件阻塞 UI 进程） |
| `cad-core` | 核心数据模型（`DrawingModel` / `GeometryModel` / 图层 / 块展开 / LCG 缓存格式 / 命中测试） |
| `engine` | 软件渲染（`RenderPipeline` + RTree 可视性裁剪、`CadSurfaceView` 渲染线程、测量覆盖层、导出 / 缩略图渲染器） |
| `calc` | 工程计算引擎（单位换算、坐标计算，纯 Kotlin 可单测） |

关键工程决策见 `docs/03-技术决策记录-ADR.md`（ADR-001 ~ ADR-027），涵盖：双进程解析隔离、渲染线程模型、RTree 裁剪、分层圆角视觉体系、导航枚举化、设置中心等。

## 构建与运行

要求 JDK 17 与 Android SDK：

```bash
# Windows（本机默认 Java 8 时需显式指定）
JAVA_HOME="C:/Users/Yangshengzhou/.jdks/ms-17.0.21.0.2" ./gradlew :app:assembleDebug

# 单元测试
JAVA_HOME="...jdk17..." ./gradlew test
```

产物：`app/build/outputs/apk/debug/app-debug.apk`，可直接安装（debug 签名）。

## 分发

- **GitHub Releases**：打 tag 发版，README 置顶截图 / GIF，作为开源工具主入口。
- **F-Droid**：收录元数据见 `metadata/com.moline.leafcad.yml`，Fastlane 文案见 `fastlane/metadata/android/`（中英双语）。零第三方依赖、零权限、可复现构建符合其收录标准。
- **应用商店**：酷安等第三方商店与 CAD 从业者社群冷启动；ASO 关键词：DWG 看图器 / CAD 查看器 / 图纸测量。

> 提交 F-Droid 前，请将 `metadata/com.moline.leafcad.yml` 中的仓库地址替换为实际地址。

## 设计规范

- 品牌色仅 `#1F2329`（品牌墨黑，与启动页同源；深色主题主色反相为亮墨 `#E6E9ED`）与白色两色体系，禁渐变、禁 emoji
- 灰底画布 `#F5F6F8` + 白色卡片分层；分层圆角（控件 8dp / 卡片 12dp / 对话框 16dp / 弹层 20dp）
- 间距、圆角、透明度全部收敛为全局 token（`LeafSpacing` / `LeafRadius` / `LeafAlpha`）
- 全部文案走 `strings.xml` 资源化，代码零硬编码中文

## 红线约束

1. 零第三方依赖（仅 AndroidX / Kotlin 官方库）
2. 零权限（打开文件走 SAF，分享用 `FLAG_GRANT_READ_URI_PERMISSION`）
3. 解析与渲染全部本地完成，无网络、无遥测

## 文档

- `docs/01-总体架构.md` — 模块划分与数据流
- `docs/02-模块详细设计.md` — 各模块内部设计
- `docs/03-技术决策记录-ADR.md` — 27 条架构决策及备选否决理由
- `docs/04-风险与对策.md` — 技术风险清单
- `.trae/rules/project_rules.md` — 项目编码规范（配色 / 圆角 / 命名 / 红线）

## 许可与版权

- 代码以 **GNU GPL v3** 开源发布，使用、修改、再分发须遵循该协议条款。
- 「墨线 / Moline」名称、品牌标识与全部自研代码的权利由版权所有者保留。
- **Copyright © 2026 yangshengzhou. All rights reserved.**
