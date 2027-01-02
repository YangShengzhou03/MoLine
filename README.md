# Moline 墨线 CAD

> 纯离线，零权限。手机上直接打开 DWG / DXF 图纸，看清每一根线。

[![Stars](https://img.shields.io/github/stars/YangShengzhou03/Moline?style=for-the-badge&color=f59e0b)](https://github.com/YangShengzhou03/Moline/stargazers) [![License](https://img.shields.io/github/license/YangShengzhou03/Moline?style=for-the-badge&color=blue)](https://github.com/YangShengzhou03/Moline/blob/main/LICENSE) [![Release](https://img.shields.io/github/v/release/YangShengzhou03/Moline?style=for-the-badge&color=success)](https://github.com/YangShengzhou03/Moline/releases) [![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=for-the-badge&logo=android&logoColor=000)](https://developer.android.com) ![Offline](https://img.shields.io/badge/Offline-100%25-00b894?style=for-the-badge) ![No Permission](https://img.shields.io/badge/Permission-Zero-ee5253?style=for-the-badge)

## 你是否也有这样的烦恼

工地上甲方甩来一份 DWG 图纸，你手机里装了三个看图软件，全都要求注册登录、看广告解锁、上传云端转换，转完还糊成了马赛克。你想在手机上量一下开间尺寸，被告知这是会员功能。你想导出一张图发给班组，发现角落里印着水印。你只是想看一眼图纸，却先被要求交出隐私和耐心。

图纸是工程师的语言，看图不该这么难。墨线就是为了这个而生的。

打开软件，选一份图纸，直接看。整个过程不需要联网，不需要注册账号，不需要上传任何文件（「我」页里的「登录」只是本机身份记录，保存在设备本地，不上传）。图纸在你手机里，解析在你手机里，渲染在你手机里，从始至终数据不出你的设备。这款应用连一条网络权限都没有——它想上传也没有路。

## 全格式图纸支持

一个软件打开工程行业的所有图纸格式。DWG 由随安装包内置的绘图内核直接解码出图，平移缩放与布局切换全程原生渲染，运行时不需要联网，也不需要额外的授权文件。DXF 支持 ASCII 文本与二进制格式（R12 起）。PLT 绘图仪文件、数控 G-code（.cnc / .gcode / .tap）、测量点数据（CSV / XYZ / PTS）都有独立解析器。图片格式覆盖 PNG、JPG、BMP、WEBP、GIF、HEIF、AVIF，PDF 文档直接翻页查看，压缩包（ZIP / JAR / KMZ）可以在应用内浏览并直接打开里面的图纸。

你不需要再装第二套软件。收到什么格式，就打开什么格式。

![文件页](assets/home.png)

## 专业级矢量渲染

墨线内置自研 GPU 渲染引擎，基于 OpenGL ES 硬件加速，逐线绘制而不是截图贴图。直线、圆弧、多段线、样条曲线、椭圆、实体填充全部矢量化呈现，放大到极限线条边缘依然干净。HATCH 填充支持实体填充、图案填充与孔洞环（EVEN_ODD 挖洞），块引用完整展开，标注、引线、多行文本（含富文本堆叠与颜色）按原样还原。

线型虚线、按图层配色、ACI 颜色表一应俱全。内置 HiCAD 公开符号字体与仿宋中文字体，常见中文注释、钢筋符号与专业图例无需额外安装字体；非常用 SHX 可在设置中映射到内置或已导入字体。

## 图层与测量

看图不只是看。打开 DXF、PLT、NC、点数据等矢量图纸时，图层管理面板列出全部图层，每层独立控制显隐并显示图层颜色，把错综复杂的水电暖通分层剥离，只看你关心的那一层。拾取模式配合 RTree 空间索引，点哪条线选中哪条线，快速精确。测距模式直接在图上量出长度，单位可切换毫米 / 米 / 图纸单位，小数位数可调。矢量查看器还支持自适应网格线与按文字内容搜索并定位。DWG 走内核出图，提供平移缩放、布局切换与导出，不提供矢量图层树与测量。

适应视图一键缩放到图纸全貌，双指缩放平移跟手流畅。收藏与最近打开记录让常用的图纸始终触手可及，每张图纸自动生成缩略图，列表里一眼认出。

## 图纸转换与高清导出

把 DXF、PLT、NC 这些格式转成 PDF 发给打印店，把 DWG 转成 PDF 或图片发到微信群，这些日常需求墨线全部在手机本地完成，不经过任何服务器。DXF 转 PDF 保留矢量线条，A4 幅面自动横竖，直接打印；DWG 没有可读的几何数据，改由看图内核按 A4 渲染成高清位图再输出，同样白底线稿清晰，可以直接送印。转图片输出 PNG，高清版按 288DPI 渲染，放大查看依然清晰。工具箱「转换」完成后可以直接调起系统分享，不用再去文件管理器里翻。

解析、渲染、导出全程在本机完成，转出来的文件和你在屏幕上看到的一致。

![工具箱](assets/tools.png)

## 工具箱

看图的人手上都缺一把趁手的计算器。工具箱内置六个计算工具：表达式计算支持三角函数、对数、幂、取模、阶乘；比例尺换算在图纸距离与实际距离之间互算，内置常见比例；单位换算覆盖长度、面积、角度常用单位；度分秒转换服务测量放样；工程坐标计算提供坐标正算（起点 + 距离 + 方位角）与反算（两点求距离 + 方位角）；几何与结构提供三角形、圆与弧、圆钢 / 钢板 / 钢管重量计算。每一项都是独立页面，即用即走。

![工程计算](assets/calc.png)

## 会员与创始内测

墨线按专业软件的标准打造会员体系：高清导出、格式转换、专业测量全部不限次。现在处于创始内测期，全部功能免费开放，内测期结束后按三档套餐收费（月 ¥9.9 / 年 ¥29.9 / 终身 ¥33.9）。会员中心可以随时查看权益清单，订单与权益说明页面一目了然。

内测期结束后按创始价正式收费，早来的都是赚到。

![会员中心](assets/membership.png)

## 我的数据我做主

墨线是零权限应用：不申请网络、不申请存储、不申请定位、不申请通讯录，任何权限都没有。打开图纸用的是系统文件选择器，解析渲染全部在本机完成，崩溃日志只留在设备本地并且默认不上传。没有云端账号体系，没有云端同步，没有埋点统计；「登录」只是本机身份记录，退出即清除。你的图纸只属于你。

![我的页面](assets/me.png)

## 为什么是墨线

市面上的手机看图软件大多靠订阅收费，一年上百块，看图之前先看三十秒广告。转换功能强制上传云端，图纸还没打开就已经泄露。免费版到处是水印和限制，真正的看图体验被锁在会员墙后面。更普遍的问题是渲染质量：把矢量图渲染成模糊位图，放大五倍就认不出线条。

墨线的差异化非常直接。手写 Kotlin DXF 解析器、随包内置的 DWG 内核加自研 GPU 渲染引擎，保真度对标桌面级 CAD；全格式支持一个软件通吃；转换与导出全部本地完成，图纸永不出设备；零权限零广告，无云端账号，安装即用；内置工程字体与符号库，中文图纸完美呈现；工程计算与工具箱让看图的人不再切换应用。

## 下载与安装

推荐从 GitHub Release 下载最新 APK，安装即用，无需任何额外配置。

[![Release](https://img.shields.io/github/v/release/YangShengzhou03/Moline?style=for-the-badge&color=success)](https://github.com/YangShengzhou03/Moline/releases)

## 技术架构

墨线采用多模块 Android 架构。界面层使用 Kotlin + Jetpack Compose + Material 3，界面以自建组件体系（Leaf 组件库）为主，风格统一克制。解析层分双路：DXF / PLT / NC / 点数据由 Kotlin 解析器直接处理并转成统一几何模型，DWG 交由内置绘图内核在独立渲染线程出图（`:oda` 模块，仅 arm64-v8a）。自绘渲染引擎（modou 模块）基于 OpenGL ES，配合空间索引实现流畅的大图交互。

图纸打开时会在应用私有目录保留一份文件快照，缩略图单独缓存；导出管线复用渲染引擎，PDF 与位图输出所见即所得。核心模块（cad-core、parser、parser-dxf、engine、modou、oda）不引入第三方运行时依赖；界面层使用 AndroidX / Jetpack Compose / Material 3（Apache-2.0）；安装包完全自包含。

## 源码构建

源码构建需要 JDK 17（实测 17.0.21）与 Android SDK。克隆仓库后执行 `./gradlew assembleDebug` 构建调试包（Windows 使用 `.\gradlew.bat`），构建产物位于 app/build/outputs/。首次构建需要联网下载依赖。

## 系统要求

操作系统：Android 8.0（API 26）及以上，HEIF 图片查看需要 Android 9+，AVIF 需要 Android 12+。安装包体积以实际构建产物为准（内置仿宋字体、DWG 内核与示例图纸）。无需独立显卡，渲染使用手机 GPU。

## 常见问题

墨线能打开哪些格式？DWG、DXF、PLT、NC（.cnc/.gcode/.tap）、点数据（.csv/.xyz/.pts）、PNG、JPG、BMP、WEBP、GIF、HEIF、AVIF、PDF、ZIP（含 .jar/.kmz），全部本地解析。

需要联网吗？完全不需要。解析、渲染、转换、导出全部在本机完成，应用本身没有申请任何网络权限。

图纸安全吗？安全。图纸不会离开你的手机，没有云端账号，没有云端，没有上传通道。

中文和特殊符号显示正常吗？内置仿宋中文字体与 HiCAD 符号字体；非常用 SHX 工程字体可在设置中映射到内置或已导入字体，常见中文注释与专业符号无需额外安装字体。

转换后的 PDF 带水印吗？不带。高清 PNG 按 288DPI 出图，无任何水印。

## 相关搜索关键词

CAD看图软件，DWG查看器，DXF看图，手机CAD，DWG转PDF，图纸转换，CAD测量，离线CAD看图，安卓CAD看图，免费CAD看图，图纸查看器，建筑图纸查看，机械图纸查看，CAD图纸管理，离线DWG看图

## 许可

本项目源码开放，具体协议见仓库 LICENSE 文件。DWG 看图内核为随安装包内置的闭源组件，运行时不依赖任何额外授权文件或密钥。项目地址：https://github.com/YangShengzhou03/Moline

## Star History

[![Star History Chart](https://api.star-history.com/svg?repos=YangShengzhou03/Moline&type=Date)](https://star-history.com/#YangShengzhou03/Moline&Date)

让每一位工程师，零成本、零门槛看清每一张图纸。
