# 墨境 · 当前进度

**开发中**　0.13.0（14）为本地画布里程碑，不单独签名。计划与 0.14.0（15）一起推送并申请一次审批。当前公开基线仍为 0.12.0，发布后再切换任务指针。

- 当前原版：0.12.0
- 当前版本码：13
- 下一版本：0.13.0
- 当前任务：[画布全局导航和命名区域](prompts/0.13.0.md)。下一个 versionCode 至少为 14。前三行供 tools/next.py 读取。
- 基线为[签名测试版](https://github.com/youymim/Mojing/releases/tag/v0.12.0)，签名源码 [e6b3372](https://github.com/youymim/Mojing/commit/e6b3372034f7e4bb9a710b821a45539a5b3039ea)。升级对照使用[0.12.0 原版 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.12.0.apk)。见[发布核验](验证记录.md#混合编辑版发布核验)。
- Room v9、归档 v9、InkCodec v5。笔迹、图形、图片、文本框、便签和摘录按图层与层内次序显示。定位请区分稳定标识 objectKey 与修订 ID，考虑负坐标、旋转边界和隐藏层。保留 PDF 页内坐标、双栏独立视口、位置书签及跨层撤销。
- [持续清单](ROADMAP_STATUS.md)保留真机升级、混合对象对齐和多图低内存场景、压力与笔锋、侧键、拒掌、图形误判与小窗控制点、复杂文档与阅读长帧、文字顺序和剪贴板、分栏手感等未结项。扫描页只有 OCR 接口。
- 开发入口为 `python3 tools/next.py`、`./check-env.sh`、`./build.sh test`。按需查[环境指南](DEVELOPMENT.md)、[验证记录](验证记录.md)、[代码地图](HANDOFF.md)和[版本目录](prompts/README.md)。
