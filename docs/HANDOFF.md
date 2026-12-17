# 墨境｜开发交接与下一步

**交接基线为 v0.5.0，Android 测试版。** 第一阶段已有可运行基础，第二阶段完成了双栏联动、套索、图层和备份等核心能力，仍有功能和设备验收未完成。下一项建议做画布框选导出。此前只查看过相关代码，没有提交该功能。

## 1. 给新对话的起始指令

> 你将接手一个已有的 Kotlin 原生 Android 平板笔记项目「墨境」。请用简体中文沟通。仓库 https://github.com/youymim/Mojing 。先检查当前工作区和 main 分支最新提交，读 docs/HANDOFF.md、README.md、docs/验证记录.md，保留已有改动。若已有更新，以实际代码和最新用户要求为准。不要从零重写，也不用重新输出整套需求文档。若没有其他指定任务，请从第二阶段的画布框选导出 PNG 和 PDF 开始。直接实现真实代码，每完成一个模块就编译、检查、运行测试并修复问题。优先确保本地数据安全、书写连续性、稳定性和操作效率。交付时给出可安装的已签名 APK、完整源码 ZIP、可点击下载链接、测试证据和未完成清单。没有真机数据时不要声称已达到性能目标。

## 2. 获取项目

| 用途 | 入口 |
| --- | --- |
| 日常开发 | [GitHub 主分支](https://github.com/youymim/Mojing/tree/main) · [最新完整工程 ZIP](https://github.com/youymim/Mojing/archive/refs/heads/main.zip) |
| 复现已发布版本 | [v0.5.0 发布页](https://github.com/youymim/Mojing/releases/tag/v0.5.0) · [固定版本源码](https://github.com/youymim/Mojing/archive/refs/tags/v0.5.0.zip) |
| 平板安装 | [0.5.0 调试签名 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.5.0-debug.apk) · [SHA-256](https://github.com/youymim/Mojing/blob/downloads/SHA256SUMS) |
| 使用与设计 | [操作指南](https://github.com/youymim/Mojing/blob/main/docs/联动与备份.md) · [需求、架构、存储与阶段设计](https://github.com/youymim/Mojing/blob/main/docs/设计与实施.md) |
| 质量基线 | [实际验证记录](https://github.com/youymim/Mojing/blob/main/docs/验证记录.md) · [可重复验收场景](https://github.com/youymim/Mojing/blob/main/docs/验收场景.md) |

发布提交为 `9ee1968faead3e4a1a08a5ccbd9d8c88e1027673`。交接文档在发布后加入 main，固定版本 ZIP 不含这份文档。main 保存工程，downloads 是独立的二进制分支，不要合并到 main。旧对话的云环境下载页可能过期，以 GitHub 为准。

## 3. 产品约束

- 只做 Android 平板。主要目标为小米平板 7S Pro 12.5、澎湃 OS、3∶2 屏幕和手写笔。兼顾横竖屏、系统分屏、小窗和外接键盘。
- 离线学习、阅读教材、论文批注、数学推导、错题整理。无需账户、云同步、广告、订阅、社交、在线 AI 或联网权限。禁止用 WebView 承载书写，禁止整张巨型位图模拟画布。
- 原创简体中文界面，优先内容面积和少步骤操作。低饱和蓝色、浅色默认，提供深色和米黄主题。保留专注模式、可调分栏和独立视口。
- 采用 Android 官方笔输入和系统报告的侧键。小米专有接口需先核实。144 Hz 是设备允许时的目标，不能当作已测结果。

## 4. 已完成及当前边界

| 模块 | 已有能力 | 需要留意 |
| --- | --- | --- |
| 资料库 | 多级文件夹、标签、搜索、最近打开、收藏、置顶、回收站、列表和网格 | 笔记和画布共用自由画布，尚无多页纸本 |
| 笔迹 | 四种笔、压感、历史采样、粗细颜色透明度和平滑设置、整笔擦除、撤销重做、键盘快捷键 | 默认笔写、单指平移、双指缩放，可开启手指书写。真实拒掌和延迟待测 |
| 画布 | 双精度世界坐标、空间分桶、按视口加载、分块绘制、五种纸张；图层显示、锁定、复制、调序；套索移动、复制粘贴、旋转、缩放、删除 | 图层最多 32 层。套索针对当前可编辑层的整笔，最多 2000 笔、20 万个采样点 |
| PDF | 导入本地未加密 PDF，分页、跳页、缩放、记忆位置、文字窗选取复制和全文搜索、手写批注、临时隐藏、另存矢量批注 PDF | 原文件与笔迹分离。导出合并为页面内容。扫描件尚无 OCR，签名或加密文档不支持合并批注 |
| 联动 | 独立 PDF、独立画布、双栏模式；横屏左右、竖屏上下，可交换、拖动分隔条、单侧全屏；多对多关联、框选拖放、双向定位和高亮 | 摘录来自原件，保留页号与页面坐标。摘录与手写笔迹独立移动 |
| 保存 | 抬笔排队增量写入、操作历史、事务、重开恢复、工程及全库导出、校验与副本恢复 | 未提交内容可能因强杀丢失。每日自动备份默认关闭，开启后每天首次返回资料库时执行，可立即备份。全量、未加密、无自动轮换 |

0.5.0 主要修复界面释放时写入队列可能被取消的问题，增加退出保存、跨进程回滚和自动备份验证。自动备份经用户选择本地目录后先写 .partial，回读核对 SHA-256，成功后改名为 .mojing。不要因为备份失败而删除旧副本。

## 5. 改代码从哪里开始

使用 Kotlin 2.0.21、Compose、Material 3、MVVM、Coroutines、Flow、Room 2.6.1、Preferences DataStore。包名 `cn.mojing`，versionCode 5，最低 API 29，目标及编译 API 35。下面的应用路径均相对 `app/src/main/java/cn/mojing/`。

| 文件 | 职责 |
| --- | --- |
| MainActivity.kt、Workspace.kt | 生命周期、双会话、打开和切页、联动、等待写入、导入导出及备份 |
| ui/Home.kt、Editor.kt、Linked.kt、LayerPanel.kt、TextReader.kt | 资料库、工具栏、双栏布局与拖放、图层面板、文字窗 |
| editor/SheetView.kt、Session.kt | MotionEvent、绘制与手势、相机、可见笔迹、按序写入和失败重试 |
| editor/InkTiles.kt、InkLasso.kt | 笔迹轮廓、RenderNode 缓存、套索选区和变换 |
| editor/PdfTiles.kt、ExcerptLayer.kt | 系统 PdfRenderer 按需分块、摘录预览 |
| data/Library.kt、Layers.kt、Relations.kt | Room 实体、DAO、迁移、编辑日志、图层、文档配对和摘录 |
| data/Files.kt、Archive.kt、DailyBackup.kt | 原件副本、偏好、归档、恢复及本地自动备份 |
| data/PdfExport.kt、PdfText.kt | PDFBox-Android 2.0.27.0 处理既有 PDF 的矢量导出和文字提取 |

独立模块 `core/src/main/kotlin/cn/mojing/core/` 中，Ink.kt 负责笔迹与编码，Space.kt 负责 Camera、Pose、空间索引，Lasso.kt 负责套索几何。

**数据安全约束**

1. Room v4，结构文件保存在 app/schemas。已有 v1→v2→v3 自动迁移和 v3→v4 手写迁移。禁止破坏性清库。归档 v3 兼容 v1、v2，笔迹编码 v1 使用大端序、双精度坐标、压感、时间和 CRC32。变更前补旧版读写和回滚测试。
2. PDF 坐标使用显示页面左上角为原点的页面点，画布使用世界坐标。保持双精度，最后才转换成局部绘制坐标。不可将屏幕像素存成文档坐标。
3. 笔迹和编辑记录同事务提交，撤销重做按文档、页和层隔离。保留失败重试和未保存状态提示。导出前等待写入完成，避免只读取屏幕缓存。数据库、文件和 PDF 重活放到后台。
4. 不覆盖原始 PDF，不在仓库放密钥、用户笔记和私人文档。升级前先备份。新环境生成的调试密钥通常不同，不能保证覆盖安装。不得用卸载或清数据的方式解决签名冲突。

## 6. 下一轮建议任务，尚未实现

建议下一小版 0.6.0 优先完成 **画布框选导出 PNG 与单页 PDF**。以下为实现建议，具体尺寸上限和导出选项在开发时确定。

1. 从 Editor.kt 给笔记和画布增加「框选导出」，双栏时只作用于目标画布。使用独立手势状态，避免和套索、PDF 摘录、书写冲突。支持反向拖动、取消、重选和系统返回，取消后不修改笔迹历史。
2. 在 SheetView.kt 用 Camera.world 将框选两角转成世界坐标，归一化为 Box。用相同区域生成预览、PNG 和 PDF。选区不随设备旋转或像素密度变化而漂移。
3. 新增导出实现，复用笔迹轮廓与页面映射逻辑。按世界区域、可见图层和绘制顺序分批读库，包含锁定但可见的层，排除隐藏、已撤销和已擦除内容。与边界相交的笔画要裁剪。明确纸张背景和摘录是否随图输出。仅输出框内信息，避免 PDF 暗含框外原文。
4. PNG 先计算像素及内存预算，超限时降采样或提示缩小范围。PDF 尽量保留矢量笔迹，摘录按输出精度从原件按需渲染。禁止用整张画布截图导出。
5. 用系统文件选择器另存，写入失败、空间不足、原件缺失与取消要有清晰反馈。先验证临时产物，保护源文件和资料库。
6. 测试负坐标与大坐标、缩放平移、反向拖动、图层遮挡、半透明荧光笔、跨边界长线、摘录、横竖屏、取消和大选区。用独立阅读器或 Poppler 渲染输出 PDF，与 PNG 比较关键定位点。确认文档与撤销栈不变。

## 7. 后续清单

- 第二阶段余项：PDF 连续滚动与双页模式、缩略图、目录和书签、原页选字与高亮、批注筛选、页面与边距管理。画布补图片、文字、组合与对齐、连接线、位置书签、命名区域、缩略地图、定位全部内容、对象双向链接。资料库补多选、封面、历史版本和可选加密保护。
- 第三阶段：像素与区域擦除、只擦荧光笔、双指撤销和三指重做、长按形状、直尺、预设笔、左右手模式、侧键映射、可停靠工具盘、草稿层、错题本、遮挡背诵、练习卷和计时。
- 第四阶段：小米真机兼容性、低延迟方案对比、长时功耗、内存与磁盘缓存优化、离线 OCR、手写及公式检索、局部放大、录音时间轴和知识图谱。高级功能不要阻塞基础可靠性修复。

## 8. 构建、回归与交付

已有工作区先执行 `git status -sb` 和 `git log -1 --oneline`。没有工程时克隆 main。使用 JDK 17、Android SDK Platform 35、Build Tools 35.0.0、AGP 8.8.2、Gradle 8.10.2。工程已带 Wrapper。首次构建需要下载依赖，应用运行离线。

```sh
git clone --single-branch --branch main https://github.com/youymim/Mojing.git
cd Mojing
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew :app:recoveryClasspath
python3 tools/check-process.py
python3 tools/check-export.py
```

- APK 产物在 `app/build/outputs/apk/debug/app-debug.apk`。独立导出检查需要 Poppler 和 Pillow。设备端命令与依赖见 [README](https://github.com/youymim/Mojing#工程构建)。只在隔离模拟器运行强停测试，先安装对应 app 和 androidTest 包。
- 已验证：从待发布源码在空目录构建成功。7 项 core、17 项应用主机测试全部通过。包括有 40 笔排队时退出及重开、备份回读故障、迁移、套索、图层、联动和归档。独立 JVM 被 SIGKILL 后，新 JVM 读回已提交数据并回滚未完成事务。Poppler 对 0°、90°、180°、270° 导出样本的检查通过。
- 已验证：Android 10 x86 模拟器安装成功。系统 PdfRenderer 对 1001 页样本中第 1、500、1001、2、999 页完成分块及摘录抽查。10 万笔测试仅覆盖空间索引。
- 尚未验证：真实 Android 强停和重启后的双栏恢复、完整设备端 PDF 导出与桌面冷启动、HyperOS 目录授权、手写笔拒掌、144 Hz、长时发热和内存、大型 PDF 快速翻页、10 万笔整机渲染。此前软件模拟器有系统图形崩溃和后台编译缓慢，不能据此判断小米真机表现。
- 发布前递增版本号和 versionCode，检查签名证书、权限、ZIP 完整性及实际下载链接。公开仓库不含签名私钥。0.5.0 证书摘要见验证记录。发布新版本时保留旧版链接，按实际结果更新 README、验证记录与本交接文档。
