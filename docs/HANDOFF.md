# 墨境｜开发交接与下一步

## 1.4.8 · 平板反馈

- 从 1.4.7 交接提交 `3de3f4d` 开始。Room 16、工程归档 17、InkCodec 6。保留旧版本读取与升级，禁止降级打开新数据或清库。队列恢复先清理已确认的删除，再重放笔迹。
- 操作入口见[对照表](1.4.8用户反馈.md)。Editor 和 WritingBar 分配工具，Workspace 切换并保存偏好。SheetView 与 Session 管手势和修订，TemplatePaper、Covers、TemplateExport 对齐页面显示、封面、导出。FormulaEditor 和 FormulaLayout 负责校对与受限语法排版。
- 先看[橡皮回归](橡皮回归.md)、[彻底删除](彻底删除.md)、[画笔调色](画笔调色.md)再调整输入或清理逻辑。重点续测焦点笔、旋转与分屏、密码 PDF 和中断恢复。所有者已审批签名，已发布 [原版签名测试版 1.4.8（33）](https://github.com/youymim/Mojing/releases/tag/v1.4.8)。签名源码 [2c525c7](https://github.com/youymim/Mojing/commit/2c525c7fa7c3fb1a975829c978e4cd2bd6fe859f)，与 1.4.7 对照通过。下次升级以本版 APK 为准，见[发布核验](验证记录.md#148-原版发布核验)。

## 1.4.7 · 原版签名测试版已发布

[下载 1.4.7 原版签名 APK](https://github.com/youymim/Mojing/releases/download/v1.4.7/Mojing-1.4.7.apk) · [备用直链](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-1.4.7.apk) · [源码 ZIP](https://github.com/youymim/Mojing/releases/download/v1.4.7/Mojing-1.4.7-src.zip) · [SHA-256](https://github.com/youymim/Mojing/releases/download/v1.4.7/SHA256SUMS)

应用提交 737d457，签名及标签 [v1.4.7](https://github.com/youymim/Mojing/releases/tag/v1.4.7) 对应 [51f6c73](https://github.com/youymim/Mojing/commit/51f6c73649b49012a97aa504c76fce79def66276)。首次构建测试失败，修复测试隔离和依赖下载后，[主机回归](https://github.com/youymim/Mojing/actions/runs/52336463550)、[本人审批与原版签名](https://github.com/youymim/Mojing/actions/runs/52336501955)、[发布前检查与草稿](https://github.com/youymim/Mojing/actions/runs/52414534147)均通过。公开文件已回读，详见[验证记录](验证记录.md#原版签名测试版发布核验)。

- 下一次从 main 继续，版本码至少 33。交付脚本已固定 [1.4.7 下载提交](https://github.com/youymim/Mojing/commit/e1f67f04bcf2d0dcc5b7fc640639140f212a8fca) 和 APK 摘要。保留历史安装包、发布和标签。仓库同级 Mojing-apk 保留 17 份本地调试 APK，另存原版签名 APK、源码 ZIP 和校验清单。调试包不能用于原版升级。
- 原版 0.8.0（8）和 0.14.0（15）到 1.4.7（32）的静态预检通过。平板原版仍为 0.8.0，隔离版最高测到 1.4.6。用户在隔离版确认悬停打开快捷盘并切换橡皮。未在用户原版上验证升级或迁移。
- [已知限制和暂缓验收](ROADMAP_STATUS.md)按使用反馈跟进。原版签名仍由所有者本人审批。以下保留各版当时的交接记录。

## 1.4.6 本地交接

由 d5d526a 继续密集画布预读。十万笔复测平移缩放等待中位数下降，外部 PSS 峰值相对 1.4.5 有回升，数据见[性能基线](性能基线.md)。本轮只更新隔离 testOnly 测试目标，未覆盖原版。用户实笔确认悬停圆环、快捷盘及切换橡皮生效。保留[持续清单](ROADMAP_STATUS.md)里的实体笔身手势、录音、长测、低空间、外部撤权、历史系统、原版升级和签名发布。统一推送后在构建等待时暂停，原版签名由所有者审批。

## 1.4.5 本地交接

基于 dbaced0，在焦点笔 Pro 六步检测后为支持悬停的平板增加可选入口。原有键位映射和旧配置不变，原版不覆盖。后续在隔离画布实笔复核「常用笔与工具设置 → 操作习惯 → 悬停唤出快捷盘」，尤其是微动、靠边书写、左右窗格、掌触与窗口切换。厂商手势、真实录音、低空间、设备覆盖、原版升级与发布仍需独立验证。每版保留本地提交、完整 APK 与清单，功能完成后再统一推送，构建等待阶段暂停。

## 1.4.4 本地交接

由 6b9097a 继续。焦点笔 Pro 六步检测已在隔离安装完成。7S Pro 上悬停和压感可用，本轮没有标准笔键或 MotionEvent 按钮位，用户也未观察到震动或系统提示。详见[检测结果](checks/1.4.4/focus.txt)。保留厂商手势专项，优先验证本机可用的可选悬停快捷盘。原版和测试环境继续隔离。待全部功能完成后统一推送，进入构建等待即暂停。

## 1.4.3 本地交接

从 f6fd79a 延续历版复核，保留 Room v15 和归档 v16。十万笔 90 秒采样峰值降低，等待中位数升高，见[性能基线](性能基线.md)。后续用空白测试窗口辨别焦点笔 Pro 实际上报的手势与按键，验证双栏、按住擦除、松开、失焦与取消。保留录音、存储压力和原版升级等现场项目。完整 APK 按版本归档，功能完成前不推送，统一推送后在构建等待阶段暂停。

## 1.4.2 本地交接

基于 ec40f4f，继续 1.4.0 第六节复核。Room v15 与归档 v16 未变。优先核对[实测记录](验证记录.md)与[性能基线](性能基线.md)。隔离临时包只作测试，原版 cn.mojing 仍保持 0.8.0。禁止将测试包发往下载分支。已完成十万笔优化前一小时长测、优化后 90 秒对照及千页强停重开。保留优化后内存增长和新一小时长测待验项，实笔与焦点笔 Pro 手势待用户方便后再做。统一推送后进入构建等待阶段即暂停。

## 1.4.1 本地交接

从 5e16641 继续，Room v15、归档 v16 和 InkCodec 保持原格式。首次索引使用新完成标记。新待写文件使用 MJ-STROKE-2，仍可读第一版。保留 0.15.0 起各版本地提交和同级 Mojing-apk 下的完整调试包。先读[验证记录](验证记录.md)，再按[验收场景](验收场景.md)用隔离空白设备复核。

未完成真机及升级验收。不要在有私人资料的设备运行仪器测试。全部功能完成后统一推送 main，开始等远端构建时暂停。收到所有者继续指示后再核对构建和原版签名工作流，由所有者本人审批。通过证书、版本、升级和下载核对后保留旧包并发布。

## 1.4.0 本地交接

这是路线内最后一个编号，仍处于复核。优先阅读[录音与图谱](录音与图谱.md)和[兼容矩阵](兼容矩阵.md)。Room v15 沿用学习记录表，归档 v16 映射音频、笔迹、错题、公式和关系。未接设备，未申请签名，保留原始下载。

## 1.3.0 本地交接

从错题本进入组卷，从学习面板进入放大书写和计时。Room 与归档保持 v15。新配置和最近 1000 条计时记录在本机 DataStore，跨设备恢复不包含这些偏好。题图确认仅存在于当前窗口，换题、重抽或重开后需重核。

## 1.2.0 本地交接

先看[模型记录](离线识别.md)。Room/归档升级至 v15。识别引擎按任务持有，校对随普通库归档，恢复后重新索引匹配来源。私密区、受保护原件和学习作答不进入识别。应用不申请网络权限。

## 1.1.0 本地交接

Room 与工程升至 v14。StudyItem 以来源文档与稳定页号保存，草稿与遮挡存独立矢量记录，问题和独立作答按 parent 关联。恢复时先映射题目再映射作答，失败回滚。StudyLayer 和 StudyPanel 负责学习工具。下版索引不得读取加密目录或把学习遮挡当作答案隔离。

## 1.0.0 本地交接

从[兼容矩阵](兼容矩阵.md)复核候选版。Mojing Original 仍由所有者本人审批。草稿流程只接收同一 main 提交的成功签名运行。高级学习功能延续候选版，保留设备阻断项。

## 0.19.0 本地交接

先看[性能基线](性能基线.md)。Space 的查询用交集左上角决定唯一归属格。保持图层顺序和超大查询回退。用户采样统计仅在内存中，应用离开前台后不强制高刷。下一版需对照 0.18.0 与 0.19.0 复测。

## 0.18.0 本地交接

承接 d61d165。Room 和普通归档仍为 13。Versions 写入本机快照，RollingBackup 在系统自选目录内轮换独立全量与单级增量，SealedFiles 和 PrivateFolder 管理独立口令包及本机密钥。Recovery 的 PreserveDatabase 阻止默认损坏清理，StrokeJournal 仅持久化已完成的新笔迹。严禁要求用户提供真实口令、密钥或个人资料测试。请用合成资料和独立设备覆盖密钥失效、熄屏及系统文件提供方故障。

## 0.17.0 本地交接

纸本为独立文档，内部走 PDF 编辑路径。Document.template 非空表示纸本底纸在原件里的索引，cover 是逻辑页 ID。PagePlan.insert 按模板添加干净页，复制才复制可见笔迹。Notebooks 写入新原件，Covers 为资料库和页栏生成内容图，LibraryBatch 按文档提交，Archive.saveSelected 递归包含相连组件。Room 与归档同步为 13，旧文件新增列为空。上一本地版本 0.16.0 的提交为 242b561。

## 0.16.0 本地交接

顶部星标进入 ToolPanel。ToolKit 在 PreferencesStore 的 editor_tools 中编码，包含有序预设、收藏、工具组、按键映射和不同窗口的停靠位置。仅本机生效。Editor 与 QuickTools 呈现工具，Workspace 负责切换，SheetView 处理落笔时的动作与压感。笔触仍使用 InkCodec v5。本地上一里程碑为 0.15.0（083c3ea），不要推送中间版本。

## 0.15.0 本地交接

已发布的升级基线继续用 0.14.0（15）。本地各里程碑各保留一次提交和独立完整 APK。全部功能完成后再统一推送并申请 Mojing Original 签名，审批由所有者本人操作。不要用开发包覆盖已发布应用。

阅读入口为 Editor、PageManager 和 PdfNavigation。PagePlan、PageStore、PaperTransform、Session、SheetView、PdfTiles 使用稳定页编号。Document.pages 包括移除记录，用户页码请用 plan.position 和 plan.order。点选与批注使用原页坐标，扩边可出现负数。PdfAccess 只在会话中持有密码，PdfExport 与 StandardAnnotations 负责另存。Room 12 与归档 12 保留旧版兼容。回归见[验证记录](验证记录.md)和[持续清单](ROADMAP_STATUS.md)。

## 0.14.0 发布交接

本批两个实现提交，一次推送。0.13.0 源码为 `05fbae6`，0.14.0 含其全部功能。Room 按 9 → 10 → 11 依次自动迁移，笔迹编码仍为 v5。导入归档按文档和类型分配新身份。结构见 [设计与实施](设计与实施.md)，分享范围见 [联动与备份](联动与备份.md)。

原版签名、下载回读与 0.12.0 → 0.14.0 覆盖安装见[验证记录](验证记录.md#互链版发布核验)。代码入口为 Boards、BoardPanel、Network、NetworkPanel、GraphHistory 和 Diagram。编辑器底栏横向滚动可见。

## 0.12.0 混合编辑交接

- 对象模型见 core 的 Card、Ink、Lasso、Space。编辑入口为 ui/Editor、TextPanels 和 Workspace，输入与绘制在 SheetView、InkLasso、InkTiles、CardCache。PDF 原页文字批注仍按原页坐标编辑。
- 数据路径见 data/Library、Relations、Cards、Selection 和 Archive。不要删除旧 schema 或单独清理 pictures。后续覆盖升级使用 0.14.0 原版对照。见[实现说明](设计与实施.md#混合对象与历史)、[回归](验证记录.md#混合编辑回归)和[持续清单](ROADMAP_STATUS.md)。
- 继续核对小米平板大图与笔迹同屏的内存、双栏拖动、对齐、复杂文字换行、图层锁定和来源跳转。各历史版本未结项保留。

**仅维护原版 cn.mojing。0.14.0 增加画布导航、命名区域、对象互链、连接线和思维导图，[持续清单](ROADMAP_STATUS.md)列出验证边界，升级对照最近一次已签名的原版。** 笔记、画布及双栏画布已支持框选导出 PNG 和单页 PDF。请优先用小米平板核对实机保存、旋转和大选区。未完成项见第 7 节。

[下载原版 0.14.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.14.0.apk) · [0.14.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/fbddc604959049fe18cfb6e07c341dada9c59347.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.14.0)

[历史原版 0.12.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.12.0.apk) · [0.12.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/e6b3372034f7e4bb9a710b821a45539a5b3039ea.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.12.0)

[历史原版 0.11.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.11.0.apk) · [0.11.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/df8524bb1043cbae7a3062fdbccda7b28602f3d8.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.11.0)

[历史原版 0.10.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.10.0.apk) · [0.10.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/4b4ff4ff921b1dc0028e4d5c64e8bf2b94c09b19.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.10.0)

[历史原版 0.9.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.9.0.apk) · [0.9.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/53b5214f82b48b74418069dcc9fc5c6c213f7e45.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.9.0)

[历史原版 0.8.1 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.1.apk) · [0.8.1 完整源码 ZIP](https://github.com/youymim/Mojing/archive/0e2f08e6fcb47e613c74935ad0a7a23b03cb8187.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.8.1)

[工作流 50326095526](https://github.com/youymim/Mojing/actions/runs/50326095526) 对应历史原版 0.8.0（8）。原版 7 → 8 在隔离 Android 10 模拟器覆盖安装成功，Room v5 → v6 的合成画布样本保持一致。独立调试模拟器通过双栏强停重开。见[原始证据和复现步骤](验证记录.md#原版覆盖安装复测)。真机升级、系统重启和性能仍须单独复验。

**[0.14.0 原版测试版](https://github.com/youymim/Mojing/releases/tag/v0.14.0)（15）已发布**。签名源码 [fbddc60](https://github.com/youymim/Mojing/commit/fbddc604959049fe18cfb6e07c341dada9c59347)，Room v11、归档 v11、InkCodec v5。见[签名和升级核验](验证记录.md#互链版发布核验)。本版已包含 0.13.0 画布里程碑，未单独发布 0.13.0 安装包。0.14.0 仍为原版升级基线。保留各版未结项。

- 滚动路径依次检查 SheetView.layoutPages、Session.requestPdf 和 PdfTiles.plan。保留页内锚点和矢量数据，勿按固定纸张尺寸优化。重测时同时记录重载次数、帧耗时、峰值内存和实际手势表现。
- Room 与归档变更见第 5 节。开发版的 debug 签名不兼容已发布原版。不得为安装调试包而卸载原版或清库。

## 1. 给新对话的起始指令

> 继续开发 https://github.com/youymim/Mojing ，先读 main 的 [docs/START_HERE.md](START_HERE.md)，按需查阅本文。无需重述需求或回看旧对话。

## 2. 获取项目

| 用途 | 入口 |
| --- | --- |
| 日常开发 | [GitHub 主分支](https://github.com/youymim/Mojing/tree/main) · [最新完整工程 ZIP](https://github.com/youymim/Mojing/archive/refs/heads/main.zip) |
| 复现已发布版本 | [v0.14.0 发布页](https://github.com/youymim/Mojing/releases/tag/v0.14.0) · [固定版本源码](https://github.com/youymim/Mojing/archive/fbddc604959049fe18cfb6e07c341dada9c59347.zip) |
| 历史预览版 | [0.6.0 并装调试签名 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.6.0-preview.apk) · [SHA-256](https://github.com/youymim/Mojing/blob/downloads/SHA256SUMS) |
| 使用与设计 | [操作指南](https://github.com/youymim/Mojing/blob/main/docs/联动与备份.md) · [需求、架构、存储与阶段设计](https://github.com/youymim/Mojing/blob/main/docs/设计与实施.md) |
| 质量基线 | [实际验证记录](https://github.com/youymim/Mojing/blob/main/docs/验证记录.md) · [可重复验收场景](https://github.com/youymim/Mojing/blob/main/docs/验收场景.md) |

以 `v0.14.0` 标签复现发布源码。main 保存工程，downloads 是独立的二进制分支，不要合并到 main。[0.5.0 安装包](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.5.0-debug.apk) 仍可下载。两个版本的证书不同，历史预览版 `cn.mojing.preview` 与 `cn.mojing` 数据隔离。使用「备份资料库」和「恢复备份或导入工程」转移副本。禁止为解决签名冲突卸载或清空原应用。

## 3. 产品约束

- 只做 Android 平板。主要目标为小米平板 7S Pro 12.5、澎湃 OS、3∶2 屏幕和手写笔。兼顾横竖屏、系统分屏、小窗和外接键盘。
- 离线学习、阅读教材、论文批注、数学推导、错题整理。无需账户、云同步、广告、订阅、社交、在线 AI 或联网权限。禁止用 WebView 承载书写，禁止整张巨型位图模拟画布。
- 原创简体中文界面，优先内容面积和少步骤操作。低饱和蓝色、浅色默认，提供深色和米黄主题。保留专注模式、可调分栏和独立视口。
- 采用 Android 官方笔输入和系统报告的侧键。小米专有接口需先核实。144 Hz 是设备允许时的目标，不能当作已测结果。

## 4. 已完成及当前边界

| 模块 | 已有能力 | 需要留意 |
| --- | --- | --- |
| 资料库 | 多级文件夹、标签、搜索、最近打开、收藏、置顶、回收站、列表和网格 | 笔记和画布共用自由画布，尚无多页纸本 |
| 笔迹 | 四种动态笔触、预览、历史采样、整笔与局部擦除、矩形与自由区域、轻点撤销重做、键盘快捷键 | 默认笔写、单指平移、双指缩放，可开启手指书写。真实拒掌和延迟待测 |
| 画布 | 双精度世界坐标、空间分桶、按视口加载、分块绘制、五种纸张，矩形选区导出 PNG 和单页 PDF；图层显示、锁定、复制、调序；套索移动、复制粘贴、旋转、缩放、删除 | 图层最多 32 层。套索和框选跨可编辑层，最多 12,000 项、100 万点和 32 MiB 编码内容 |
| PDF | 本地 PDF（加密文件只读），单页与双页、双方向连续与滑动分页、缩略图、页面书签、跳页、缩放、记忆位置、目录、原页和文字窗选字、逐处搜索、文字标记与批注筛选、手写批注、临时隐藏、另存矢量批注 PDF | 原文件与笔迹分离。支持合并和标准可编辑批注导出。扫描件尚无 OCR，签名或加密文档不支持合并批注 |
| 联动 | 独立 PDF、独立画布、双栏模式；横屏左右、竖屏上下，可交换、拖动分隔条、单侧全屏；多对多关联、框选图片与文字拖放、改写、双向定位和高亮 | 摘录来自原件，保留页号与页面坐标。摘录可与笔迹组合移动 |
| 保存 | 抬笔排队增量写入、操作历史、事务、重开恢复、工程及全库导出、校验与副本恢复 | 未提交内容可能因强杀丢失。每日自动备份默认关闭，开启后每天首次返回资料库时执行，可立即备份。全量、未加密、无自动轮换 |

0.5.0 主要修复界面释放时写入队列可能被取消的问题，增加退出保存、跨进程回滚和自动备份验证。自动备份经用户选择本地目录后先写 .partial，回读核对 SHA-256，成功后改名为 .mojing。不要因为备份失败而删除旧副本。

## 5. 改代码从哪里开始

使用 Kotlin 2.0.21、Compose、Material 3、MVVM、Coroutines、Flow、Room 2.6.1、Preferences DataStore。唯一包名 `cn.mojing`，versionCode 10，最低 API 29，目标及编译 API 35。下面的应用路径均相对 `app/src/main/java/cn/mojing/`。

| 文件 | 职责 |
| --- | --- |
| MainActivity.kt、Workspace.kt | 生命周期、双会话、打开和切页、联动、等待写入、导入导出及备份 |
| ui/Home.kt、Editor.kt、Linked.kt、LayerPanel.kt、TextReader.kt | 资料库、工具栏、双栏布局与拖放、图层面板、文字窗 |
| editor/SheetView.kt、Session.kt | MotionEvent、绘制与手势、相机、可见笔迹、按序写入和失败重试 |
| editor/InkTiles.kt、InkLasso.kt | 笔迹轮廓、RenderNode 缓存、套索选区和变换 |
| editor/PdfTiles.kt、ExcerptLayer.kt | 系统 PdfRenderer 按需分块、摘录预览 |
| data/Library.kt、Layers.kt、Relations.kt | Room 实体、DAO、迁移、编辑日志、图层、文档配对和摘录 |
| ui/PdfNavigation.kt、core/Pages.kt | 缩略图、PDF 书签、按源页编号定位的稀疏布局和裁切旋转坐标 |
| ui/BookmarkPanel.kt、editor/Session.kt、editor/SheetView.kt | 按文档保存书签，通过当前画布恢复中心和缩放 |
| data/Files.kt、Archive.kt、DailyBackup.kt | 原件副本、偏好、归档、恢复及本地自动备份 |
| data/BoardExport.kt、ClippedInk.kt | 选区尺寸预算、纸张与摘录、笔迹分批读取、跨边界轮廓裁剪、临时文件检查 |
| core/Nib.kt、editor/InkTiles.kt、ui/PenPreview.kt | 动态笔宽与平滑、墨迹轮廓、调笔预览 |
| editor/VectorEraser.kt、FingerTaps.kt、SheetView.kt | 局部矢量差集、手势跟踪、输入优先级和范围预览 |
| data/Library.kt、editor/Session.kt | 切割前后 ID 配对、同一事务维护可见性和顺序、按页刷新分块 |
| core/TextPage.kt、data/PdfOutline.kt | 字形分栏与阅读顺序、四边形、目录树与内部目的地 |
| editor/TextSelection.kt、ui/TextPanels.kt | 长按、手柄、命中、标记增改与筛选 |
| data/TextClip.kt、editor/ExcerptLayer.kt | 固定排版宽度、原文多边形快照、画布显示与导出 |
| data/PdfExport.kt、PdfText.kt | PDFBox-Android 2.0.27.0 处理既有 PDF 的矢量导出和文字提取 |

独立模块 `core/src/main/kotlin/cn/mojing/core/` 中，Ink.kt 负责笔迹与编码，Space.kt 负责 Camera、Pose、空间索引，Lasso.kt 负责套索几何。

**数据安全约束**

图形由 core/Figure、ShapeFit、Guides 和 editor/ShapeTool、SheetView 实现。InkCodec v4 固定 86 字节，头部类型按 ShapeKind 顺序解释，请只在枚举末尾追加。UUID、中心、半长宽、弧度与三角形顶点比例还原控制点，Stroke.bounds 为含笔宽的索引边界。图形版本沿用 strokes 表，无 Room 列变更。Session.commitFigure 和 Catalog.recordFigure 将手绘与替换写入同一事务，cut 配对保持层序。套索变换保留对象 UUID，粘贴和复制图层生成新 UUID，Archive v8 在每份文档内跨历史版本一致重映射。后续混合编辑需区分对象、笔迹版本、图层和文档 ID。

InkCodec v3 保留原始采样和动态笔宽标志，切割后还记录可见轮廓，按奇偶规则一次填充，避免半透明交叠加深。cut 为真时，ids 与 priorIds 前段逐一对应，后段为同次完全移除的对象。旧笔迹保留供撤销，记录和回放在单一事务中交换配对对象的 rowid，保持原有绘制顺序。纯删除沿用 draw=false。工程恢复必须同时重映射两组 ID。不要复用隐藏笔迹渲染或导出。

PDF 文字标记以 InkCodec v2 存入 strokes，每行四个角，样式按高亮、下划线、删除线依次编码。避免调整枚举顺序。只在 PDF 中使用。列表取固定头的版本、样式与 RGB，不解码全书笔迹。改色使用 recordPdf 的 priorIds 事务。文字摘录仍以 Excerpt.id 标识对象，归档恢复分配新 ID，另外重映射来源和画布。

1. Room v12，11→12 增加 pdf_pages 表，结构文件保存在 app/schemas。已有 v1→v2→v3 自动迁移、v3→v4 手写迁移及 v4→v5→v6→v7→v8 自动迁移。v8→v9 用 mixedMigration 把两种摘录转换为对象，增加对象标识、分组、层内顺序、锁定与跨层历史批次。v8 给 edits 增加 cut，旧记录默认为 false。v7 给 excerpts 增加可空 original、content、coordinates、textHeight。旧图片摘录四列均为空。禁止破坏性清库。归档 v12 兼容 v1 至 v11，笔迹编码 v1 使用大端序、双精度坐标、压感、时间和 CRC32。变更前补旧版读写和回滚测试。
2. PDF 坐标使用显示页面左上角为原点的页面点，画布使用世界坐标。保持双精度，最后才转换成局部绘制坐标。不可将屏幕像素存成文档坐标。
3. 笔迹和编辑记录同事务提交，画布撤销按文档和层隔离，同一批次的跨层操作一起撤销。PDF 按文档的 seq 顺序撤销，跨页片段共用一个 Edit，引用的每个 InkRow 保留原页。保留失败重试和未保存状态提示。导出前等待写入完成，避免只读取屏幕缓存。数据库、文件和 PDF 重活放到后台。
4. 不覆盖原始 PDF，不在仓库放密钥、用户笔记和私人文档。升级前先备份。新环境生成的调试密钥通常不同，不能保证覆盖安装。不得用卸载或清数据的方式解决签名冲突。

## 6. 已交付的画布框选导出

1. Editor 底栏进入独立模式。Workspace.Selection 持有画布 ID 与世界坐标 Box，SheetView 将任意方向拖动的两角用 Camera.world 转换后归一化。双栏冻结 PDF 输入。系统返回和取消不会修改笔迹。配置变化保留已完成的选区，进程被杀后不会保留临时选区。
2. 系统选择保存位置后等待写入队列排空，按图层顺序、可见性、相交范围和 zIndex、rowid 每批读取 16 项。纸张置于底部，摘录也按对象顺序绘制，隐藏、撤销、擦除内容不导出。锁定且可见的层正常导出。
3. 只为选区分配 ARGB 位图，最长边 4096 像素、最多 800 万像素，位图字节数上限为堆上限的 1/8。图片摘录从 PDF 原件按选区采样，不写入来源栏和文字层。PDF 以 144 dpi 放置背景，笔迹为矢量。跨边界笔迹按轮廓分片裁剪，圆形采样点在跨界笔迹中用 32 边形近似。
4. 临时文件生成后检查 PNG 尺寸、类型与结束标记，或重读 PDF 的页数、页面尺寸与内容流。随后写入目标。外部提供方写入中断仍可能留下不完整副本。实机需核对 HyperOS 文件选择器、进程回收及高密度画布。

## 7. 后续清单

- 第二阶段余项包括双页、页面与边距管理的真机复核。继续验证大画布地图、区域、互链和导图在真机上的表现。资料库补多选、封面、历史版本和可选加密保护。
- 第三阶段：像素与区域擦除、只擦荧光笔、双指撤销和三指重做、长按形状、直尺、预设笔、左右手模式、侧键映射、可停靠工具盘、草稿层、错题本、遮挡背诵、练习卷和计时。
- 第四阶段：小米真机兼容性、低延迟方案对比、长时功耗、内存与磁盘缓存优化、离线 OCR、手写及公式检索、局部放大、录音时间轴和知识图谱。高级功能不要阻塞基础可靠性修复。

## 8. 构建、回归与交付

当前验证见[验证记录](验证记录.md)。下列 7 + 23 项是 0.7.0 历史基线。发版必须同时构建 release 和 androidTest，签名前复核 main、指定审批人和版本号，保留此前 APK。

已有工作区先执行 `git status -sb` 和 `git log -1 --oneline`。没有工程时克隆 main。使用 JDK 17、Android SDK Platform 35、Build Tools 35.0.0、AGP 8.8.2、Gradle 8.10.2。工程已带 Wrapper。首次构建需要下载依赖，应用运行离线。

```sh
git clone --single-branch --branch main https://github.com/youymim/Mojing.git
cd Mojing
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease
./gradlew :app:recoveryClasspath
python3 tools/check-process.py
python3 tools/check-export.py
```

- APK 产物在 `app/build/outputs/apk/debug/app-debug.apk`。独立导出检查需要 Poppler 和 Pillow。设备端命令与依赖见 [README](https://github.com/youymim/Mojing#工程构建)。只在隔离模拟器运行强停测试，先安装对应 app 和 androidTest 包。
- 已验证：7 项 core、23 项应用主机测试通过。增加反向选区与取消、跨界笔迹、可见层绘制、摘录坐标、内存预算、缺失原件和写入错误验证。包括有 40 笔排队时退出及重开、备份回读故障、迁移、套索、图层、联动和归档。独立 JVM 被 SIGKILL 后，新 JVM 读回已提交数据并回滚未完成事务。Poppler 对 0°、90°、180°、270° 导出样本以及画布 PNG / PDF 对照检查通过。
- 已验证：Android 10 x86 模拟器安装成功。系统 PdfRenderer 对 1001 页样本中第 1、500、1001、2、999 页完成分块及摘录抽查。10 万笔测试仅覆盖空间索引。
- 尚未验证：HyperOS 真机强停和系统重启后的双栏恢复、完整设备端 PDF 导出与桌面冷启动、HyperOS 目录授权、手写笔拒掌、144 Hz、长时发热和内存、大型 PDF 快速翻页、10 万笔整机渲染。此前软件模拟器有系统图形崩溃和后台编译缓慢，不能据此判断小米真机表现。
- 发布前递增版本号和 versionCode，检查签名证书、权限、ZIP 完整性及实际下载链接。公开仓库不含签名私钥。两个版本的证书摘要见验证记录。发布新版本时保留旧版链接，按实际结果更新 README、验证记录与本交接文档。
