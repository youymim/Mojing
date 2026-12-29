# 墨境 · 新对话从这里开始

## 1.4.8（33）反馈修复

先看[十一项反馈、入口对照与验收方法](1.4.8用户反馈.md)。新建笔记使用多页模板，旧自由笔记继续按原坐标打开。升级前备份到应用外。[原版签名测试版 1.4.8（33）](https://github.com/youymim/Mojing/releases/tag/v1.4.8) 已发布，签名源码 [2c525c7](https://github.com/youymim/Mojing/commit/2c525c7fa7c3fb1a975829c978e4cd2bd6fe859f)。见[发布核验](验证记录.md#148-原版发布核验)及[当前进度](PROJECT_STATUS.md)。

[下载 1.4.8 原版签名 APK](https://github.com/youymim/Mojing/releases/download/v1.4.8/Mojing-1.4.8.apk) · [备用直链](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-1.4.8.apk) · [源码 ZIP](https://github.com/youymim/Mojing/releases/download/v1.4.8/Mojing-1.4.8-src.zip) · [SHA-256](https://github.com/youymim/Mojing/releases/download/v1.4.8/SHA256SUMS)

## 1.4.7 与此前记录

**[1.4.7 原版签名测试版](https://github.com/youymim/Mojing/releases/tag/v1.4.7)（32）已发布** · 从 [51f6c73](https://github.com/youymim/Mojing/commit/51f6c73649b49012a97aa504c76fce79def66276) 之后的 main 继续，下一版版本码至少 33。先看[进度](PROJECT_STATUS.md)、[签名与发布交接](HANDOFF.md)及[已知限制](ROADMAP_STATUS.md)。保留平板原版与隔离测试版，后续按实际使用反馈处理。

[下载 1.4.7 原版签名 APK](https://github.com/youymim/Mojing/releases/download/v1.4.7/Mojing-1.4.7.apk) · [备用直链](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-1.4.7.apk) · [源码 ZIP](https://github.com/youymim/Mojing/releases/download/v1.4.7/Mojing-1.4.7-src.zip) · [SHA-256](https://github.com/youymim/Mojing/releases/download/v1.4.7/SHA256SUMS)

以下保留历史开发记录。

**历史开发 1.4.6（31）** · 先看[当前进度](PROJECT_STATUS.md)、[内存与等待](性能基线.md)及[现场验证](验证记录.md)。

**历史开发 1.4.5（30）** · 笔尖悬停快捷盘。先看[当前进度](PROJECT_STATUS.md)与[检测范围](验证记录.md)。

**历史开发 1.4.4（29）** · 查看[当前进度](PROJECT_STATUS.md)与[设备复核](验证记录.md)。标准笔键和厂商手势分开验收。

**历史开发 1.4.3（28）** · 先查看[当前进度](PROJECT_STATUS.md)、[真机数据](验证记录.md)和[历版清单](ROADMAP_STATUS.md)。平板原版与测试安装分开，勿用调试 APK 覆盖原版。

**历史开发 1.4.2（27）** · 大画布加载与小米平板复核。先读[当前进度](PROJECT_STATUS.md)、[验证记录](验证记录.md)和[持续清单](ROADMAP_STATUS.md)。设备测试使用隔离安装，原版仍为 0.14.0。

**历史开发 1.4.1（26）** · 完善混排 PDF 与倾斜图片识别、分式和矩阵校对、擦除恢复、录音定位与图谱搜索。继续按[当前进度](PROJECT_STATUS.md)、[验收场景](验收场景.md)和[验证记录](验证记录.md)复核。仅本地提交，原版仍为 0.14.0。

**历史开发 1.4.0（25）** · 录音回放、公式识别、知识图谱与总验收。见[当前进度](PROJECT_STATUS.md)、[验证记录](验证记录.md)、[持续清单](ROADMAP_STATUS.md)。原版仍为 0.14.0，调试 APK 不能覆盖原版。

**历史开发 1.3.0（24）** · 练习卷、学习计时和局部放大书写。见[当前进度](PROJECT_STATUS.md)、[验证记录](验证记录.md)、[持续清单](ROADMAP_STATUS.md)。原版仍为 0.14.0，调试 APK 不能覆盖原版。

**历史开发 1.2.0（23）** · 离线 OCR、扫描件和手写检索。见[当前进度](PROJECT_STATUS.md)、[验证记录](验证记录.md)、[持续清单](ROADMAP_STATUS.md)。原版仍为 0.14.0，调试 APK 不能覆盖原版。

**历史开发 1.1.0（22）** · 草稿层、错题本与遮挡背诵。见[当前进度](PROJECT_STATUS.md)、[验证记录](验证记录.md)、[持续清单](ROADMAP_STATUS.md)。原版仍为 0.14.0，调试 APK 不能覆盖原版。

**历史开发 1.0.0（21）** · 核心版验收与兼容性候选。见[当前进度](PROJECT_STATUS.md)、[验证记录](验证记录.md)、[持续清单](ROADMAP_STATUS.md)。原版仍为 0.14.0，调试 APK 不能覆盖原版。

**历史开发 0.19.0（20）** · 小米平板书写性能与资源管理。见[当前进度](PROJECT_STATUS.md)、[验证记录](验证记录.md)、[持续清单](ROADMAP_STATUS.md)。原版仍为 0.14.0，调试 APK 不能覆盖原版。

新对话优先读 [AGENTS.md](../AGENTS.md) 和 [项目进度](PROJECT_STATUS.md)，执行 `python3 tools/next.py`。本文保留历史交付与证据，按需阅读。[环境指南](DEVELOPMENT.md) · [版本目录](prompts/README.md)

**[0.14.0 原版测试版](https://github.com/youymim/Mojing/releases/tag/v0.14.0)（15）已发布**。签名源码 [fbddc60](https://github.com/youymim/Mojing/commit/fbddc604959049fe18cfb6e07c341dada9c59347)，Room v11、归档 v11、InkCodec v5。见[签名和升级核验](验证记录.md#互链版发布核验)。本版已包含 0.13.0 画布里程碑，未单独发布 0.13.0 安装包。0.14.0 继续作为原版升级基线。后续各版本在本地开发，每版一次本地提交并保留独立完整 APK。全部功能完成后再统一推送，原版签名仅由所有者审批。保留各版未结项。

**历史开发 0.18.0（19）** · [加密、备份、纸本与书写工具](联动与备份.md) · [交接入口](HANDOFF.md) · [回归记录](验证记录.md)。Room 与归档 v13，InkCodec v5。未申请原版签名，不能把本地调试包用于原版覆盖升级。

> 接手 https://github.com/youymim/Mojing 的 main，先读 docs/START_HERE.md，按需查关联章节。用简体中文，保留本地改动，直接续做并验证。无需回看聊天记录，禁止索要或公开私钥、密码及用户笔记。

## 只维护原版「墨境」 cn.mojing

沿用 main 最新功能，保留画布导出和位置书签。0.5.0 为历史下载包，升级检查以最近一次成功签名的原版为准。后续开发和发布均省略 `mojingParallel`，不回退源码，不再发布预览版，也无需预览版密钥。

新对话只需仓库地址。开发、编译和测试使用本机调试签名，不需要个人交接包、签名私钥、密码或笔记备份。交付升级包优先使用 [Mojing Original](https://github.com/youymim/Mojing/actions/workflows/original.yml)。见[一次性配置和审批下载](../tools/signing/README.md)。先查最近成功的 sign 任务和签名产物，若环境未配置则仅构建，由持有人在可信本机签名。审批须由持有人本人操作。再用下方脚本与已发布原版 APK 对照。未经核验不得宣称能覆盖安装。

[首次云端签名成功](https://github.com/youymim/Mojing/actions/runs/50274491565)（d5df9e6，原版 0.6.0，versionCode 6）。构建、本人审批、签名、原版证书校验和上传均通过。[原版 0.7.0 签名成功](https://github.com/youymim/Mojing/actions/runs/50277267218)（203750b，versionCode 7），已核对 0.5.0、0.6.0 原版签名与版本递增。该版已由 0.8.0 接续。无需重复配置或传密钥。真机覆盖与数据迁移仍待验证。工作流只手动触发，勾选签名之前先确认 mojing-original 环境已配置。禁止自动批准或降低保护要求。

## 0.14.0 历史交接

[下载原版 0.14.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.14.0.apk) · [0.14.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/fbddc604959049fe18cfb6e07c341dada9c59347.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.14.0)

[本人审批与签名](https://github.com/youymim/Mojing/actions/runs/52051077924)。0.12.0 → 0.14.0 已在隔离 Android 10 模拟器验证。APK SHA-256 为 `dea4c95d7837919281e31252a3a129ce449d35104e6c72a542c70a7ea2442ba8`。见[互链与导图](联动与备份.md#对象互链与导图)、[持续清单](ROADMAP_STATUS.md)和[实机复核步骤](验收场景.md#跨库引用和思维导图)。

## 0.12.0 历史进度

[下载原版 0.12.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.12.0.apk) · [0.12.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/e6b3372034f7e4bb9a710b821a45539a5b3039ea.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.12.0)

[本人审批与签名](https://github.com/youymim/Mojing/actions/runs/51964403478)。版本码 13，已复核下载、源码、证书和 Android 10 的 0.11.0 → 0.12.0 覆盖安装。APK SHA-256 为 `24db4542e44cf206ff7379dc51013145feff7ca2e27a45dc2438913178590d0a`。见[混合编辑](联动与备份.md#混合编辑)、[逐项证据](ROADMAP_STATUS.md#0120--图片文本便签与混合编辑)与[设备复核](验收场景.md#0120-设备复核)。

## 0.11.0 历史进度

[下载原版 0.11.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.11.0.apk) · [0.11.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/df8524bb1043cbae7a3062fdbccda7b28602f3d8.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.11.0)

[本人审批与签名](https://github.com/youymim/Mojing/actions/runs/51936984569)。已核对原版证书、版本递增、下载摘要、源码内容和 Android 10 模拟器覆盖升级。APK SHA-256 为 `65d920fda39c43c2ace31b39b78641b67665447cafc4fb3572b0d16d0d179493`。

版本码 12，升级基线 0.10.0。见[图形说明](联动与备份.md#智能形状与直尺)、[逐项证据](ROADMAP_STATUS.md#0110--智能形状与直尺)与[设备复核](验收场景.md#0110-设备复核)。

## 0.10.0 历史进度

[下载原版 0.10.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.10.0.apk) · [0.10.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/4b4ff4ff921b1dc0028e4d5c64e8bf2b94c09b19.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.10.0)

[本人审批与签名](https://github.com/youymim/Mojing/actions/runs/51895552655)。已核对原版证书、版本递增、下载摘要、源码内容和 Android 10 模拟器覆盖升级。APK SHA-256 为 `3e44faa8f9f283ed214ba4a16f44d10907323c7aa07c201c038f3a36fa91558d`。

版本码 11，升级基线 0.9.0。见[笔触与橡皮](联动与备份.md#笔触与橡皮)、[逐项证据](ROADMAP_STATUS.md#0100--专业笔触橡皮擦与多指手势)和[回归记录](验证记录.md#笔触与橡皮回归)。保留原版签名与调试设备隔离。新写出的归档 v7 须用 0.10.0 或更新版本恢复。

## 0.9.0 历史进度

[下载原版 0.9.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.9.0.apk) · [0.9.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/53b5214f82b48b74418069dcc9fc5c6c213f7e45.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.9.0)

[签名工作流](https://github.com/youymim/Mojing/actions/runs/50825374169) 由 youymim 本人审批。已核对原版 9 → 10 版本递增、证书、权限、16 KiB 对齐、源码和长期下载摘要。Android 10 隔离模拟器[覆盖安装与重开](验证记录.md#文字版发布核验)通过。真机安装前保留旧版备份。新版归档可读 v1 至 v5，写出 v6。见[持续清单](ROADMAP_STATUS.md)和[设备复核](验收场景.md)。

## 0.8.1 历史进度

[工作流 50651829514](https://github.com/youymim/Mojing/actions/runs/50651829514) 已完成持有人审批和签名。Room v6、归档 v5 不变。原版 8 → 9 的隔离模拟器升级结果见[验证记录](验证记录.md#原版签名与升级)。

[下载原版 0.8.1 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.1.apk) · [0.8.1 完整源码 ZIP](https://github.com/youymim/Mojing/archive/0e2f08e6fcb47e613c74935ad0a7a23b03cb8187.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.8.1)

## 0.8.0 历史进度

原版 0.8.0（8）已作为测试版发布。签名提交为 [64ce09a](https://github.com/youymim/Mojing/commit/64ce09a)，[工作流 50326095526](https://github.com/youymim/Mojing/actions/runs/50326095526) 已通过本人审批、签名、验签与升级预检。

[下载原版 0.8.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.0.apk) · [0.8.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/64ce09a89c07e53c84d2b391d96c7c56d81c8545.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.8.0)

[持续清单](ROADMAP_STATUS.md)按编号列出实现、证据和欠项，[验证记录](验证记录.md)与[更新日志](更新日志.md)分别记录测试与用户操作。Room v6 新增阅读模式与 PDF 书签，归档 v5 保留旧格式读取。签名、下载和安装升级必须分别记录。已成功签名的版本不得重复发布。

## 0.7.0 历史进度

- 先检查 `git status -sb`、`git fetch origin`、`git log -1 origin/main`，有分歧先核对。应用基线 [v0.6.0 · 3e92c42](https://github.com/youymim/Mojing/tree/v0.6.0)，后续新增原版构建、签名工作流和配置工具。若已有更新，以实际提交和用户最新要求为准。
- 仅 Android 平板，重点为小米平板 7S Pro 12.5。全离线，不申请网络权限。Kotlin、Compose、Room，保留矢量笔迹、独立视口、PDF 原件与批注分离。数据安全、书写连续性、稳定性优先。
- 已有资料库、自动保存、手写、PDF 批注、无限画布、双栏拖拽摘录与双向定位、图层、套索、本地备份恢复。0.6.0 已实现画布选区导出 PNG 和单页 PDF。范围与代码入口见 [交接第 4 至 6 节](HANDOFF.md)。
- [0.7.0（versionCode 7）](https://github.com/youymim/Mojing/commit/daaed75) 已开发画布位置书签，支持新建、跳转、改名、删除，笔记和双栏画布均可使用。Room v5，归档 v4 兼容旧版 v1 至 v3。连续滚动已在 0.8.0 接入。其他任务见 [第 7 节](HANDOFF.md)。
- JDK 17、SDK 35、Build Tools 35.0.0。运行 `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug`，Windows 使用 `gradlew.bat`。基线 7 + 23 项主机测试。详见 [验证记录](验证记录.md)。真机强停恢复、旋转导出、拒掌、144 Hz、长时负载与十万笔整机流畅度仍待验证。

## 已发布版本对照（预览版仅供历史核对）

| 已发布 APK | 包名 | versionCode | 构建参数 | 签名证书 SHA-256 |
|---|---|---|---|---|
| [墨境 0.14.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.14.0.apk) | cn.mojing | 15 | 仅原版 | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境 0.12.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.12.0.apk) | cn.mojing | 13 | 仅原版 | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境 0.11.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.11.0.apk) | cn.mojing | 12 | 仅原版 | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境 0.10.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.10.0.apk) | cn.mojing | 11 | 仅原版 | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境 0.9.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.9.0.apk) | cn.mojing | 10 | 仅原版 | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境 0.8.1](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.1.apk) | cn.mojing | 9 | 仅原版 | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境 0.8.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.0.apk) | cn.mojing | 8 | 仅原版 | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境 0.7.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.7.0.apk) | cn.mojing | 7 | 完全省略 mojingParallel | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境 0.5.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.5.0-debug.apk) | cn.mojing | 5 | 完全省略 mojingParallel | `52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1` |
| [墨境·预览 0.6.0](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.6.0-preview.apk) | cn.mojing.preview | 6 | -PmojingParallel | `a33e3fd9ca076a1c72d75154a39a75774d38a62386060ce73d9593867ba77de3` |

两个应用各有数据库。先分别在设置中「备份资料库」，将 .mojing 文件复制到应用外。跨包使用「恢复备份或导入工程」生成副本，核对 PDF、笔迹和链接。不要卸载、清数据或降级。详见[操作指南](联动与备份.md)。[APK 文件校验值](https://github.com/youymim/Mojing/blob/downloads/SHA256SUMS)和上表证书指纹用途不同。

## 每次交接之前

1. 对照最新发布包，确认目标包名、证书、版本号。当前构建配置只保留原版。新环境自动生成的 debug.keystore 通常不能覆盖升级。缺签名材料时照常开发测试，交给持有人在本机签名，明确标注未验证的升级路径。
2. 持有人在仓库外保存原版的加密密钥库和别名，密码单独存入密码管理器。用备份实际签一个测试包并验签。不得将密钥、口令或个人资料库放进源码、聊天或发布附件。
3. 发布前递增版本，先确认待签 APK 来自可信源码。持有人可在本机执行以下命令，密码按提示输入。将文件名和别名替换为对应版本的值。第二条命令仅需公开 APK 和 Python 3.9+，可独立运行。

```sh
apksigner sign --ks signing.p12 --ks-key-alias ALIAS --out update.apk candidate.apk
python3 tools/check-update.py previous.apk update.apk
```

4. 检查通过后，在隔离测试设备安装旧版、写入样本、备份、覆盖安装、重启、核对数据并试恢复。脚本只检查签名有效性、证书、包名和版本递增，不能替代实测。
5. 更新此页、验证记录及下载说明，记录提交、测试结果、未提交改动与下一项任务。核对远端源码和下载文件摘要。区分已验证、待实测、需持有人保管三类事项。若有仅存在于临时环境的必要文件，先说明并完成移交，再建议换对话。
