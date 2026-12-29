# 从新环境开始开发

## 1.4.7 · 发布基线

原版签名测试版为 [1.4.7（32）](https://github.com/youymim/Mojing/releases/tag/v1.4.7)，下一版版本码至少 33。tools/delivery.py 固定使用[下载提交](https://github.com/youymim/Mojing/tree/e1f67f04bcf2d0dcc5b7fc640639140f212a8fca)的签名包作对照。发布后同步更新 PREVIOUS、PREVIOUS_SHA 和 DOWNLOADS，保留历史包。见[验签与升级范围](验证记录.md#原版签名测试版发布核验)。

## 1.4.7 · GitHub 测试环境修复

应用 JVM 测试按测试类隔离进程，最多并发两个。不要在本机额外覆盖 forkEvery。复现界面组合时，在仓库根运行以下命令。

~~~sh
./gradlew :app:testDebugUnitTest --tests '*ActivitySmokeTest' --tests '*LibrarySelectionTest' --tests '*ToolKitTest' --rerun
~~~

两个 Actions 构建均由 Gradle 的 prepareTestFrameworks 先准备 Robolectric 4.14.1 所需的 Android 14 和 15 框架。使用 Maven Central，下载失败或摘要不符则换用 Google 镜像。通过 SHA-256 校验后才替换缓存，原版工作流沿用现有 Maven 缓存目录。独立 PDF 和进程恢复检查通过 recoveryClasspath 导出的 host-robo-dir.txt 复用该目录。下载只用于构建机上的测试，不进入应用或签名任务。

手动准备可运行 python3 tools/robo_cache.py .mojing/robo。加 --offline 仅核验，缺少或损坏时直接失败。升级 Robolectric 或测试 SDK 时同时核对版本、官方制品摘要和两条工作流。测试工具自检使用 python3 tools/test_dev.py。

## 1.4.7 知识图谱

运行 NetworkTest 验证五万条引用的 Room 检索，另用 python tools/check-graph.py 按 Room v15 表和索引定义检查非连续行号下的结果、顺序和查询步数。后者只对照 SQL，场景包含全库、从起点查和从终点反查。

## 1.4.6 视口复核

GestureTest.denseBoardWindowDropsDistantRowsAndReloadsOnReturn 检查 523 笔的边缘、切换与回返。MixedTest 检查排序与范围。EnduranceDeviceTest 的 waits 统计每 20 笔平移缩放后等待 Session 就绪的耗时，其中包含待写队列，与物理笔尖延迟分开报告。

## 1.4.5 悬停复核

HoverDeviceTest 只在独立 testOnly 包中显式传入 -e mojingHover synthetic 时运行。自动生成空白画布，覆盖默认关闭、移动重新计时、持续停留只触发一次、取消和鼠标过滤。合成悬停与真人操作须分开报告。

## 1.4.4 手写笔检测

PenProbeDeviceTest 仅供人工协作。用专门的 testOnly 隔离目标，指定类和 -e mojingPen manual。默认跳过，原版包名强制跳过。五分钟内按画面完成六步，结束后还原窗口回调。不保存轨迹、坐标或文本。不要使用全局输入监听。用 GestureTest 和 ToolKitTest 复核标准按键和映射，用 StudyTest 复核时间索引。

## 1.4.3 内存对照

用 EnduranceDeviceTest 的 isolated 模式加 mojingSampleSeconds=90，只在测试包上运行。每轮重新生成十万笔，另每五秒对该包执行 dumpsys meminfo，记录 Java Heap、Native Heap、Graphics 和 TOTAL PSS。外部采样包含准备和结束，内部采样仅在书写区间。比较写入笔数与核实总行数，分开报告峰值和中位数。隔离包与常规构建共用输出目录，归档前须重建常规包并确认包名、版本、签名与对齐。

回归关注 CutTest、StudyTest、PracticeTest、NetworkTest 和 tools/check-viewport.py。瞬时预览仅覆盖不透明短笔迹，抬笔后必须保留原矢量轮廓。

## 1.4.2 画布与设备复核

执行 `python tools/check-viewport.py` 比较相同 SQLite 库上的两种空间查询，同时校验完整排序结果。运行 `python tools/performance.py --endurance-log 路径` 读取长测日志，工具不会连接设备。对照测试需用同一次 `-PcompareInk` 构建的目标和测试 APK，避免运行时 AndroidX Core 版本不匹配。普通构建和发布不启用该参数。

## 1.4.1 复核

全量主机构建后检查测试 XML、包内资源与三种 APK。独立运行 test_dev、test_delivery、test_performance、performance、check-ocr-package、check-matrix、check-practice、check-editable、check-notebook、check-export、check-process 和 check-reading 的 Python 脚本。见[验证记录](验证记录.md)。带 `-PcompareInk` 的测试变体另行构建，命令见[性能基线](性能基线.md)。默认测试包不含这组依赖。设备要求见[验收场景](验收场景.md)。

## 1.4.0 本地验证

全量测试后运行 `python tools/check-matrix.py`、`python tools/check-practice.py` 和 `python tools/check-ocr-package.py`。公式样本复现与录音行为见[录音与图谱](录音与图谱.md)。

## 1.3.0 本地验证

全量主机测试后运行 `python tools/check-practice.py`，依赖 pypdf、Pillow 及 Poppler。样本使用蓝色题干和红色答案。用原有 check-export、check-reading 和 check-ocr-package 覆盖历史功能。

## 1.2.0 本地验证

使用 JitPack 固定 Tesseract4Android 4.9.0。完整检查增加 `python tools/check-ocr-package.py` 核对 Debug 与未签名 Release 的模型哈希和 64 位 ELF 对齐。可选主机评测依赖 tesserocr 和 Pillow，步骤见[模型记录](离线识别.md)。

## 1.1.0 本地验证

定向运行 `./gradlew :app:testDebugUnitTest --tests '*StudyTest' --tests '*GestureTest' --tests '*MigrationTest' --tests '*ArchiveTest' --tests '*PagePlanIntegrationTest'`，确认 schemas 中保留 v13 与 v14。

## 1.0.0 本地验证

完整检查增加 `python tools/test_performance.py`、`python tools/test_delivery.py`、`python tools/performance.py` 和两项独立 PDF 检查。Linux 的 `./build.sh full` 也需要 pypdf。使用 `python tools/delivery.py` 可在本地预览发布说明。参阅[兼容矩阵](兼容矩阵.md)。

## 0.19.0 本地验证

用 `./gradlew :core:test --rerun` 后运行 `python tools/performance.py`，核对十万条矢量笔迹共 503064 次命中。脚本默认仅解析本地 XML，见[性能基线](性能基线.md)。

## 0.15.0 至 0.18.0 本地构建与测试

保留 SDK 34 时可并行安装 SDK Platform 35 与 Build Tools 35.0.0。使用 JDK 17、Gradle 8.10.2，设置 JAVA_HOME、ANDROID_HOME 和 GRADLE_USER_HOME。Windows 在仓库根目录执行以下命令。独立检查需要 Poppler、Pillow、pypdf，离线框架目录按下文指定并给 Gradle 加上 `-I tools/robo.gradle`。

```powershell
$env:PYTHONUTF8 = '1'
python tools/next.py
python tools/test_dev.py
.\gradlew.bat :core:test :app:testDebugUnitTest :app:recoveryClasspath :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease
python tools/check-process.py
python tools/check-export.py
python tools/check-editable.py
python tools/check-notebook.py
python tools/check-reading.py
```

应用测试隔离已写入 app/build.gradle，旧版用于覆盖进程设置的初始化脚本应停用。Linux 运行 `./build.sh full` 后另执行 `python3 tools/check-editable.py` 和 `python3 tools/check-notebook.py`。

0.18.0 恢复测试可定向运行 `./gradlew :app:testDebugUnitTest --tests "*BackupFlowTest" --tests "*RecoverySuiteTest" --tests "*ProcessRecoveryTest"`。用模拟的密钥提供方做主机测试，Android Keystore 实机验证使用独立测试安装。

0.16.0 的工具栏定向回归可用 `./gradlew :app:testDebugUnitTest --tests "*ToolKitTest" --tests "*ActivitySmokeTest"`。这会替换应用主机测试报告，完成后应重新运行全套任务。

本地批次开发保留 PROJECT_STATUS 中的原版和原版版本码，另写本地版本字段。next.py 会校验本地版本与源码一致且高于原版。仅在上一里程碑完成后推进下一版本。

## 0.14.0 合并回归

0.14.0（15）为当时的原版升级基线。签名、产物回读和覆盖安装结果见[发布核验](验证记录.md#互链版发布核验)。

按 0.12.0 → 0.14.0 跳版验证，保留 Room 9、10、11 的 schema。定向运行 `./gradlew :app:testDebugUnitTest --tests '*NetworkTest' --tests '*ActivitySmokeTest' --tests '*ProcessRecoveryTest' --tests '*MigrationTest' --tests '*ArchiveTest'`。再跑 `./build.sh full`。检查 app/build/verification 下的 board-map.png、board-diagram.png、diagram.png 与 diagram.pdf。设备回归只用隔离空白模拟器。

## 画布导航回归

用 `./gradlew :app:testDebugUnitTest --tests '*BoardMapTest' --tests '*BoardExportTest' --tests '*MigrationTest' --tests '*ArchiveTest'` 检查边界、隐藏层、导出和迁移，再运行完整构建。保留 Room 10 schema 以验证后续跳版升级。

## 0.12.0 混合编辑回归

**云机资源**　8 GiB 云机可为本次构建设置 `GRADLE_OPTS="-Dorg.gradle.jvmargs=-Xmx1650m -Dorg.gradle.workers.max=1"`，避免 Kotlin 重编译与软件模拟器同时争用内存。先让隔离模拟器完成启动，确认 adb 能稳定读取属性。PdfEdgeDeviceTest 的整页预取断言需要容纳 27 个 256 × 256 ARGB 块。缓存预算取堆的七分之一与 48 MiB 的较小值，测试设备宜给应用至少 64 MiB 堆。若超时，先看错误中的 heap、tiles、opens 和 inserts，区分容量限制与渲染未完成。

- 用 JDK 17、SDK 35 执行 `./build.sh full`。定向测试可用 `./gradlew :app:testDebugUnitTest --tests '*MixedTest' --tests '*TextLayerTest' --tests '*ActivitySmokeTest' --tests '*MigrationTest'`。完整导出检查依赖全套测试生成的文件。
- 检查 `app/build/verification/mixed.png`、`mixed.pdf` 和 `mixed-page.pdf`，用 `python3 tools/check-export.py` 从 Poppler 独立栅格核对方向和透明区域。隔离设备执行 `./gradlew :app:connectedDebugAndroidTest`。
- 保留 Room v8、v9 的 schema 和旧归档样本。迁移与回滚使用合成库。大选区测试在第 64 次插入后抛出取消异常，再检查历史和每个可见 ID。真机压力与原版签名升级见[验收场景](验收场景.md#0120-设备复核)。

## 0.11.0 图形回归

先跑 `./gradlew :core:test`，再跑 `./gradlew :app:testDebugUnitTest --tests '*GestureTest' --tests '*ActivitySmokeTest' --tests '*ArchiveTest' --tests '*CutTest'`。完整验证用 `./build.sh full`。ActivitySmokeTest 在 app/build/verification 生成 shape.png。tools/check-export.py 独立栅格化四个方向的 PDF 与画布，检查旋转矩形、椭圆和旧内容。另在隔离设备运行 `./gradlew :app:connectedDebugAndroidTest`。见[复测场景](验收场景.md#0110-设备复核)。

## 0.10.0 构建与回归

先运行 `./check-env.sh` 和 `./build.sh test`。不要同时在同一构建目录运行不同版本的 Kotlin 编译任务。局部调试可执行 `./gradlew :core:test :app:testDebugUnitTest --tests 'cn.mojing.CutTest' --tests 'cn.mojing.GestureTest'`。提交前执行 `./build.sh full`，由 Poppler 和 Pillow 对比切割后的透明孔洞、边缘与叠色。进程恢复检查使用已提交切割与未提交撤销，源码样本见 ProcessRecoveryTest。独立调试设备和原版签名升级设备应隔离。见[验证记录](验证记录.md#笔触与橡皮回归)。

在仓库根目录运行。新对话先看 [AGENTS.md](../AGENTS.md) 和 [项目状态](PROJECT_STATUS.md)，无需读完整历史。

```bash
python3 tools/next.py
./check-env.sh
./setup.sh
./build.sh test
```

已有完整工具链时可以省略 setup。只读检查不会安装或启动模拟器。脚本适用于 Bash、Python 3.9+、Linux x86_64，建议预留 8 GB 空间。Windows 原生 Android Studio 工程保留原有 [Gradle Wrapper 入口](../README.md#工程构建)，也可用 WSL2 配合 Linux SDK，勿混用两套二进制文件。

## 选择命令

| 命令 | 范围 |
|---|---|
| `python3 tools/next.py` | 核对版本，仅读取一个版本的任务、入口和验收。基线不一致时停止，保护在途开发 |
| `./check-env.sh` | 报告 JDK、SDK、Gradle 缓存路径和扩展依赖，缺少 JDK 或 SDK 时返回 1。不会尝试网络 |
| `./setup.sh` | 复用或补齐 JDK 和 SDK，启动固定版本 Gradle，首次应用构建时再解析项目依赖 |
| `./build.sh test` | core 与 app 的主机测试 |
| `./build.sh debug` | 主机测试、调试包和 Android 测试包，不安装到设备 |
| `./build.sh release` | 主机测试、未签名 Release |
| `./build.sh` | 默认 all，合并 debug 和 release |
| `./build.sh full` | all 加独立进程恢复、四旋转导出、画布 PNG/PDF 及 1001 页阅读样本检查 |
| `./build.sh verify previous.apk candidate.apk` | 离线对比已签名原版的证书、包名、版本递增、16 KiB 对齐与联网权限。路径相对仓库根目录，不能替代设备安装 |
| `python3 tools/test_dev.py` | 不联网的流程自检，覆盖版本交接、完整性、工具检测和保护条件 |

调试包和未签名包均不能直接覆盖用户设备上已发布的墨境。签名只按[现有发布流程](../tools/signing/README.md)操作。产物目录为 app/build/outputs/apk/。连接隔离设备后的测试另见 README，默认脚本不会执行 adb 写入。

## 工具与缓存

- 需要 curl、tar、unzip。优先复用 JAVA_HOME、JAVA_HOME_17_X64、本地缓存和系统 JDK 17。无适配 JDK 时下载固定版本 Temurin 17 并校验 SHA-256。SDK 依次采用 local.properties 的 sdk.dir、ANDROID_HOME、ANDROID_SDK_ROOT、缓存和常用 Linux 路径。若本地路径过期请由持有人修正，脚本不改写配置文件。
- 缺少组件时，使用 sdkmanager 补装 Platform 35、Build Tools 35.0.0 或 platform-tools。缺少 sdkmanager 时校验并解压 Google 命令行工具。只在受信任机器上使用有写权限的 SDK 路径。首次使用新 SDK 可能需要本人阅读并接受 Google 许可，无人值守环境应预先准备已获许可的 SDK。拒绝时停止，不自动代签。
- 默认工具目录是已忽略的 .mojing/。需要跨多个检出目录复用时，在运行所有命令前把 MOJING_HOME 指向同一个可信、可写的持久目录。GRADLE_USER_HOME 优先，否则复用现有 ~/.gradle，或使用工具目录中的 gradle-home。自动化不会复制个人主目录、上传口令或清理已有数据。可设置 MOJING_GRADLE 为已验证的 Gradle 8.10.2 可执行文件路径。默认使用仓库 Wrapper 与固定校验值。
- 云端只读主目录使用工具目录中的 user。存在 Codex 代理标记时为 Java 传入无凭据的代理主机与端口，沿用系统证书校验。不要将本机代理、私有证书、个人工具绝对路径提交到 Git。工具依赖均需开发环境联网下载，应用保持离线。
- full 需要 Poppler 的 pdftotext 和 pdftoppm，以及当前 Python 的 Pillow。例如 Debian 可使用发行版的 poppler-utils 和 python3-pil，或在已有虚拟环境中安装 Pillow。普通构建不需要这些额外组件。
- 断网开发前先运行一次联网构建以准备插件和 Maven 依赖。将 MOJING_ROBOLECTRIC 指向可信的离线框架目录（或放到工具目录下的 robo/），当前使用 android-all-instrumented-14-robolectric-10818077-i7.jar 和 android-all-instrumented-15-robolectric-12650502-i7.jar。运行 `MOJING_OFFLINE=1 ./build.sh full`。无缓存时不会代为下载。缺少依赖时先恢复网络或补充离线目录。
- 新云实例不保证继承本地磁盘。GitHub Actions 的 build 任务独立缓存 Wrapper 发行包、Gradle 模块及 Robolectric 测试依赖。键依据系统、架构、JDK 主版本和构建文件摘要生成，依赖更改或缓存淘汰后重新拉取。缓存不包含私钥、init 脚本、gradle.properties、APK 或项目输出。签名任务不恢复缓存。更改工作流后重新核对 tools/signing/setup.ps1 中的 workflowHash，已配置的环境无需重复配置。

## 交接约定

更新版本时同时维护 PROJECT_STATUS.md 的当前原版、当前版本码、下一版本和目标链接。若正在开发时脚本提示版本冲突，先核对实际工作树、发布标签和签名记录。不要为通过检查擅自改回源码版本。补丁发布也会消耗版本码，使用已发布最大值加一或更高。按需更新 ROADMAP_STATUS.md 中对应条目和历史测试证据。

## 0.9.0 构建与回归

新云环境按上方顺序执行 check-env、setup 和 test。首次 SDK 许可由使用者阅读并确认后安装。使用 Temurin 17、SDK 35、Build Tools 35.0.0 和 Gradle 8.10.2。需要重建合成文字样本时，在根目录运行 `python3 tools/text-fixture.py`，再执行 `./build.sh full`。本版新增 Room 7.json、迁移冲突回滚、分栏与字形坐标、手柄拖选、摘录改写、标记历史和四旋转文字像素检查。结果见[本版验证](验证记录.md#原页文字回归)。

## 0.8.1 环境改造记录

- 以 0.8.1（9）为基线，0.8.0 → 0.8.1 对照通过，包名、签名、版本递增及 16 KiB 对齐检查通过。未变更应用源码、数据库、包名或版本码。
- 本地 JDK 17、SDK 35 运行 10 项 core 和 35 项应用主机测试。调试包、设备测试包和未签名 Release 均构建成功。开发工具另有 8 个离线自检。单独导出干净工作树，确认离线缺工具时明确退出，指定已有 JDK、SDK 和 Gradle 后无需安装即可检测和读取目标。
- 实测空 Wrapper 缓存下载 Gradle 8.10.2 及随后离线复用，Google 命令行工具校验、解压和 sdkmanager 启动，Temurin 压缩包摘要匹配。应用回归复用了已有 JDK、Android SDK 与依赖。未在完全空白、无许可记录的机器做端到端安装。
- [首次云构建](https://github.com/youymim/Mojing/actions/runs/50725377346) 与 [缓存复用](https://github.com/youymim/Mojing/actions/runs/50725864411) 均使用 e7aaa83，仅构建。后者明确命中主键并恢复约 941 MiB。两次运行总耗时分别为 3 分 51 秒、3 分 17 秒，仅为本次记录，不作为固定提速保证。签名任务未运行，环境与审批配置未更改。
- 本轮工作流文件摘要已变。现有 GitHub 签名环境不用重设。将来若需重新配置，请从同一可信提交取得最新的 [配置脚本](../tools/signing/setup.ps1) 和 [启动文件](../tools/signing/Setup.cmd)，旧配置包会因工作流摘要不匹配而安全停止。
- 初次重复回归发现强杀测试子进程会遗留约 200 MiB 的 Robolectric 原生文件，导致临时空间不足。已由父进程管理独立临时目录，数据库在目录外供验证进程读取。修复后连续两次离线 full 均通过，进程恢复、四旋转 PDF 和画布导出、1001 页标记与尺寸均通过，两次结束可用空间均为 575 MiB。上述结果不代表小米真机或设备端压力测试。
