# 墨境持续清单

## 1.4.1 · 历版复核增量

以下更新与原版本条目一起阅读，原有现场及未结项保留。

| 来源 | 本轮证据 | 待验 |
|---|---|---|
| 0.8 至 0.17、1.0 至 1.1、1.3 | 复跑阅读、导出、纸本、可编辑文档、学习记录、练习卷与旧归档用例。0.14 引用检索改为分页 | 双栏反复滚动长帧、真笔按键与掌触、锁屏、跨设备与原版升级 |
| 0.18.0-04、05 | RecoverySuiteTest 补测旧日志、擦除、替换、重复恢复和缺失依赖。录音标记随笔迹事务保存 | 物理断电、低空间、设备密钥和目录撤权 |
| 0.19.0-02 | RendererComparisonTest 独立构建，可选三路径同一合成轨迹 | 实机回调、可见帧、预测纠偏、端到端延迟和长写耗电 |
| 1.2.0-01、02、04 | RecognitionTest 混排字框遮挡、倾斜反算与卡片映射。增加系统 PdfRenderer 加 JNI 设备测试 | 系统渲染与模型联测、手写召回、论文多栏和冷启动 |
| 1.4.0-01、02 | StudyTest 验证分段边界和续录切除越界标记。回放沿笔迹轮廓绘制，可点线段定位 | 麦克风、来电、长时漂移与触控 |
| 1.4.0-03、04 | RecognitionTest 验证分式、矩阵分区和缺格拒绝。NetworkTest 验证跨批搜索、重复引用和回收站 | 分区测试注入识别结果，实际数学字形、复杂手写和大型图谱设备体验待测 |
| 1.4.0-05 | [主机记录](验证记录.md)与[实机步骤](验收场景.md) | 未完成整体验收，未推送或签名 |

**[0.14.0 原版测试版](https://github.com/youymim/Mojing/releases/tag/v0.14.0)（15）已发布**。签名源码 [fbddc60](https://github.com/youymim/Mojing/commit/fbddc604959049fe18cfb6e07c341dada9c59347)，Room v11、归档 v11、InkCodec v5。见[签名和升级核验](验证记录.md#互链版发布核验)。本版已包含 0.13.0 画布里程碑，未单独发布 0.13.0 安装包。0.14.0 继续作为原版升级基线。后续各版本在本地开发，每版一次本地提交并保留独立完整 APK。全部功能完成后再统一推送，原版签名仅由所有者审批。保留各版未结项。

本页按版本保留未结项。状态按「已验证」「已实现待验证」「部分实现」「未实现」登记。已验证仅指证据列写明的环境与断言。所有设备上的使用体验均需另验，构建成功不能关闭设备验收项。

## 后续功能索引

按首次安排的版本追踪每条任务的新增范围，不将已有基础能力重复记为新功能。开发时按子项添加入口、测试证据及遗留项。验收失败或无设备须保留记录。版本先后以 [项目状态](PROJECT_STATUS.md) 和实际发布为准。

| 版本 | 目标与验收 | 当前状态 |
|---|---|---|
| [0.9.0](prompts/0.9.0.md) | 原页选字、检索与文字批注 | 原版测试版已发布，验收边界见下表 |
| [0.10.0](prompts/0.10.0.md) | 专业笔触、橡皮擦与多指手势 | 原版测试版已发布，按下表分项验收 |
| [0.11.0](prompts/0.11.0.md) | 智能形状与直尺 | 原版测试版已发布，按下表分项验收 |
| [0.12.0](prompts/0.12.0.md) | 图片、文本、便签与混合编辑 | 原版测试版已发布，按下表分项验收 |
| [0.13.0](prompts/0.13.0.md) | 画布全局导航和命名区域 | 里程碑，已随 0.14.0 发布 |
| [0.14.0](prompts/0.14.0.md) | 双向链接、连接线与思维导图 | 原版测试版已发布，实机验收待办 |
| [0.15.0](prompts/0.15.0.md) | 双页阅读、页面管理及专业 PDF 导出 | 本地开发版，验证范围见下表 |
| [0.16.0](prompts/0.16.0.md) | 工具栏、预设笔和操作习惯 | 本地开发版，验证范围见下表 |
| [0.17.0](prompts/0.17.0.md) | 资料库、批处理和多页笔记 | 本地开发版，验证范围见下表 |
| [0.18.0](prompts/0.18.0.md) | 版本历史、加密、备份与故障恢复 | 本地开发版，验证范围见下表 |
| [0.19.0](prompts/0.19.0.md) | 小米平板书写性能与资源管理 | 本地开发版，验证范围见下表 |
| [1.0.0](prompts/1.0.0.md) | 核心版验收、兼容性与正式交付 | 本地开发版，验证范围见下表 |
| [1.1.0](prompts/1.1.0.md) | 草稿层、错题本与遮挡背诵 | 本地开发版，验证范围见下表 |
| [1.2.0](prompts/1.2.0.md) | 离线 OCR、扫描件和手写检索 | 本地开发版，验证范围见下表 |
| [1.3.0](prompts/1.3.0.md) | 练习卷、学习计时和局部放大书写 | 本地开发版，验证范围见下表 |
| [1.4.0](prompts/1.4.0.md) | 录音回放、公式识别、知识图谱与总验收 | 本地开发版，验证范围见下表 |

## 1.4.0 · 录音回放、公式识别、知识图谱与总验收

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 1.4.0-01 | 学习 → 录音回放，Voice、AudioPanel、MainActivity | 已实现待验证。主动请求麦克风，录制时显示常驻状态，暂停续录、改名、删除、本机播放，退后台或丢失焦点停止。麦克风、来电、权限撤销、低空间和长录待实测。 |
| 1.4.0-02 | 回放 → 点笔迹、拖时间轴、仅笔迹，Session、StudyAccess、Voice | 部分实现。StudyTest 用合成 PCM 分段验证暂停前后偏移、标记、独立恢复、删除和回滚。按落笔完成时记录，回放当前可见且保留稳定标识的对象。旧笔迹和切割后新对象没有推断时间。实机漂移、破坏性编辑跨段对应待验。 |
| 1.4.0-03 | 学习 → 框选公式 / 本地公式，题图 → 提取公式，LocalOcr、MathText | 部分实现。使用随包中英文模型与校对手写样例，按符号位置给出单行公式建议。可编辑、复制 LaTeX、保存、搜索和回跳。复杂二维分式、矩阵和连笔识别仍受限。 |
| 1.4.0-04 | 对象互链 → 全库图谱，NetworkPanel、Network、GraphHistory | 部分实现。全库引用按批布局，缩放、平移、节点展开、编辑、跳转、回退和替换缺失端点。StudyTest 覆盖跨类型互引和回收站隔离。五万边用例仅测分页。搜索需解析匹配范围，超大图交互与实机内存待验。 |
| 1.4.0-05 | 历史总验收，tools/check-matrix.py、兼容矩阵 | 部分实现。按第六节回查并关联实际运行套件。最早 0.7 和 0.8.1 基线、旧归档及历史设备缺口继续保留。禁止依据主机构建判定全部交付。 |

## 1.3.0 · 练习卷、学习计时和局部放大书写

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 1.3.0-01 | 错题本 → 组卷、解析与计时，Practice、Planner | 已实现待验证。PracticeTest 覆盖去重、顺序、历史、重放种子。配置保留最近一份，重新打开需重核题图。实机文件选择器待验。 |
| 1.3.0-02 | 预览卷或解析 → 导出 PDF，Worksheet | 部分实现。纯题干须人工确认，配图强制重新裁选，拒绝整图、空选区和疑似含答案的题名。每页只写新栅格。check-practice.py 独立检查题图和答案色块。无法自动理解图中语义，复杂公式和中文印刷效果待验。 |
| 1.3.0-03 | 学习或错题 → 学习计时，Planner | 已实现待验证。PracticeTest 验证单调时间、跨进程读回、重启保守暂停。计时记录在本机，锁屏实测待做。 |
| 1.3.0-04 | 学习 → 放大书写，SheetView、WritingLens | 已实现待验证。独立倍率 2 至 8 倍，拖动标题和源框，复用笔迹与撤销栈。双栏、窄窗和真笔精度待测。 |
| 1.3.0-05 | PracticeTest、GestureTest、tools/check-practice.py | 部分实现。主机测试及独立 PDF 审计见验证记录。锁屏、分栏调整、重开与旋转组合待实机。 |

## 1.2.0 · 离线 OCR、扫描件和手写检索

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 1.2.0-01 | 顶栏「离线识别」、TextReader、TextSelection、LocalOcr、IndexWorker | 已验证主机印刷体小样本。1.2.0 仅在无文字时栅格化。1.4.1 新增混排页遮挡原生字框后补识别。飞行模式原生库加载、旋转扫描件准确度与提取偏差待验。 |
| 1.2.0-02 | 主题与备份菜单内的离线识别与全文搜索、IndexDialog、penTrace | 部分实现。可检索 PDF、图片、文本框与手写分组并定位。先匹配本机同文档已校对的笔迹序列，未命中再用印刷模型识别渲染结果。没有通用手写语言模型，复杂连笔和中文手写效果待验。 |
| 1.2.0-03 | TextBlock、InvalidateText、Workspace.recognize、归档 v15 | 按页提交进度，暂停在页间生效。取消后可跳过已完成页。普通笔迹变化使页内衍生索引失效。回收站不显示，删除索引会删除校对。私密区不参与索引，普通库原件仍可见。超大扫描论文长时资源占用和真机待验。 |

## 1.1.0 · 草稿层、错题本与遮挡背诵

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 1.1.0-01 | 编辑器学习菜单、StudyLayer、Catalog.promote、Session.history | 已验证数据层。StudyTest 检查草稿与正式笔迹隔离、冲突回滚和转正后整批撤销。进程中断仅保证已提交草稿。真实抬笔即强停与双栏切换待验。 |
| 1.1.0-02 | 学习、错题本、QuestionEditor、Workspace.showSource、StudyItem | 已验证两个独立手写作答随工程恢复并重映射，回收来源后保留题目。扫描页框选依赖可见画质，长题、跨设备和手写板手感待验。 |
| 1.1.0-03 | StudyLayer、insideMask、背诵与重绘 | 已验证原页四向旋转和视口坐标往返。揭示状态仅保留在当前视图。学习遮挡不进入导出，不可用于答案脱敏。真实设备多指、缩放、页缝待验。 |

## 1.0.0 · 核心版验收与兼容性候选

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 1.0.0-01 | 资料库、阅读、画布、双栏和恢复入口，见[兼容矩阵](兼容矩阵.md) | 已核对 0.7 至 0.19 代码和主机测试。host.yml 将完整回归与签名隔离，远端运行待统一推送。 |
| 1.0.0-02 | EnduranceDeviceTest、ReadingDeviceTest、ScrollDeviceTest、tools/performance.py | 已实现待验证。隔离安装 60 分钟、十万笔、1001 页随机跳页。功耗与热量、双栏、小窗、键盘和旋转仅列场景，未测。 |
| 1.0.0-03 | MigrationTest、ArchiveTest、RecoverySuiteTest、check-update.py | 历史包已验签，0.6 为独立预览。已补坏记录之后的正常笔迹重放。原版候选未签名，跨设备恢复和同签覆盖待验。 |
| 1.0.0-04 | tools/delivery.py、draft.yml、tools/signing/setup.ps1 | 已验证本地流程校验与日志生成。远端工作流只建草稿，签名与发布写权限分离。原版工作流摘要未改。保留审批、实机升级和下载核验。 |

## 0.19.0 · 小米平板书写性能与资源管理

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 0.19.0-01 | 书写与性能、SheetView、Performance | 已验证主机合成触笔、笔尾、按键、混合触摸和取消事件。小米实笔校准、边缘手势和系统拦截待验。 |
| 0.19.0-02 | SheetView 实时层、Performance、tools/performance.py | 部分实现。已有 Canvas 输入事件至绘制采样。AndroidX Ink、前缓冲对照、预测纠偏与相机延迟待实机实验，未切换渲染路径。 |
| 0.19.0-03 | MainActivity、RefreshTest、FrameMetrics | 已验证模式筛选和不强制降刷。抬手后撤销请求。面板实效、掉帧、重组和长帧成因待测。 |
| 0.19.0-04 | Space、InkTiles、PdfTiles、CardCache、Covers | 已验证十万矢量笔迹查询、封面缓存回收和 1001 页标记。设备测试加入渲染中回收。真机压力、热耗和长时表现待验。未将私密内容写入磁盘缓存。 |

## 0.18.0 · 版本历史、加密、备份与故障恢复

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 0.18.0-01 | 文件菜单「历史版本」。Versions、HistoryDialog、Archive 提供命名、预览、保护快照与恢复副本 | 已验证主机流程。RecoverySuiteTest 核对封面、前后两份笔迹、书签、保护快照与独立副本。回滚将旧文档移入回收站，关联资料还原为新副本。大工程磁盘压力待测 |
| 0.18.0-02 | 主题与备份菜单中的加密文件夹、口令备份、解密恢复。SealedFiles、PrivateFolder、PrivatePanel | 已验证主机文件读写。RecoverySuiteTest 覆盖私密标题与正文、模拟密钥失效、错口令、篡改和截断。加密区独立，普通库原件仍可见。PrivateFolderDeviceTest 已编译，Android Keystore、后台重锁、截图与跨设备恢复待验 |
| 0.18.0-03 | 本地自动备份设置、RollingBackup、LocalTree、BackupLocation | 已验证主机恢复和轮换。BackupFlowTest 覆盖返回资料库时的到期检查、拒写、成功时间、增量设置和口令包往返。RecoverySuiteTest 验证全量及增量恢复到新库、缺失或损坏基线、轮换后逐点恢复。系统文件管理器撤权和真实低空间待验 |
| 0.18.0-04 | StrokeJournal、Session、PreserveDatabase、RescueButton、Workspace | 已验证主机模拟。check-process.py 在写事务中强杀后重放 1 条、再重放 0 条。RecoverySuiteTest 覆盖低空间阈值、损坏库保留、笔迹幂等重放与损坏日志保留。1.4.1 将已落盘的笔迹日志扩展到擦除和替换。未写入日志的排队操作可能丢失。设备级强杀、双栏、救援包与真实低空间待验 |

## 0.17.0 · 资料库与纸本

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 0.17.0-01 | 列表、网格、PDF 页栏和「设置封面页」。Covers、LibraryImage、CoverPicker 按内容代次缓存，保护或缺损文档回退占位 | 已验证 LibraryToolsTest 的空白与负坐标笔迹、复用与 32 份资料驱逐、重排与封面身份归档。实际大库滚动、复杂 PDF 封面与受保护文件待验 |
| 0.17.0-02 | 长按或菜单多选，LibrarySelection、LibraryBatch 和 Archive 提供进度、取消、重试及关联工程导出 | 已验证长按全选与回收恢复，嵌套目录同名、循环、取消重试、标签、项目合并和引用重映射。系统文件选择器写入中断待验 |
| 0.17.0-03 | 新建纸本、另存为纸本，Notebooks、PagePlan、PageManager、PdfExport 复用模板和页编号 | 已验证横向 A5 纸本复制、移除、旋转、排序、恢复、导出页序与落点，画布固定首页保留原笔迹。平板真实书写、缩略图跳转待测 |

## 0.16.0 · 工具栏、预设笔和操作习惯

| 编号 | 操作入口与代码 | 状态、证据与遗留项 |
|---|---|---|
| 0.16.0-01 | 调笔、星标、ToolPanel、ToolKit 和 PreferencesStore。预览、命名、收藏、更新、改名、排序、删除、恢复默认笔 | 已验证 ToolKitTest 的 DataStore 回读、坏项跳过、压感边界、收藏与快捷切换。实机笔锋及长列表待验 |
| 0.16.0-02 | 星标的工具栏页调整分组、恢复显示，QuickTools 提供拖动、吸附、悬浮栏和快捷盘，专注模式保留悬浮入口 | 已验证隐藏后恢复、相对位置、镜像、拖动与快捷盘开关。横竖屏切换、专注模式和手掌遮挡真机待验 |
| 0.16.0-03 | 操作习惯提供左右手、侧键、笔尾与键盘帮助。MainActivity、Workspace、SheetView 处理输入 | 已验证合成第一侧键唤出快捷盘且没有误写，以及 Ctrl+3 选笔。厂商按键上报、笔尾和输入法冲突待验 |
| 0.16.0-04 | Home 导航、Editor 横向滚动和 QuickTools 窗口约束，使用主题配色及语义标签 | 已验证宽屏导航收放，以及四种容器尺寸下字体比例 1.4 时的悬浮拖动与快捷盘边界。小窗输入法、系统显示缩放、三主题及读屏操作需实机复核 |

## 0.15.0 · 双页阅读、页面管理与 PDF 导出

| 项目 | 操作与实现 | 验证范围及遗留 |
|---|---|---|
| 0.15.0-01 | 底栏阅读菜单切换单页、双页、封面单列，叠加横纵、连续与分页。PagePlan、Pages 和 SheetView 负责排版。页面管理使用 Trim 检测白边、手填四边、还原和批量扩边 | 已验证 PagePlanTest 奇偶组、混合尺寸、旋转、裁切和负坐标往返。自动白边和真机扩边书写手感待测 |
| 0.15.0-02 | PageManager 插入空白页、复制、拖动和箭头排序、旋转、软删除与恢复。PageStore、Archive、PdfText、Network 保留源页和逻辑页身份 | 已验证 PagePlanIntegrationTest 和 MigrationTest 的复制、删除恢复、书签、引用、副本检索、备份往返、迁移及中断回滚。PageMarksTest 覆盖草稿确认与取消。拖动和双栏画布往返真机待测 |
| 0.15.0-03 | 导入与重开使用 ProtectedPdf，只读解锁。签名原件保持不变，不重写已签名文件 | 已验证合成密码文件的错误重试、只读权限、取消、瓦片渲染，签名字段和损坏文件保护。未验证真实证书链、公钥加密或厂商特有文件 |
| 0.15.0-04 | 资料库「导出批注 PDF」内切换合并与标准对象。PdfExport 和 StandardAnnotations 保留原文字，处理扩边、裁切、旋转、复制与空白页 | 已验证合成六类标注和不支持图形的提示。pypdf 独立修改便签、删除高亮再存，Poppler 核对落点和文字。不同阅读器二次编辑的外观、复杂交互表单及图章兼容性待复核。见[验证记录](验证记录.md) |

## 0.14.0 · 对象互链、连接线与思维导图

| 编号 | 入口与实现 | 状态、证据与待办 |
|---|---|---|
| 0.14.0-01 | 编辑器底栏 → 对象互链 → 新建引用 → 切换文档，Network、Archive | 已实现。NetworkTest 覆盖 PDF 页码、图形、笔迹、区域和知识点解析及跨库恢复。图片、便签、摘录之间的全矩阵手工验收待做 |
| 0.14.0-02 | 查看全部、按对象查找、编辑、解除、点击端点和返回引用，NetworkPanel、Workspace.follow | 已实现。循环、重复、孤立和失效对象见 NetworkTest。跨 PDF 连续返回与高亮时长待平板实测 |
| 0.14.0-03 | 新建引用 → 同页连线与控制点，Diagram、Lasso、SheetView | 已实现。自动化覆盖端点变换、隐藏、删除、恢复和箭头创建。路径按包围框锚定，曲线用折线采样，预览跟随已提交变换。复杂旋转组合、PDF 成品视觉待验证 |
| 0.14.0-04 | 思维导图 → 节点编辑、自由拖动与自动布局、导出所在区域，Mind、GraphHistory、Network | 已实现。自动化检查节点创建、拒绝环、折叠撤销、布局、绘制及导出。导出包含同区域可见画布内容。手写笔重挂、超大导图性能待验证 |

## 0.13.0 · 画布全局导航和命名区域

| 编号 | 入口与实现 | 验证及待办 |
|---|---|---|
| 0.13.0-01 | 纸张背景 → 自定义背景，BoardPanel、BoardExport | BoardMapTest 检查相位、透明度与恢复，实机色彩待验证 |
| 0.13.0-02 | 底栏 → 缩略地图，Boards、BoardMap | 十万行分箱与隐藏过滤，笔触拖框真机待验证 |
| 0.13.0-03 | 全部内容、回到原点，SheetView.fitBoard | 空集、远点边界，双栏动态缩放待验证 |
| 0.13.0-04 | 命名区域或框选导出 → 命名区域，RegionDialog | 改名、删除、恢复与进程中断，跨设备实测待验证 |

## 0.12.0 · 图片、文本、便签与混合编辑

[操作指南](联动与备份.md#混合编辑) · [验证记录](验证记录.md#混合编辑回归) · [设备复核](验收场景.md#0120-设备复核)

| 编号 | 操作与范围 | 状态 | 代码 | 已核对 | 遗留项 |
|---|---|---|---|---|---|
| 0.12.0-01.a | 版本标识、对象标识、页内和画布坐标、顺序与图层 | 已验证 | Card、Stroke、InkCodec、Space、Catalog | MixedTest 跨层旋转缩放、撤销、重做和恢复后标识 | 后续双向链接按 objectKey 定位 |
| 0.12.0-01.b | 旧截图、文字摘录与矢量笔迹升级 | 已验证 | Relations、mixedMigration、Archive | MigrationTest 合成 v8 双摘录与冲突回滚，ArchiveTest 读旧归档 | 真机升级待测 |
| 0.12.0-02.a | ＋ 插入 → 图片，采样、方向、透明、私有原件与删除恢复 | 已验证 | Pictures、CardCache、Archive | MixedTest 保留 JPEG 和 PNG 字节，校验损坏与超限，删除撤销 | 真机相册格式、低空间和超大照片待测 |
| 0.12.0-02.b | 文本框、便签和再次编辑 | 已验证 | Editor、InkLasso、Cards | ActivitySmokeTest 插入多行中文、框选编辑并撤销，MixedTest 核对导出 | 字体、配色和软键盘待真机复核 |
| 0.12.0-03.a | 自由套索和框选、组合、移动、复制、旋转缩放与保护 | 已验证 | Selection、InkGroup、InkLasso、Catalog | ActivitySmokeTest 套索变换粘贴，MixedTest 组合跨层和锁定隐藏，TextLayerTest 摘录随笔迹移动及恢复 | 混合对象跨栏粘贴手感待测 |
| 0.12.0-03.b | 组合与取消组合按钮、层内置顶置底、六种对齐和吸附开关 | 已实现待验证 | Editor、InkLasso、Space | 功能接入同一事务通道 | 逐个按钮、复杂叠放和吸附距离需真机复核 |
| 0.12.0-04.a | 超过 2,000 笔及 20 万点的选取、取消和撤销 | 已验证 | Selection、Catalog.mixed | MixedTest 写入 64 条后取消，比较全部 2,010 个 ID 与栈顶，再提交撤销 | 真实低内存上限、耗时和掉帧待测 |
| 0.12.0-04.b | 列表、图层、备份、PNG 和 PDF | 已验证 | Library、Archive、BoardExport、PdfExport | MixedTest 类型投影、隐藏、备份与损坏回滚，Poppler 对照旋转 PDF 和 PNG，API 29 复核摘录取色与恢复 | 仅合成数据 |
| 0.12.0-04.c | 列表逐项筛选、对象锁定与混合图层复制 | 已实现待验证 | TextPanels、Session、Catalog.changeLayers | MixedTest 验证复制文字对象保留锁定、分配独立标识 | 列表操作、混合多图同屏待复核 |
| 0.12.0 发布 | 原版签名与覆盖升级 | 已验证 | Mojing Original、Library | [核验与下载](验证记录.md#混合编辑版发布核验) | 小米平板覆盖安装和长期使用待测 |

## 0.11.0 · 智能形状与直尺

[使用说明](联动与备份.md#智能形状与直尺) · [验证记录](验证记录.md#图形与直尺回归) · [设备复核](验收场景.md#0110-设备复核)。任务列出五类且要求验收六类，增加三角形。旧版未结项继续保留。

| 编号 | 操作与范围 | 状态 | 代码 | 已核对 | 遗留项 |
|---|---|---|---|---|---|
| 0.11.0-01.a | 图形 → 停笔识别，六种形状与近似反例 | 已验证 | ShapeFit、Figure | FigureTest 对比旋转扰动样本、缺口与变形、小笔迹、7、根号和交叉路径 | 仅合成数据 |
| 0.11.0-01.b | 默认关闭、停留、预览微调、取消、撤销还原手绘、重做 | 已验证 | PreferencesStore、SheetView、ShapeTool、Catalog | GestureTest 回放 600 ms 停顿与拖动，核对原采样和动态笔触 | 真实数字、公式误判与不同笔延迟待测 |
| 0.11.0-02.a | 图形工具、端点与尺寸、旋转、描边和颜色 | 已验证 | Editor、ShapeTool、Figure | Compose 选择椭圆，GestureTest 变更矩形尺寸、角度、颜色、笔宽与撤销 | 极小窗口控点易用性待测 |
| 0.11.0-02.b | PDF 与画布，图形 ID、边界、变换、图层、编辑和归档往返 | 已验证 | Session、InkGroup、Space、InkCodec v4、Archive v8 | 跨页拒判、PDF 页内箭头与筛选、旋转与套索、复制图层、恢复重映射、坏档回滚、CutTest、进程恢复 | 擦除后保留矢量轮廓，撤销可重新编辑图形 |
| 0.11.0-03.a | 显示直尺，移尺、转尺、沿边画线、端点和角度吸附及关闭 | 已验证 | ShapeTool、Guides | GestureTest 画水平和垂直线，核对页内端点，关闭后保留偏角 | 真机手感待测 |
| 0.11.0-03.b | 角度读数与水平垂直辅助线、可见图层导出 | 已验证 | ShapeTool.draw、BoardExport、PdfExport | 编辑叠层与文档分离，Poppler 像素检查四种页面旋转与画布 PNG、PDF | 真机双栏与主题对比度待测 |
| 0.11.0-03.c | 小米平板笔、转屏、小窗、拒掌和误识别率 | 已实现待验证 | SheetView、ShapeTool | 已列复测步骤 | 缺少对应真机 |
| 0.11.0 发布 | 原版签名与覆盖升级 | 已验证 | Mojing Original、Library | [核验与下载](验证记录.md#图形版发布核验) | 小米平板与重启后长期使用待测 |

## 0.10.0 · 专业笔触、橡皮擦与多指手势

[操作说明](联动与备份.md#笔触与橡皮) · [回归证据](验证记录.md#笔触与橡皮回归) · [真机步骤](验收场景.md#0100-设备复核)。此前手写延迟、阅读长帧、分栏与文字交互的未结项继续保留。

| 编号 | 操作与范围 | 状态 | 代码 | 已核对 | 遗留项 |
|---|---|---|---|---|---|
| 0.10.0-01.a | 四种笔轻重、快慢、起收笔、折返与无压感 | 已验证 | Nib、InkCodec、SheetView | NibTest、GestureTest 断言笔宽、点按、批量历史采样与旧版解码 | 真笔压感、极低压力和手写延迟 |
| 0.10.0-01.b | 调笔 → 模拟笔触，实时调色、笔宽和透明度 | 已实现待验证 | PenPreview、Editor、Ribbon | 与绘制共用 Brush.tip 和 sizeAt，编译通过 | 平板小窗与三主题视觉复核 |
| 0.10.0-02.a | 橡皮 → 整笔、局部、矩形、自由区域、只擦荧光笔 | 已验证 | VectorEraser、InkTiles | CutTest 的孔洞、交叉线、整点删除、两种采样密度、三档缩放、文字标记排除 | 自交轨迹与高密度文档压力实测 |
| 0.10.0-02.b | 半径、范围预览、图层保护、整次撤销重做 | 已实现待验证 | SheetView、Session、EraserDialog | GestureTest 锁定及隐藏、InputTest 整笔、CutTest 组操作和混合删除 | 预览与笔尖跟手、多页快速擦除 |
| 0.10.0-03.a | 双指撤销、三指重做、关闭手势、手指书写转导航 | 已验证 | FingerTaps、SheetView、PreferencesStore | GestureTest 覆盖双指转三指、四指、超时、缩放抬指、取消与关闭开关 | 偏好重开、双栏跨窗系统手势 |
| 0.10.0-03.b | 笔尖优先、侧键、笔尾和掌触 | 已实现待验证 | SheetView | GestureTest 合成笔尖持有期间的触点取消与硬件按键 | HyperOS 实际事件次序、悬停和拒掌 |
| 0.10.0-04.a | 空间索引、按页刷新、半透明叠放顺序 | 已验证 | Space、InkTiles、Session、Catalog | NibTest 的差异范围与顺序、CutTest 的 rowid 顺序和恢复后连续回放 | RenderNode 实机命中率与长帧 |
| 0.10.0-04.b | 切割谱系、自动保存、归档、迁移和导出 | 已验证 | InkCodec v3、Room v8、Archive v7、ClippedInk | CutTest、MigrationTest、ProcessRecoveryTest、check-export.py | 小米真机覆盖安装、掉电和存储不足 |
| 0.10.0-04.c | 原版签名、升级和强停重开 | 已验证 | Mojing Original、Library | [签名和升级核验](验证记录.md#笔触版发布核验)，Android 10 合成画布 10 → 11，Room 7 → 8 | 小米实机、长时间连续使用与真实手写体验 |

## 0.9.0 · 原页选字、检索与文字批注

[验证记录](验证记录.md#原页文字回归) · [操作与限制](联动与备份.md) · [设备复核](验收场景.md)。以下沿用 0.8.1 和更早的未结项。

| 关联编号 | 子项与入口 | 状态 | 代码 | 测试和证据 | 剩余阻塞 |
|---|---|---|---|---|---|
| 0.9.0-01.a | PDF 底栏「目录」解析层级、GoTo、命名目标及页内坐标 | 已验证 | PdfOutline、PageGeometry | TextLayerTest 对照目标第 2 页 (90,120)、缩放 2，循环目录安全终止 | 混合 Fit 目标和超长目录实测 |
| 0.9.0-01.b | 展开收起、点击定位、中文异常提示与独立文字窗 | 已实现待验证 | TextPanels、TextReader、Session | 无目录、图像页、损坏目录已有主机断言 | 缺映射字体提示、实机小窗待验 |
| 0.9.0-02.a | 中英字形、行与分栏、旋转、连字 | 已验证 | PdfText、TextPage | TextPageTest、TextLayerTest 检查乱序双栏、竖向文字、连字及四旋转三档缩放 | 复杂跨栏和混排仅启发式排序，见限制 |
| 0.9.0-02.b | 「选字」长按、跨行手柄、复制 | 已实现待验证 | TextSelection、SelectionBar | TextLayerTest 输入事件与选区文本 | 系统剪贴板、触控笔、拒掌和真机手感 |
| 0.9.0-02.c | 放大镜逐处查找、循环跳转和命中高亮 | 已实现待验证 | Editor、TextReader、SheetView | PdfTextTest 1001 页与 200 处上限，TextLayerTest 同页两处命中 | 真机快速切换及连续页缩放 |
| 0.9.0-02.d | 扫描件提示和 OCR 接口 | 已验证 | OcrSource、PdfText | text.pdf 第 3 页无可提取文字 | 识别引擎按 1.2.0 计划 |
| 0.9.0-03.a | 高亮、下划线、删除线、调色、改样式、删除、撤销重做 | 已验证 | InkCodec、Session、Catalog | TextPageTest 三样式编码，TextLayerTest 替换、撤销、重做、删除及恢复 | 同手写交替编辑的真机回归 |
| 0.9.0-03.b | 显隐与「批注列表」按页、颜色、类型组合筛选并跳转 | 已实现待验证 | TextPanels、InkTiles、Catalog | Room 读取样式、颜色和可见性断言 | 长列表性能、组合操作与真机显隐 |
| 0.9.0-04.a | 双栏拖放、改写、恢复原文与双向定位 | 已实现待验证 | TextClip、Linked、ExcerptLayer、Workspace | TextLayerTest 复制恢复重映射、保留快照与逐行坐标 | 真机交换分栏、应用重开与文字摘录 PNG/PDF 外观 |
| 0.9.0-04.b | 另存批注 PDF，保留原件和搜索 | 已验证 | PdfExport、InkTiles | Poppler 独立渲染四旋转标题高亮并比对原文，PDFBox 复查命中 | 外部阅读器、特殊字形与 HyperOS 文件选择器 |
| 0.9.0-04.c | Room v7、归档 v6 和中断恢复 | 已验证 | Library、Relations、Archive | MigrationTest、ArchiveTest、TextLayerTest、ProcessRecoveryTest | 用户设备实际版本升级、磁盘不足与重启待验 |
| 0.9.0-04.d | 原版 9 → 10 签名与升级预检 | 已验证 | Mojing Original、check-update.py | [本人审批与原版验签](验证记录.md#文字版发布核验)，16 KiB 对齐、权限及长期下载复核通过 | 小米平板实机升级待验 |
| 0.9.0-04.e | 原版 0.8.1 → 0.9.0 覆盖安装与强停重开 | 已验证 | Library、Room 6 → 7 | [Android 10 隔离模拟器](验证记录.md#文字版发布核验)中首次安装时间不变，合成画布、笔迹、视口、位置书签与编辑记录一致 | 未覆盖旧 PDF、双栏资料与系统重启，保留真机验收 |

## 0.8.1 · 连续阅读优化（原版测试版）

沿用 0.8.0 全部未结项。以下按开发顺序记录[首次滚动对照](验证记录.md#滚动对照测试)、[页边分块与缓存复测](验证记录.md#页边分块与缓存复测)、[空白分块与刷新复测](验证记录.md#空白分块与刷新复测)及[跨页调度](验证记录.md#跨页调度与横向滚动复测)。

| 关联编号 | 子项与入口 | 状态 | 代码 | 测试和证据 | 剩余阻塞 |
|---|---|---|---|---|---|
| 0.8.0-01.e、02.e | 0.8.0 → 0.8.1 签名包覆盖升级与重开 | 已验证 | original.yml、Library、Session、Workspace | [安装和读库比对](验证记录.md#原版签名与升级)，Android 10 合成资料，第 5 页锚点、跨页笔迹和画布书签 | 小米平板升级、含 PDF 书签的真实使用流程待验 |
| 0.8.0-01.a、01.e | PDF 底栏选择纵向或横向连续，反复过页缝 | 已验证 | SheetView.layoutPages、Session.moved | ScrollDeviceTest 两方向均为第 2、1、2、1、2 页，ReadingTest 旋转、重开 | 小米平板分屏和长时滚动待验 |
| 0.8.0-02.c | 进出页缝、撤销后重新显示批注 | 已验证 | Session.requestPdf、history | ReadingTest 检查 40 次进出、反向取消、替换和撤销重做。设备对照批注重载共 10 → 3 次 | 密集手写、多窗口实际负载待验 |
| 0.8.0-04.a、04.b | 复用分块范围、可见页优先、预取不主动重绘 | 已实现待验证 | PdfTiles.plan、draw | 分块反向请求 9 次错图 0，单项对照中 PSS 采样最高 90466 KiB，整套回归复跑最高 98973 KiB | 预取唤醒次数和长时内存待单独量化 |
| 0.8.0-04.c | 快速折返后的正确性和流畅度 | 部分实现 | SheetView、PdfTiles、Session | [基线](checks/0.8.1/baseline-stats.txt)与[修复版](checks/0.8.1/patched-stats.txt)页码一致，横向 P95 下降，纵向 P95 上升 | 仍有大量长帧，未通过流畅性验收，须实测瞬时错图与掉帧 |
| 0.8.0-04.b | PDF 适宽、缩放时的页边像素与拼接 | 已验证 | PdfTiles.render、draw | PdfEdgeDeviceTest 在 Android 10 检查 107 块、1,416,852 个页边像素，位图分配合计减少 26.52%，右下角定位和裁切通过 | 仅覆盖样本四页、两档缩放，真机高倍缩放待验 |
| 0.8.0-04.b | 分栏缩小后的缓存预算和进程内存 | 部分实现 | PdfTiles.plan、viewportBudget、worker | PdfTileBudgetTest 验证小窗和堆上限。[三轮对照](验证记录.md#独立三轮对照)进程最高采样 PSS 87831 → 94942 KiB | 尚未证明总内存下降，需跟踪长文档分栏缩放和缓存淘汰 |
| 0.8.0-04.c | 两方向跨页折返，第二轮优化 | 部分实现 | PdfTiles、ScrollDeviceTest、tools/check-scroll.py | [原始记录](checks/0.8.1/edges)共 60 个落点正确，纵横 P95 中位数均下降，静止反向分块抽查 9/9 通过 | 长帧率仍为 75.7% 和 87.0%，真机逐帧与手写负载待测 |
| 0.8.0-04.a | 静止显示、可见块刷新合并、邻页预取 | 已验证 | PdfTiles.draw、redrawPending | [固定两页回归](checks/0.8.1/paper/connected-stats.txt)首屏 9 块只请求一次刷新，预取 6 块无新增刷新，下一页剩余 6 块再请求一次 | 仅验证主动控制绘制时机的测试场景，真机逐帧表现待测 |
| 0.8.0-04.b | 空白分块复用和浅色内容保护 | 已验证 | PdfTiles、WhiteTileCheck | PdfEdgeDeviceTest 检查浅色末像素和背景，整块参照图方案[失败](checks/0.8.1/paper/trial/failed-connected.xml)，改用 16 KiB 分段数组后[通过](checks/0.8.1/paper/connected.xml)。固定两页记账净减 8 KiB | 样本收益有限，含图、密集扫描和真实堆峰值待验 |
| 0.8.0-04.b、04.c | 连续阅读，三轮进程内存与窗口帧对照 | 部分实现 | PdfTiles、ScrollDeviceTest、tools/check-scroll.py | [最终对照](验证记录.md#空白分块与刷新复测)最高采样 PSS 93003 → 85982 KiB，纵向 P95 中位数 61.00 → 47.16 ms，横向 58.16 → 71.72 ms | 长帧率均上升，横向回退。一次日志缺失与一次启动超时已补测，原因待查。密集页面、真机内存及流畅性仍未通过 |
| 0.8.0-04.a | 宽视口跨页按页加载，停稳后恢复预取 | 已验证 | PdfTiles.plan、setMoving、SheetView.layoutPages | [固定页缝日志](checks/0.8.1/pan/connected-stats.txt)两页 21 块仅打开两次，停稳后另取 6 块，不增加刷新回调。PdfTileBudgetTest 检查分栏、旋转和缩放阈值 | 覆盖 Android 10 模拟器，未测小米平板上连续快速缩放和高刷新率 |
| 0.8.0-04.c | 连续阅读横纵过页缝的长帧与内存 | 部分实现 | ScrollDeviceTest、tools/check-pan.py | [交替复测](验证记录.md#跨页调度与横向滚动复测)共 160 次停稳页号正确，纵向 P95 中位数 42.44 → 36.01 ms，横向 45.66 → 58.02 ms，最高采样 PSS 93110 → 98283 KiB | 软件模拟器对运行顺序敏感，横向耗时回退。真机掉帧、瞬时峰值和启动超时原因待查 |
| 0.8.0-04.b | 混合页面的空白行缓存，双向连续阅读共用 | 已验证 | PdfTiles、WhiteTileCheck、RowProbe | [Android 原生绘制](checks/0.8.1/rows/row-probe.txt)21 块完整缓存 3,166,120 字节，压缩后 764,840 字节。100% 和 75% 合计 1,728,000 像素零差异。SparseTileTest 检查 738 个逐行落点 | 限指定稀疏样本和软件 Canvas，真机 GPU 过滤、密集扫描件和瞬时内存峰值待验 |
| 0.8.0-01.e | 打开应用恢复上次文档，缺失原件时退出加载 | 已验证 | Workspace.restoring、Mojing、LifecycleTest、StartupDeviceTest | [主机原件缺失用例](checks/0.8.1/rows/host.txt)和[第 1001 页双栏启动](checks/0.8.1/rows/startup.txt)均通过，[原笔迹及摘录重开](checks/0.8.1/rows/reopen.txt)已核对 | 仅在合成数据中验证，HyperOS 系统重启及文件选择器返回路径待验 |
| 0.8.0-01.e、04.c | 真实双栏恢复期间的启动延迟 | 部分实现 | Workspace、Mojing、StartupDeviceTest、check-pan.py | [启动对照](验证记录.md#空白行压缩与双栏启动复测)修改版一次启动返回耗时 10.301 秒、双栏和笔迹就绪 27.425 秒。基线两次超时 | 模拟器启动异常，未消除加载历史偏差。需在同等负载下测量冷启动和热启动 |
| 0.8.0-04.c | 跨页后快速反向滑动的帧耗时 | 部分实现 | PdfTiles、ScrollDeviceTest、check-pan.py | [本轮对照](验证记录.md#空白行压缩与双栏启动复测)80 次停稳页号正确，横向 P95 中位数 62.13 → 44.25 ms，纵向 41.24 → 42.96 ms，最高采样 PSS 93,921 → 79,802 KiB | 只测一个安装顺序，纵向尾部耗时上升。真机高刷新率、实际掉帧及密集批注仍待测 |
| 0.8.0-04.a、04.c | 开始滑动前首块等待、原生渲染锁竞争 | 部分实现 | ScrollDeviceTest、PdfTiles | [失败样本](checks/0.8.1/rows/wait-failure.txt)显示 Room 空闲时分块仍未就绪。测试现在确认首块后采样，[单独复跑](checks/0.8.1/rows/ready-extra.txt)纵向等待 889 ms、横向 2,032 ms | 仅修正测试时序。应用仍可能在其他 PdfRenderer 打开页面时等待，需真机测冷启动和首次可读耗时 |

## 0.8.0 · 连续阅读与页面导航

[下载原版 0.8.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.0.apk) · [0.8.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/64ce09a89c07e53c84d2b391d96c7c56d81c8545.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.8.0)

仅维护 cn.mojing。路径省略 app/src/main/java/cn/mojing/，核心算法在 core/src/main/kotlin/cn/mojing/core/。对应主机测试位于 core/src/test 和 app/src/test，设备测试位于 app/src/androidTest。[验证记录](验证记录.md)提供版本、命令、测量结果和未测原因。

| 编号 | 子项与入口 | 状态 | 代码 | 测试和证据 | 剩余阻塞 |
|---|---|---|---|---|---|
| 0.8.0-01.a | PDF 底栏模式菜单，纵向和横向连续拖动 | 已验证 | ui/Editor、editor/SheetView、Pages | ReadingTest 双方向 MotionEvent 和混合尺寸索引，Android 10 签名包各 5 次滑动 | 小米长距离拖动待验 |
| 0.8.0-01.b | 横纵分页，放大后先平移至边界再滑动 | 已验证 | SheetView.swipe | ReadingTest 两方向分页，Android 10 签名版纵向第 5 → 6 页、横向第 6 → 5 页 | 真笔与拒掌待验 |
| 0.8.0-01.c | 上下页、输入页码、键盘 Page Up/Down、文字窗搜索跳转 | 已实现待验证 | Editor、MainActivity、Workspace.page、Session.seek、TextReader | ReadingTest 快速跳至首尾页，PdfTextTest 提取检索 | 外接键盘、完整搜索点击链待验 |
| 0.8.0-01.d | 双指变焦、平移、适应页面和适应宽度 | 已实现待验证 | SheetView.zoom、reset、fitWidth | ReadingTest 变焦、LinkInputTest 定位 | 适宽按钮与手势组合待实机 |
| 0.8.0-01.e | 自动保存模式、源页、页内中心和相对整页缩放 | 已验证 | Session.flush、Catalog.position、Workspace.prepare | ReadingTest 旋转尺寸、重开 Room 和副本比对，RecoveryDeviceTest 双栏强停重开 | Android 10 签名版旋转、强停重开锚点一致，HyperOS 小窗待验 |
| 0.8.0-02.a | 稳定页 ID 与稀疏索引，跳页不扫描前缀 | 已验证 | Pages.PageId、PageIndex、PdfTiles | PagesTest 末页只请求相邻页，ReadingTest 1001 页往返 | 插页、重排操作留待后续 |
| 0.8.0-02.b | 读取不同尺寸与裁切旋转，屏幕、文档、局部及原页变换 | 已验证 | Frame、Camera、PageGeometry、PdfExport | ReadingTest、PagesTest、PdfExportTest 及独立 Poppler | 更多厂商 PDF 渲染差异待验 |
| 0.8.0-02.c | 连续模式跨页压感笔、页缝裁剪、一次撤销重做 | 已验证 | Frame.split、SheetView.collectInk、Session.drawPdf、Catalog.recordPdf / stepPdf | PagesTest 穿越及折返，ReadingTest 冲突回滚、重开，Android 10 签名版一笔跨两页及撤销重做 | 真笔延迟及超长笔待验 |
| 0.8.0-02.d | 双栏框选摘录，只取起笔页有效区域，点击回到原文 | 已实现待验证 | SheetView.objectTouch、Linked、Workspace.jumpTo | LinkInputTest 选择、拖放与定位 | 邻页起笔跨缝拖放实机待验 |
| 0.8.0-02.e | Room v5→v6、归档 v5、旧版读取和失败回滚 | 已验证 | Library、Archive、app/schemas | Android 10 签名包覆盖安装、MigrationTest、ArchiveTest、ReadingTest，损坏归档不留副本，历史引用重映射 | 真实历史资料从未用于测试 |
| 0.8.0-03.a | 底栏缩略图，收起、懒加载、高亮、点按跳页 | 已验证 | PdfNavigation.PageRail、Previews | Android 10 [第 3 页](checks/0.8.0/rail.png)点按[第 5 页](checks/0.8.0/rail5.png)，高亮随跳转更新，LazyColumn 按需请求 | 需验滑动和小窗宽度 |
| 0.8.0-03.b | 页面书签新建、改名、删除、跳转、归档及取消归档 | 已验证 | PdfNavigation.PageMarks、Session、PdfMark | PageMarksTest、ReadingTest 备份隔离 | 系统重建待验 |
| 0.8.0-03.c | 画布书签保持独立，翻页不替换右侧会话 | 已验证 | BookmarkPanel、Workspace.page、Linked | ActivitySmokeTest、LinkInputTest，阅读跳转只修改 PDF 会话 | 在真机双栏反复调宽待验 |
| 0.8.0-04.a | 可见瓦片优先、相邻预取、过期请求取消 | 已验证 | PdfTiles.Request、Session.requestPdf | ReadingDeviceTest 反向切换、静止等待回调 | 模拟器回调等待及反向请求 9/9 通过，真机待验 |
| 0.8.0-04.b | 按字节限制分块和缩略图缓存 | 已实现待验证 | PdfTiles、Previews | 阅读上限取堆的 1/7 与 48 MiB 较小值，缩略图另限 4 MiB。设备测试进程采样 60448 KiB | 签名应用采样最高 78808 KiB，真机长时负载待验 |
| 0.8.0-04.c | 静止刷新及快速反向滚动错图 | 部分实现 | PdfTiles.Tile 加源页号、最新请求合并和逐块刷新 | ReadingDeviceTest 使用每页独有色块，tools/check-reading.py 校验样本 | 签名版停稳抽查 4 个色块无错。软件模拟器纵向 65/65、横向 80/80 帧卡顿，流畅性未通过。实机逐帧错图、丢帧仍待测 |

## 上版能力与跨版本欠项

- 0.7.0 基线保留本地资料库、标签与回收站、三主题、四种笔和笔参数、整笔擦除、套索、撤销重做、分块画布、五种纸张、图层、位置书签、框选 PNG/PDF、PDF 批注与导出、文字窗和搜索、双栏、独立视口、摘录定位、文档关联、自动保存和备份恢复。未发现必须补齐的源码依赖。历史签名和验证见[原版记录](验证记录.md)。
- 已实现待验证。每日自动备份的系统目录授权、HyperOS 强停及系统重启恢复、双栏旋转与小窗、完整 PDF 导出、十万笔整机渲染、16 KiB 页设备、拒掌、笔尖延迟、144 Hz、发热和功耗。实机验收需小米平板 7S Pro 12.5 和手写笔。
- 部分实现。自动备份在返回资料库时检查频率，支持增量和轮换。无后台定时，自动备份为明文，另有手动口令包。文字检索依赖既有 PDF 文字层。
- 双页、页面与边距、缩略地图、命名区域、局部擦除见各版证据。学习工具见 1.1，离线 OCR 和手写检索按后续版本追踪。完整阶段清单保留在[交接第 7 节](HANDOFF.md)。
