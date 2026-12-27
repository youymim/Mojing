# 墨境 · 当前进度

- 当前原版：0.14.0
- 当前版本码：15
- 本地版本：0.17.0（18）
- 下一版本：0.18.0
- 当前任务：[版本历史、加密、备份与故障恢复](prompts/0.18.0.md)。下一个 versionCode 至少为 19。以上版本字段供 tools/next.py 读取。
- 本地 0.15.0 完成双页阅读、页面管理、加密 PDF 只读与标准批注导出。0.16.0 增加常用笔、工具栏自定义、悬浮工具、左右手与按键映射。0.17.0 新增封面、批量处理与多页纸本。详见[验证记录](验证记录.md)。本批每版仅提交本地一次，在仓库同级 Mojing-apk 目录保留一份完整调试 APK。全部功能完成后再统一推送、申请原版签名，由所有者本人审批，验签与升级检查通过后保留历史包发布。
- 基线为[签名测试版](https://github.com/youymim/Mojing/releases/tag/v0.14.0)，签名源码 [fbddc60](https://github.com/youymim/Mojing/commit/fbddc604959049fe18cfb6e07c341dada9c59347)。已合并 0.13.0 里程碑。升级对照使用[0.14.0 原版 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.14.0.apk)。见[发布核验](验证记录.md#互链版发布核验)。
- 本地 Room v13、归档 v13、InkCodec v5。画布支持自订背景、缩略地图、全部内容、命名区域，以及对象互链、锚定连线与导图。引用按文档、类型和稳定编号解析。笔迹、图形、图片、文本框、便签和摘录按图层与层内次序显示。定位请区分稳定标识 objectKey 与修订 ID，考虑负坐标、旋转边界和隐藏层。保留 PDF 页内坐标、双栏独立视口、位置书签及跨层撤销。
- [持续清单](ROADMAP_STATUS.md)保留真机升级、跨 PDF 引用往返、导图重挂、超大画布性能、混合对象对齐和多图低内存场景、压力与笔锋、侧键、拒掌、图形误判与小窗控制点、复杂文档与阅读长帧、文字顺序和剪贴板、分栏手感等未结项。扫描页只有 OCR 接口。
- 开发入口为 `python3 tools/next.py`、`./check-env.sh`、`./build.sh test`。按需查[环境指南](DEVELOPMENT.md)、[验证记录](验证记录.md)、[代码地图](HANDOFF.md)和[版本目录](prompts/README.md)。
