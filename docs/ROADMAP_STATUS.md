# 墨境持续清单

**下次接手**　0.8.0 已签名并发布测试版，勿重复发版。隔离 Android 10 模拟器已安装原版 0.7.0 并读到 Room v5。按用户要求暂停，尚未完成 0.7.0 → 0.8.0 覆盖安装及样本核对。续做时先确认隔离设备与旧样本，再用已验签 APK 执行 adb install -r，核对首次安装时间、Room v6、笔迹、书签和视口。模拟器曾出现系统界面无响应、旧版启动等待超时及 rild 崩溃，测试中调整了模拟器安装编译任务调度优先级并尝试暂停其蜂窝服务。小米真机与掉帧仍待验。

本页按版本保留未结项。状态按「已验证」「已实现待验证」「部分实现」「未实现」登记。已验证仅指证据列写明的环境与断言。所有设备上的使用体验均需另验，构建成功不能关闭设备验收项。

## 0.8.0 · 连续阅读与页面导航

[下载原版 0.8.0 测试 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.0.apk) · [0.8.0 完整源码 ZIP](https://github.com/youymim/Mojing/archive/64ce09a89c07e53c84d2b391d96c7c56d81c8545.zip) · [测试版说明](https://github.com/youymim/Mojing/releases/tag/v0.8.0)

仅维护 cn.mojing。路径省略 app/src/main/java/cn/mojing/，核心算法在 core/src/main/kotlin/cn/mojing/core/。对应主机测试位于 core/src/test 和 app/src/test，设备测试位于 app/src/androidTest。[验证记录](验证记录.md)提供版本、命令、测量结果和未测原因。

| 编号 | 子项与入口 | 状态 | 代码 | 测试和证据 | 剩余阻塞 |
|---|---|---|---|---|---|
| 0.8.0-01.a | PDF 底栏模式菜单，纵向和横向连续拖动 | 已验证 | ui/Editor、editor/SheetView、Pages | ReadingTest 双方向 MotionEvent 和混合尺寸索引 | 小米长距离拖动待验 |
| 0.8.0-01.b | 横纵分页，放大后先平移至边界再滑动 | 已验证 | SheetView.swipe | ReadingTest 两方向分页 | 真笔与拒掌待验 |
| 0.8.0-01.c | 上下页、输入页码、键盘 Page Up/Down、文字窗搜索跳转 | 已实现待验证 | Editor、MainActivity、Workspace.page、Session.seek、TextReader | ReadingTest 快速跳至首尾页，PdfTextTest 提取检索 | 外接键盘、完整搜索点击链待验 |
| 0.8.0-01.d | 双指变焦、平移、适应页面和适应宽度 | 已实现待验证 | SheetView.zoom、reset、fitWidth | ReadingTest 变焦、LinkInputTest 定位 | 适宽按钮与手势组合待实机 |
| 0.8.0-01.e | 自动保存模式、源页、页内中心和相对整页缩放 | 已验证 | Session.flush、Catalog.position、Workspace.prepare | ReadingTest 旋转尺寸、重开 Room 和副本比对 | 系统重建和 HyperOS 小窗待验 |
| 0.8.0-02.a | 稳定页 ID 与稀疏索引，跳页不扫描前缀 | 已验证 | Pages.PageId、PageIndex、PdfTiles | PagesTest 末页只请求相邻页，ReadingTest 1001 页往返 | 插页、重排操作留待后续 |
| 0.8.0-02.b | 读取不同尺寸与裁切旋转，屏幕、文档、局部及原页变换 | 已验证 | Frame、Camera、PageGeometry、PdfExport | ReadingTest、PagesTest、PdfExportTest 及独立 Poppler | 更多厂商 PDF 渲染差异待验 |
| 0.8.0-02.c | 连续模式跨页压感笔、页缝裁剪、一次撤销重做 | 已验证 | Frame.split、SheetView.collectInk、Session.drawPdf、Catalog.recordPdf / stepPdf | PagesTest 穿越及折返，ReadingTest 真事件分发、冲突回滚、重开 | 真笔延迟及超长笔待验 |
| 0.8.0-02.d | 双栏框选摘录，只取起笔页有效区域，点击回到原文 | 已实现待验证 | SheetView.objectTouch、Linked、Workspace.jumpTo | LinkInputTest 选择、拖放与定位 | 邻页起笔跨缝拖放实机待验 |
| 0.8.0-02.e | Room v5→v6、归档 v5、旧版读取和失败回滚 | 已验证 | Library、Archive、app/schemas | MigrationTest、ArchiveTest、ReadingTest，损坏归档不留副本，历史引用重映射 | 真实历史资料从未用于测试 |
| 0.8.0-03.a | 底栏缩略图，收起、懒加载、高亮、点按跳页 | 已实现待验证 | PdfNavigation.PageRail、Previews | 设备测试覆盖源页渲染，侧栏以 LazyColumn 按需请求 | 需验滑动和小窗宽度 |
| 0.8.0-03.b | 页面书签新建、改名、删除、跳转、归档及取消归档 | 已验证 | PdfNavigation.PageMarks、Session、PdfMark | PageMarksTest、ReadingTest 备份隔离 | 系统重建待验 |
| 0.8.0-03.c | 画布书签保持独立，翻页不替换右侧会话 | 已验证 | BookmarkPanel、Workspace.page、Linked | ActivitySmokeTest、LinkInputTest，阅读跳转只修改 PDF 会话 | 在真机双栏反复调宽待验 |
| 0.8.0-04.a | 可见瓦片优先、相邻预取、过期请求取消 | 已验证 | PdfTiles.Request、Session.requestPdf | ReadingDeviceTest 反向切换、静止等待回调 | 模拟器回调等待及反向请求 9/9 通过，真机待验 |
| 0.8.0-04.b | 按字节限制分块和缩略图缓存 | 已实现待验证 | PdfTiles、Previews | 阅读上限取堆的 1/7 与 48 MiB 较小值，缩略图另限 4 MiB。设备测试进程采样 60448 KiB | 整机 PSS、长时负载待验 |
| 0.8.0-04.c | 静止刷新及快速反向滚动错图 | 部分实现 | PdfTiles.Tile 加源页号、最新请求合并和逐块刷新 | ReadingDeviceTest 使用每页独有色块，tools/check-reading.py 校验样本 | 连续反向滚动的错帧和掉帧尚未量化 |

## 上版能力与跨版本欠项

- 0.7.0 基线保留本地资料库、标签与回收站、三主题、四种笔和笔参数、整笔擦除、套索、撤销重做、分块画布、五种纸张、图层、位置书签、框选 PNG/PDF、PDF 批注与导出、文字窗和搜索、双栏、独立视口、摘录定位、文档关联、自动保存和备份恢复。未发现必须补齐的源码依赖。历史签名和验证见[原版记录](验证记录.md)。
- 已实现待验证。每日自动备份的系统目录授权、设备强停重启和恢复、双栏旋转与小窗、完整 PDF 导出、十万笔整机渲染、16 KiB 页设备、拒掌、笔尖延迟、144 Hz、发热和功耗。实机验收需小米平板 7S Pro 12.5 和手写笔。
- 部分实现。自动备份仅做前台每日快照，尚无后台定时、自动轮换和加密。文字检索依赖既有 PDF 文字层。
- 未实现。双页模式、目录、原页选字和高亮、批注筛选、页面和边距管理、画布缩略地图、图片文字对象与命名区域、像素及区域擦除、学习工具、离线 OCR 和手写检索。完整阶段清单保留在[交接第 7 节](HANDOFF.md)。
