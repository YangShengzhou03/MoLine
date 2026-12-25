# 墨线 Moline

[![GitHub stars](https://img.shields.io/github/stars/YangShengzhou03/MoLine?style=flat-square)](https://github.com/YangShengzhou03/MoLine) [![License: GPL v3](https://img.shields.io/github/license/YangShengzhou03/MoLine?style=flat-square)](https://www.gnu.org/licenses/gpl-3.0.html) [![Platform](https://img.shields.io/badge/platform-Android-1F2329?style=flat-square&logo=android)](#) [![Min SDK](https://img.shields.io/badge/minSdk-26-1F2329?style=flat-square)](#) [![Permissions](https://img.shields.io/badge/permissions-0-1F2329?style=flat-square)](#) [![Offline](https://img.shields.io/badge/network-offline-1F2329?style=flat-square)](#) [![Third&#8209;party deps](https://img.shields.io/badge/third--party-0-1F2329?style=flat-square)](#)

免费离线的 Android CAD 看图工具：打开 DWG / DXF 图纸，缩放平移查看、测量长度 / 面积 / 角度、查看实体属性与图层、导出 PNG。**免费 · 离线 · 无广告 · 零权限 · 零第三方依赖。**

仓库地址：<https://github.com/YangShengzhou03/MoLine>

## 效果图

| 图纸库 | 图纸查看 |
|---|---|
| ![图纸库](assets/screenshot_home.png) | ![图纸查看](assets/screenshot_viewer.png) |

| 图层面板 | 工程计算 |
|---|---|
| ![图层面板](assets/screenshot_layers.png) | ![工程计算](assets/screenshot_calc.png) |

## 功能总览

- **首页图纸库**：最近 / 收藏双页签，DWG / DXF 格式筛选，双列文件卡片；长按卡片进入多选模式（底部操作栏替换导航栏：删除 / 分享 / 转PDF）；独立搜索页实时过滤，带搜索历史（最近 10 条，可一键清除）。
- **查看页**：全屏看图（双指捏合缩放 / 单指平移带惯性 / 双击放大，图纸方向恒定不旋转）；测量工具含两点长度、连续测量、面积 / 周长、点到线距离、直径，支持对象捕捉（端点 / 中点 / 交点 / 圆心）；实体属性拾取、图层显隐、批注标记、图纸内文字搜索、PaperSpace 布局页签、图纸对比（叠加第二张图纸，按包围盒中心对齐）；导出 PNG（1x / 2x / 3x）、PDF，以及「纸张出图」（A0~A4、1:1~1:1000，PNG / PDF）；大图纸自动启用快速模式。加载中不设「取消」按钮，左滑返回即取消。
- **更多格式**：PLT / NC（G-code）/ 点数据（CSV / XYZ / PTS）解析，PNG / JPG / BMP / WEBP / GIF / HEIF / AVIF / PDF 独立查看，ZIP / JAR / KMZ 压缩包内直接打开图纸。
- **计算页**：表达式、比例尺、单位换算、度分秒、坐标正反算（极坐标 / 坐标反算）、几何与钢材计算。
- **我页**：设置中心（测量单位、导出倍率、主题模式、图纸底色、屏幕常亮、字体替换、清除缩略图缓存）、帮助、清除记录、关于。
- **新建图纸**：底栏中央加号弹出「新建 / 打开」菜单，可新建空白图纸进入查看页。
- **崩溃兜底**：主进程未处理异常写入本地日志，下次启动询问是否导出（分享 / 关闭），零权限、不自动上传。
- **多语言**：界面文案全部资源化（`values/strings.xml`），当前统一呈现中文；`values-en/strings.xml` 英文资源同步维护，供后续按系统语言切换。
- **冷启动**：品牌启动页；外部文件管理器唤起时启动页覆盖解析等待。

## 技术架构

Kotlin + Jetpack Compose（Material3），单 Activity + 枚举页面态导航（`LeafPage`），Crossfade 页面过渡。

| 模块 | 职责 |
|---|---|
| `app` | 全部 UI（Compose 界面、导航、设置、缩略图缓存、仓库层）与工程计算引擎（`calc` 包，纯 Kotlin 可单测） |
| `parser` | DWG / DXF 解析（独立进程 `ParserClient`，避免大文件阻塞 UI 进程） |
| `parser-dwg` | DWG 解析（JNI 桥接 libredwg） |
| `parser-dxf` | DXF / 二进制 DXF / HPGL(PLT) / G-code / 点数据解析 |
| `cad-core` | 核心数据模型（`DrawingModel` / `GeometryModel` / 图层 / 块展开 / LCG 缓存格式 / 命中测试） |
| `engine` | 软件渲染（`RenderPipeline` + RTree 可视性裁剪、`CadSurfaceView` 渲染线程、测量覆盖层、导出 / 缩略图渲染器） |

## 构建与运行

要求 JDK 17+（推荐 JDK 21）与 Android SDK：

```bash
# Windows：显式指定 JDK（本机默认 Java 8 时必须）
JAVA_HOME="/path/to/jdk21" ./gradlew :app:assembleDebug

# 单元测试
JAVA_HOME="/path/to/jdk21" ./gradlew test
```

产物：`app/build/outputs/apk/debug/app-debug.apk`，可直接安装（debug 签名）。

## 应用信息（发布）

| 项 | 值 |
|---|---|
| 应用名 | 墨线（英文系统桌面显示 Moline） |
| 包名 | `com.yangshengzhou.moline` |
| 版本 | versionName `0.1.0` / versionCode `1`（发版时递增） |
| minSdk / targetSdk | 26 / 36 |
| 签名算法 | SHA256withRSA |
| 证书 MD5 | `41:B7:2D:AC:CD:17:49:76:7F:FD:7E:77:C6:C0:A9:29` |
| 证书 SHA1 | `88:A2:80:D8:BA:54:05:EB:DF:69:C9:C4:53:43:05:D9:ED:ED:25:F8` |
| 证书 SHA256 | `DC:F1:64:E7:4E:7F:5E:8B:5A:8B:A9:27:64:5E:1E:49:B7:C1:A2:C9:E7:AB:BE:42:02:73:69:2D:58:9F:86:75` |
| 证书 DN | `CN=yangshengzhou, OU=Moline, O=Moline, L=Beijing, ST=Beijing, C=CN` |
| 有效期 | 2026-12-07 ~ 2056-11-29 |

> 签名指纹为公开信息（可从任意已签名 APK 提取），可安全公开；密钥库 `moline-release.jks` 与 `keystore.properties`（含密码）已随 `.gitignore` 排除，请勿提交仓库。

## 分发

- **GitHub Releases**：<https://github.com/YangShengzhou03/MoLine/releases> 打 tag 发版，作为开源工具主入口。
- **F-Droid**：零权限、零第三方依赖、可复现构建，符合收录标准（收录元数据与 Fastlane 文案另行整理）。
- **应用商店**：酷安等第三方商店与 CAD 从业者社群冷启动；ASO 关键词：DWG 看图器 / CAD 查看器 / 图纸测量。

## Star History

[![Star History Chart](https://api.star-history.com/svg?repos=YangShengzhou03/MoLine&type=Date)](https://star-history.com/#YangShengzhou03/MoLine&Date)

## 设计规范

- 品牌色仅 `#1F2329`（品牌墨黑，与启动页同源；深色主题主色反相为亮墨 `#E6E9ED`）与白色两色体系，禁渐变、禁 emoji
- 灰底画布 `#F5F6F8` + 白色卡片分层；分层圆角（控件 8dp / 卡片 12dp / 对话框 16dp / 弹层 20dp）
- 间距、圆角、透明度全部收敛为全局 token（`LeafSpacing` / `LeafRadius` / `LeafAlpha`）
- 全部文案走 `strings.xml` 资源化，代码零硬编码中文

## 红线约束

1. 零第三方依赖（仅 AndroidX / Kotlin 官方库）
2. 零权限（打开文件走 SAF，分享用 `FLAG_GRANT_READ_URI_PERMISSION`）
3. 解析与渲染全部本地完成，无网络、无遥测

## 许可与版权

- 代码以 **GNU GPL v3** 开源发布（全文见 [LICENSE](LICENSE)），使用、修改、再分发须遵循该协议条款。
- 「墨线 / Moline」名称、品牌标识与全部自研代码的权利由版权所有者保留。
- **Copyright © 2026 yangshengzhou. All rights reserved.**
