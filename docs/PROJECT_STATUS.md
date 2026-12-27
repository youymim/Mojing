# 墨境 · 当前进度

**待签名核验**　0.14.0（15）已包含 0.13.0（14）画布里程碑，两次开发提交仅申请一次原版签名。0.13.0 不单独发布。公开基线仍为 0.12.0，完成验签和发布后再切换任务指针。

- 当前原版：0.12.0
- 当前版本码：13
- 下一版本：0.13.0
- 在途任务为 [画布全局导航](prompts/0.13.0.md) 和 [对象互链及导图](prompts/0.14.0.md)。当前代码使用 Room 11、归档 11、InkCodec 5。见[回归记录](验证记录.md#对象互链与导图回归)。前三行保留已发布基线，tools/next.py 会提示版本差异，待核验发布后同步。
- 基线为[签名测试版](https://github.com/youymim/Mojing/releases/tag/v0.12.0)，签名源码 [e6b3372](https://github.com/youymim/Mojing/commit/e6b3372034f7e4bb9a710b821a45539a5b3039ea)。升级对照使用[0.12.0 原版 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.12.0.apk)。见[发布核验](验证记录.md#混合编辑版发布核验)。
- 0.12.0 基线为 Room v9、归档 v9、InkCodec v5。笔迹、图形、图片、文本框、便签和摘录按图层与层内次序显示。定位请区分稳定标识 objectKey 与修订 ID，考虑负坐标、旋转边界和隐藏层。保留 PDF 页内坐标、双栏独立视口、位置书签及跨层撤销。
- [持续清单](ROADMAP_STATUS.md)保留真机升级、混合对象对齐和多图低内存场景、压力与笔锋、侧键、拒掌、图形误判与小窗控制点、复杂文档与阅读长帧、文字顺序和剪贴板、分栏手感等未结项。扫描页只有 OCR 接口。
- 开发入口为 `python3 tools/next.py`、`./check-env.sh`、`./build.sh test`。按需查[环境指南](DEVELOPMENT.md)、[验证记录](验证记录.md)、[代码地图](HANDOFF.md)和[版本目录](prompts/README.md)。
