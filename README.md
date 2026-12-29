# 墨境 · Mojing

一款为 **Android 平板** 设计的离线手写笔记应用。把教材和草稿纸并排打开，框选一道题拖到画布上演算，轻点摘录就能回到原文。无需注册，没有广告，应用不申请联网权限。

**仅维护原版「墨境」** · Android 10 及以上 · 简体中文 · 推荐搭配手写笔

**[原版签名测试版 1.4.8（33）](https://github.com/youymim/Mojing/releases/tag/v1.4.8)** · 修复连续擦除、草稿与临时橡皮，整合多页笔记、调色、公式校对和回收站。[发布核验](docs/验证记录.md#148-原版发布核验) · [已知限制](docs/ROADMAP_STATUS.md)

[下载 1.4.8 原版签名 APK](https://github.com/youymim/Mojing/releases/download/v1.4.8/Mojing-1.4.8.apk) · [备用直链](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-1.4.8.apk) · [源码 ZIP](https://github.com/youymim/Mojing/releases/download/v1.4.8/Mojing-1.4.8-src.zip) · [SHA-256](https://github.com/youymim/Mojing/releases/download/v1.4.8/SHA256SUMS)

升级前请在设置中「备份资料库」，将副本保存到应用外。请勿卸载旧版或清除数据。已对照 1.4.7 验证证书、包名和版本递增。真机覆盖安装和数据迁移待验，请勿用旧版打开升级后的资料。

## 1.4.8（33）使用指南

签名源码 [2c525c7](https://github.com/youymim/Mojing/commit/2c525c7fa7c3fb1a975829c978e4cd2bd6fe859f) · [14 张应用界面测试截图](docs/1.4.8用户反馈.md#界面记录) · [小米平板简短验收](docs/1.4.8用户反馈.md#小米平板简短验收)

[十一项反馈与入口对照](docs/1.4.8用户反馈.md) · [画笔与调色](docs/画笔调色.md) · [橡皮回归](docs/橡皮回归.md) · [彻底删除的范围](docs/彻底删除.md) · [更新日志](docs/更新日志.md)

**新建笔记**适合按页学习，默认三页 A4 横线纸。点页码跳转，点加号增页，从「页面」换纸。**无限画布**适合推导和导图，拖动画布自由展开。旧自由笔记保留原位置。

点笔名书写，再点或长按调笔。点颜色或粗细可直接改，点橡皮切换，再点调整擦除方式。更多菜单收纳学习、知识、导出和输入设置，长按可打开快捷盘。回收站中的彻底删除无法撤销，先核对共享摘录和独立备份。

![平板双栏界面，左侧为测试 PDF，右侧为关联画布](docs/images/1.4.8/split-editor.png)

### 历史版本

**[原版签名测试版 1.4.7（32）](https://github.com/youymim/Mojing/releases/tag/v1.4.7)** · 优化大型知识图谱搜索与密集画布预读，新增可选的手写笔悬停快捷盘。[验证记录](docs/验证记录.md) · [已知限制和暂缓验收项](docs/ROADMAP_STATUS.md)

[下载 1.4.7 原版签名 APK](https://github.com/youymim/Mojing/releases/download/v1.4.7/Mojing-1.4.7.apk) · [备用直链](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-1.4.7.apk) · [源码 ZIP](https://github.com/youymim/Mojing/releases/download/v1.4.7/Mojing-1.4.7-src.zip) · [SHA-256](https://github.com/youymim/Mojing/releases/download/v1.4.7/SHA256SUMS)

**历史开发版 1.4.6（31）** · 减少密集画布移屏时的屏外笔迹预读，保留悬停快捷盘。[实测与限制](docs/验证记录.md)。

**历史开发版 1.4.5（30）** · 可在「常用笔与工具设置 → 操作习惯」开启悬停快捷盘。详见[使用方法](docs/联动与备份.md)和[实测记录](docs/验证记录.md)。

**历史开发版 1.4.4（29）** · 支持系统独立上报的手写笔按键，优化长录音笔迹定位。[检测方法](docs/性能基线.md)与[实测范围](docs/验证记录.md)。

**历史开发版 1.4.3（28）** · 优化画布内存、作答历史和大工程备份。详见[实测与限制](docs/验证记录.md)，保留已安装的原版和历史版本。

**历史开发版 1.4.2（27）** · 优化大画布平移、套索取数和图层复制。小米平板实测见[验证记录](docs/验证记录.md)。保留原版，勿用调试包覆盖。

**历史开发版 1.4.1（26）** · 完善混排 PDF 与倾斜图片识别、分式和矩阵校对、擦除恢复、录音定位与图谱搜索。[真机复核](docs/验收场景.md)待完成。保留已发布的 0.14.0 原版，调试包不能覆盖原版。

**历史开发版 1.4.0（25）** · 增加前台录音、按笔迹定位和回放、离线单行公式校对、跨文档图谱和断链修复。原版发布仍待总验收。

**历史开发版 1.3.0（24）** · 从错题本按标签、分类、历史和种子抽题，逐题复核后独立生成练习卷和解析。学习面板增加计时器和放大书写。

**历史开发版 1.2.0（23）** · 随包提供简体中文和英文印刷识别模型。可手动为普通资料库建立索引、校对文字并回跳。手写匹配为实验功能。

**历史开发版 1.1.0（22）** · 编辑器增加「学习」。草稿可保留、撤销或整批转正。框选错题后可分类、写答案和重复练习。支持矩形与自由遮挡，遮挡不会抹除导出中的原文。

**历史开发版 1.0.0（21）** · 保留无法读取的待保存笔迹并继续重放其余记录。增加长写压力场景、历史版本核验和测试版发布检查。真机覆盖升级与长时书写待验，当前为候选版。

**历史开发版 0.19.0（20）** · 主题与备份菜单新增「书写与性能」。支持交互高刷和可选内存采样。优化稀疏画布、可见笔迹查询与后台缓存回收。见[性能基线](docs/性能基线.md)。

**历史开发版 0.18.0（19）** · 文件菜单新增命名快照与保护回滚。主题与备份菜单可选口令加密备份、加密文件夹和自动备份频率。普通资料存入加密文件夹时保留原件，普通库原件仍可见。详见[加密与恢复边界](docs/联动与备份.md)。

**0.17.0 资料库与纸本** · 新建纸本可以选择尺寸、方向、底纸和页数。长按文档可对当前列表多选，支持移动、加标签、回收、恢复或导出含关联文档的工程。封面可在文件操作中指定。见[使用说明](docs/联动与备份.md)。

**0.16.0 工具栏** · 点编辑器顶部的星标管理常用笔、工具栏和按键。可以拖动悬浮栏、切换左右手、设置笔尾与侧键，或用旁边的快捷盘选笔。预设和布局仅保存在本机。

**0.15.0 页面工具** · 编辑器底栏的阅读菜单可选单页、双页或封面单列。「页面管理」支持插页、复制、拖动排序、旋转、移除与恢复。可逐页检测白边，也可以输入负边距增加书写空间。资料库的「导出批注 PDF」可选合并或可编辑模式。见[操作与备份说明](docs/联动与备份.md)。该版本的功能已合入 1.4.7。

[下载原版 0.14.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.14.0.apk) · [0.14.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/fbddc604959049fe18cfb6e07c341dada9c59347.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.14.0)

**0.14.0 历史测试版** · 版本码 15 · [画布导航与对象互链](#当前功能) · [验签与升级记录](docs/验证记录.md#互链版发布核验)

APK SHA-256 为 `dea4c95d7837919281e31252a3a129ce449d35104e6c72a542c70a7ea2442ba8`。

[历史原版 0.12.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.12.0.apk) · [0.12.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/e6b3372034f7e4bb9a710b821a45539a5b3039ea.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.12.0)

**0.12.0 历史版本** · 版本码 13 · [混合编辑](#当前功能) · [签名及升级验证](docs/验证记录.md#混合编辑版发布核验)

APK SHA-256 为 `24db4542e44cf206ff7379dc51013145feff7ca2e27a45dc2438913178590d0a`。

[历史原版 0.11.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.11.0.apk) · [0.11.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/df8524bb1043cbae7a3062fdbccda7b28602f3d8.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.11.0)

**0.11.0 历史版本** · 版本码 12 · [智能形状与直尺](#当前功能) · [签名及升级验证](docs/验证记录.md#图形版发布核验)

APK SHA-256 为 `65d920fda39c43c2ace31b39b78641b67665447cafc4fb3572b0d16d0d179493`。

[历史原版 0.10.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.10.0.apk) · [0.10.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/4b4ff4ff921b1dc0028e4d5c64e8bf2b94c09b19.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.10.0)

**0.10.0 历史版本** · 版本码 11 · [笔触与橡皮](#当前功能) · [签名及升级验证](docs/验证记录.md#笔触版发布核验)

APK SHA-256 为 `3e44faa8f9f283ed214ba4a16f44d10907323c7aa07c201c038f3a36fa91558d`。

[历史原版 0.9.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.9.0.apk) · [0.9.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/53b5214f82b48b74418069dcc9fc5c6c213f7e45.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.9.0)

**0.9.0 历史版本** · 版本码 10 · [原页选字、检索与文字批注](#当前功能) · [签名与发布核验](docs/验证记录.md#文字版发布核验) · [操作说明](docs/联动与备份.md)

APK SHA-256 为 `788ac7bbd744c1d0fbb1cbeda06d010e56828a394724d8b4730187c28da27ceb`。

[历史原版 0.8.1 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.1.apk) · [0.8.1 完整源码 ZIP](https://github.com/youymim/Mojing/archive/0e2f08e6fcb47e613c74935ad0a7a23b03cb8187.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.8.1)

[历史原版 0.8.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.0.apk) · [0.8.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/64ce09a89c07e53c84d2b391d96c7c56d81c8545.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.8.0)

[历史原版 0.7.0 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.7.0.apk) · [main 最新源码 ZIP](https://github.com/youymim/Mojing/archive/refs/heads/main.zip) · [使用指南](docs/联动与备份.md) · [验证记录](docs/验证记录.md) · [开发交接与下一步](docs/START_HERE.md)

| 资料库 | 套索选择与编辑 |
| --- | --- |
| ![资料库中的新建笔记、新建画布和导入 PDF 入口](docs/images/home.png) | ![套索选中三笔后可复制、旋转、缩放及删除](docs/images/lasso.png) |

**0.8.1 历史版本**　连续滚动时优先加载可见页，减少批注重复读取和预取重绘。PDF 分块缓存根据分栏宽度调整，减少大段空白行的内存占用。重开文档时直接显示加载提示。小米平板上的流畅性和手写体验仍待验证。[签名与升级检查](docs/验证记录.md#原版签名与升级) · [分块与启动复测](docs/验证记录.md#空白行压缩与双栏启动复测)

## 0.8.0 · 连续阅读与页面导航

[持续清单](docs/ROADMAP_STATUS.md) · [中文更新日志](docs/更新日志.md)

打开 PDF，在底栏轻点「横向分页 ▾」切换方向和模式。小窗可横滑底栏。关闭手指书写或选用移动工具，单指拖动阅读，双指缩放。分页时先移到纸边，再沿阅读方向滑动翻页。页码按钮、数字跳转、Page Up 和 Page Down 仍可使用。点「适应宽度」放大文字，点「适应页面」回到整页。

点「缩略图」展开侧栏，轻点缩略图跳转。点「页面书签」→「添加本页」保存页码、页内位置和缩放。可改名、归档、恢复收藏或删除。书签跟随工程和资料库备份。画布的「位置书签」仍单独管理。

连续模式下，跨页笔迹会分段保存在原页，页缝留白，一次撤销整笔。PDF 按整份文档的操作顺序撤销，套索作用于当前页。摘录只保留起笔页内的部分。翻页不移动联动画布。升级前请另存并保留旧备份，0.8.0 的归档需用 0.8.0 或更新版本恢复。

## 下载安装

1. 先备份并保留应用外副本，再从平板打开 [1.4.8 原版签名 APK](https://github.com/youymim/Mojing/releases/download/v1.4.8/Mojing-1.4.8.apk)（`cn.mojing`）覆盖安装。首次打开后核对资料库、笔迹和附件。若提示签名冲突，保留旧安装和数据，先核对包名与签名。
2. [0.6.0 预览版](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.6.0-preview.apk) 已停止维护。原版从 0.6.0 开始支持画布选区导出。
3. 若在「墨境·预览」写过笔记，请单独备份预览版资料库。两边数据独立，请保留原应用和数据，在原版恢复副本并核对。请勿降级或清空数据。

APK 的 SHA-256 见 [校验清单](https://github.com/youymim/Mojing/blob/downloads/SHA256SUMS)，签名证书见 [验证记录](docs/验证记录.md)。

## 历版功能与操作记录

以下按引入版本记录，1.4.8 入口以[对照表](docs/1.4.8用户反馈.md)为准。

### 0.14.0 · 画布导航、互链和思维导图

- 包含 0.13.0 的画布功能。纸张背景可实时预览颜色和网格。底栏横向滑动可找到缩略地图、全部内容和命名区域。保存的矩形可改名、重画、跳转和导出 PNG 或 PDF。
- 「对象互链」可在笔记、画布和 PDF 之间建立引用，支持反向查找、定位和返回。同页可绘制直线、曲线和箭头。分享工程前请检查[关联范围](docs/联动与备份.md#对象互链与导图)。
- 在笔记或画布打开「思维导图」，拖动节点自由布局，拖到其他节点上重挂。可折叠、自动布局或导出所在区域。

### 0.12.0 · 图片、文本、便签与混合编辑

- 点「＋ 插入」把本地图片、多行文本或便签放到画布、笔记或 PDF 当前页。用套索单选文本框或便签可再次修改内容、颜色和字号。
- 在多个可写图层圈选或框选，让题目摘录与手写解答一起移动。支持组合、复制粘贴、旋转缩放、对齐、吸附和层内置顶置底。工具栏可左右滑动。
- 从「对象列表」或「批注列表」查找、定位、锁定对象。删除的图片可能仍在撤销历史与工程备份中。对外分享请导出指定范围的 PNG 或 PDF。
- 升级前保留旧备份。0.12.0 可读 v1 至 v8，写出的 v9 归档需要 0.12.0 或更新版本恢复。[混合编辑指南](docs/联动与备份.md#混合编辑) · [回归记录](docs/验证记录.md#混合编辑回归)

![框选多行便签后可再次编辑文字、调整层级和旋转](docs/images/mixed-editor.png)

### 0.11.0 · 智能形状与直尺

![椭圆选中后，蓝点用于调整位置和尺寸，橙点用于旋转](docs/images/shape.png)

- 点「图形」选直线、圆、椭圆、矩形、箭头或三角形。在画布或 PDF 上拖画，轻点轮廓选中。蓝点调整位置和尺寸，橙点旋转。改颜色、笔宽后点「应用描边」。
- 停笔识别默认关闭。开启后用笔画完停留约半秒，看到控制点后拖动微调，松手确认。点一次撤销可找回手绘。
- 打开直尺，拖尺身平移，拖右侧圆点旋转。沿刻度边划线，可临时关闭吸附。导出只保留纸面内容。

升级前另存旧备份。0.11.0 可读归档 v1 至 v7，写出的 v8 需用 0.11.0 或更新版本恢复。[图形操作说明](docs/联动与备份.md#智能形状与直尺) · [回归记录](docs/验证记录.md#图形与直尺回归)

### 0.10.0 · 笔触与橡皮

1. 在「调笔」里看笔触预览，调节粗细、透明度与平滑度。四种笔按压感和速度改变笔宽。旧笔迹保留原来的外观。
2. 点橡皮图标，再点「橡皮设置」。选整笔或局部时，可调整半径。矩形适合清理一块草稿，自由区域适合绕开要保留的笔迹。「只擦荧光笔」会保留手写与 PDF 文字标记。
3. 双指轻点撤销，三指轻点重做。开关在「笔触设置」。开启单指书写时仍可用双指导航。

升级前请另存资料库备份。0.10.0 兼容归档 v1 至 v6，写出的 v7 需用 0.10.0 或更新版本恢复。[使用说明](docs/联动与备份.md) · [验证与限制](docs/验证记录.md#笔触与橡皮回归)

### 0.9.0 · 在 PDF 原页上选字

1. 底栏点「目录」展开章节，点标题跳转。点「选字」，长按原文取词，拖动两端蓝色手柄跨行调整。可复制、选色、加高亮、下划线或删除线。
2. 点放大镜打开独立文字窗。查找后点摘要定位，点「上一处」「下一处」切换命中。点「批注列表」按页、类型、颜色组合查找，点条目定位，文字标记可编辑。批注的删除和改色都可撤销。
3. 双栏时，按住选中文字中间拖到画布。在「分栏 → 查看关联摘录 → 编辑文字」改写或恢复原文。轻点摘录可回到原选区。扫描页暂不识别，特殊字序限制见[使用指南](docs/联动与备份.md)。

升级前请保留旧版备份。0.9.0 可读取 v1 至 v5 归档，新写出的 v6 需要 0.9.0 或更新版本。

| 使用场景 | 0.14.0 测试版 |
| --- | --- |
| 混合编辑 | 本地图片、多行文本、便签、跨层套索与框选、组合、对齐与吸附、层内排序、对象查找和锁定 |
| 几何作图 | 六类图形、停笔识别、控制点、描边、直尺、角度和端点吸附 |
| 手写推导 | 钢笔、圆珠笔、铅笔、荧光笔，压感、颜色、粗细、透明度、平滑度，整笔、局部、矩形与自由擦除，双指撤销与三指重做 |
| 读教材 | 本地导入 PDF，密码文档只读，单页或双页分块显示、连续及分页阅读、跳页、缩略图、页面书签、缩放，目录、原页选字、查找与复制、文字标记与批注筛选，隐藏批注，另存带笔迹的 PDF |
| 整理错题 | 横屏左右、竖屏上下分栏，可拖动分隔条、交换位置、单侧全屏。PDF 与画布各自保留视口，图片和可改写文字摘录支持双向定位 |
| 自由画布 | 空白、点阵、方格、横线和护眼纸，图层显示、锁定、复制、调序，套索移动、复制粘贴、旋转、缩放和删除，位置书签，框选导出 PNG 或单页 PDF |
| 管理笔记 | 文件夹、标签、收藏、置顶、搜索、回收站、列表与网格视图，浅色、深色和米黄主题 |
| 本地保存 | 矢量笔迹与操作历史增量写入，工程导入导出、资料库备份、校验与副本恢复 |

### 导出一段推导

打开笔记或画布，先移动、缩放到合适范围。点底栏「框选导出」，用笔或手指沿任意方向拖出矩形，查看像素尺寸后点「存为 PNG」或「存为 PDF」。在系统选择器中另存副本。双栏时只在画布侧框选。

![反向拖出选区后，框外区域变暗，右上角可重选或另存](docs/images/board-selection.png)

输出包含纸张、摘录图像和可见图层，含锁定层。省略摘录来源栏与链接。PDF 保留矢量笔迹，纸张和摘录按选区分辨率输出。可编辑备份仍需使用 `.mojing`。

### 从教材摘一道题

1. 点「导入 PDF」，打开教材后选择「联动」→「打开双栏联动」，新建或选择一张画布。
2. 点「框选摘录」，在 PDF 上画一个矩形。拖动选区到画布，或轻点选区将它放到画布中央。
3. 在题目旁写推导。用手指轻点摘录即可回到来源页。要从教材找对应的解答，选「分栏」→「查看关联摘录」→「定位画布」。

### 如何保存与备份

抬笔后会排队保存，退出前请确认顶部显示「已保存」。遇到存储错误时，先释放空间再点「重试」。导出批注 PDF 可选择合并保真副本或标准可编辑批注。需要继续编辑、撤销或保留摘录链接时，请导出 `.mojing` 工程。

在设置中开启「本地自动备份」并选择本机专用目录。从编辑器返回时按设定频率检查到期情况，也可点「立即备份」。默认每日全量、全部保留。可选增量和保留份数。自动备份含普通库回收站、原始 PDF 和编辑历史，不含私密条目，未经加密。请留意可用空间并定期验证恢复。

## 收藏画布位置

在笔记或画布底栏点「位置书签」→「收藏当前位置」，输入名称。之后轻点书签名就能返回原来的中心和缩放比例。双栏时先轻点画布侧，跳转不会影响 PDF。0.14.0 的工程与备份还包含纸张设置、命名区域、知识点和对象引用。0.15.0 可读 v1 至 v12。含页面清单的新归档请用 0.15.0 或更新版本恢复。

## 获取完整源码

点仓库首页绿色 **Code → Download ZIP**，解压后用 Android Studio 打开包含 `settings.gradle` 的根目录。也可使用 Git 获取完整工程。

```sh
git clone --single-branch --branch main https://github.com/youymim/Mojing.git
cd Mojing
```

- `app/` 包含 Compose 界面、原生手写视图、PDF 引擎、Room、DataStore、备份实现及测试。
- `core/` 包含 Kotlin 笔迹编解码、视口变换、空间索引和套索算法。
- `app/schemas/`、`app/src/androidTest/assets/` 分别保留数据库迁移结构与 PDF 测试文件。
- `gradle/wrapper/`、`gradlew` 提供构建入口。`tools/` 包含测试脚本，`docs/` 包含设计、使用指南和验收场景。

工程不包含签名私钥、个人笔记、本机 SDK 路径和构建缓存。第三方 PDF 库的许可和声明见 [notices](app/src/main/assets/notices)。

## 待开发与验证

- [x] 画布位置书签。
- [x] 画布缩略地图和区域命名。
- [x] PDF 连续滚动、分页、页面缩略图与书签。
- [x] 目录、原页文字选区与批注筛选。
- [x] 双页阅读、封面单列与页面管理（本地开发版）。
- [ ] 像素擦除、区域擦除、形状识别、直尺、快捷工具盘与多指手势。
- [ ] 多页纸本、草稿层、错题本、遮挡背诵、离线 OCR 与手写搜索。
- [ ] 备份加密、后台定时备份和旧副本轮换。
- [ ] 在小米平板 7S Pro 12.5 上实测手写延迟、拒掌、高刷新率、长时间发热与内存占用。

0.8.0 的 1001 页样本和复现步骤见[验证记录](docs/验证记录.md)。10 万笔测试覆盖空间索引。Android 10 隔离模拟器通过了双栏强停重开测试，但纯软件模拟下连续滚动严重卡顿。小米真机快速翻页、画布渲染和系统强停恢复仍需 [专项验收](docs/验收场景.md)。

## 工程构建

新对话接手先读 [AGENTS.md](AGENTS.md) 和 [项目进度](docs/PROJECT_STATUS.md)。运行 `python3 tools/next.py` 只显示下一版任务，无需粘贴整套历史需求。[各版提示词](docs/prompts/README.md) · [开发环境与缓存](docs/DEVELOPMENT.md) · [功能完成记录](docs/ROADMAP_STATUS.md)

Linux x86_64 可直接执行 `./check-env.sh` 检查，缺少工具时执行 `./setup.sh`。快速测试使用 `./build.sh test`，完整回归使用 `./build.sh full`，验签使用 `./build.sh verify previous.apk candidate.apk`。

[GitHub Actions 原版构建、环境审批与签名指南](tools/signing/README.md) · [查看运行记录](https://github.com/youymim/Mojing/actions/workflows/original.yml)

使用 JDK 17、Android SDK Platform 35、Build Tools 35.0.0 和 Android Studio Ladybug Feature Drop 或能加载 AGP 8.8.2 的更新版本。将 ANDROID_HOME 指向 SDK，或让 Android Studio 生成 local.properties。Gradle Wrapper 已包含。首次构建需要获取构建工具及 Maven 依赖，应用运行不需要网络。

```sh
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n cn.mojing/.MainActivity
```

发布目标为原版 `cn.mojing`。工程只生成此包名。自行编译的调试包使用本机证书，不能保证覆盖已发布版本。

Robolectric 首次执行会下载对应的 Android 框架测试库。连接一台可清空的测试设备后运行以下命令。设备测试创建自己的临时数据库、原件和 PDF。

```sh
./gradlew :app:connectedDebugAndroidTest
python3 tools/fixture.py /tmp/mojing-1001.pdf
adb push /tmp/mojing-1001.pdf /sdcard/Download/
```

### 两进程恢复验证

使用 JDK 17 和 Python 3。脚本单独创建临时测试库，启动一个写入进程，在事务未提交时强制终止该子进程，再使用另一进程验证已提交数据和未完成事务。Gradle 进程不会被终止。已有离线 Robolectric 资源时，可将 MOJING_ROBOLECTRIC 环境变量指向包含框架 JAR 的目录。

```sh
./gradlew :app:recoveryClasspath
python3 tools/check-process.py
```

Android 强停另用独立模拟器。先安装应用和 androidTest 两个对应的 APK，在开发机执行以下命令。脚本会创建测试资料并重开，禁止指向有个人资料的设备。

```sh
bash tools/check-recovery.sh emulator-5554
```

在上述专用双栏样本上，可单独检查真实编辑器的启动与笔迹恢复时间。普通设备回归默认跳过依赖该样本的两个测试。

```sh
adb -s emulator-5554 shell am instrument -w -r -e class cn.mojing.StartupDeviceTest -e mojingRecovery verify cn.mojing.test/androidx.test.runner.AndroidJUnitRunner
```

### 在模拟器抽查系统 PDF 渲染

连接独立的 Android 10 模拟器，先编译 debug APK，使用 JDK 17 和 SDK 35，设置 ANDROID_HOME。脚本将探针、APK 和测试 PDF 传到模拟器的临时目录，结束后清理。它直接调用应用内的分块和摘录方法，无需安装应用。每页通过后会输出页码。此检查不能替代设备安装和 UI 测试。

```sh
bash tools/check-render.sh emulator-5554
```

还可以直接在 Android 运行时比较同一对混合页面的原分块与省去空白行后的绘制结果，检查页缝、像素和缓存字节。先生成编译探针所需的类路径，再运行下列命令。

```sh
./gradlew :app:assembleDebug :app:recoveryClasspath
bash tools/check-rows.sh emulator-5554
```

### 独立校验导出副本

先运行上面的主机侧测试，再安装 Poppler 和 Python 3 的 Pillow。执行下列命令，比较四种页面旋转下的导出文字与校准点，并对照同一画布区域的 PNG 和单页 PDF。此步骤只供开发者测试，应用运行不依赖它。

```sh
python3 tools/check-export.py
# Linux 下先运行 :app:recoveryClasspath，再验证 1001 页混合样本
python3 tools/check-reading.py
```

## 数据与代码

- core 是独立 Kotlin/JVM 模块。每个样本 24 字节，依次为两个 Float64 坐标、Float32 压力和 Int32 毫秒。手写笔迹固定头 18 字节，依次为 MJIN、版本 1、笔种编号、Int32 ARGB、Float32 宽度、Int32 数量。尾部 UInt32 为前序数据的 CRC32。字节序为大端。连续笔画每到 60000 点分段。PDF 同次落笔的片段一起撤销。文字标记使用同样的头结构，版本 2，类型 0 至 2 分别代表高亮、下划线、删除线。每四点为一个按阅读方向排列的四边形。
- app 使用 AndroidView 承载两个原生 View，底层缓存可见矢量分块的绘制指令，前层只画进行中的笔迹。空间网格以 256 个世界单位分桶。相机范围外的空白不会分配位图。
- PDF 使用只读描述符、单协程和 256 像素的阅读分块，缓存大小受应用堆限制。缩放时根据当前可见面积选择精度。导入原件位于 files/originals。数据库名为 mojing.db。Room 结构见 app/schemas。偏好由 Preferences DataStore 保存。
- Android PdfRenderer 负责阅读分块和摘录。离线导出与文字处理使用 PdfBox-Android 2.0.27.0，采用 Apache 2.0 许可证，声明及许可在 app/src/main/assets/notices。项目未打包公钥加密组件。密码文档仅在本地解锁阅读，不能提取或编辑。发行前应复核解析库更新和安全公告。
- 操作历史与笔迹写入同一个 Room 事务。已完成的手写操作排队写入，有极短的未提交窗口。摄像机状态延迟 350 毫秒写入，结束手势、暂停及退出编辑器时主动提交。系统回收进程后尝试恢复最近未关闭的文件。数据损坏会显示错误，不执行自动清库。文件摘要在导入时生成，尚无定期巡检。
- 套索分批读取相交区域的可编辑对象，按轮廓和组合关系确定选区。Room v12 沿用 objectKey 保留标识，跨层历史由 batch 关联。变换记录的 priorIds 对应原始笔迹，ids 对应新笔迹。Room v4 把历史归属到文档、页面、图层，重新打开时保留所有已提交操作。画布图层由后向前排序，三个独立空间索引分别存放当前层下方、当前层和当前层上方的可见笔迹。
- 参阅 [设计与实施](docs/设计与实施.md)、[验收场景](docs/验收场景.md) 和 [验证记录](docs/验证记录.md)。
