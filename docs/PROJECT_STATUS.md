# 墨境 · 当前进度

- 当前原版：0.11.0
- 当前版本码：12
- 下一版本：0.12.0
- 当前任务：[图片、文本、便签与混合编辑](prompts/0.12.0.md)。下一个 versionCode 至少为 13。前三行供 tools/next.py 读取。
- 0.12.0（13）混合编辑已进入签名候选阶段，尚未发布。Room v9、归档 v9、InkCodec v5。升级基线仍为 0.11.0。签名验证与发布前保留当前指针，源码版本与已发布版本不同时 tools/next.py 会拒绝推进。见[混合编辑回归](验证记录.md#混合编辑回归)。
- 基线为[签名测试版](https://github.com/youymim/Mojing/releases/tag/v0.11.0)，签名源码 [df8524b](https://github.com/youymim/Mojing/commit/df8524bb1043cbae7a3062fdbccda7b28602f3d8)。升级对照使用[0.11.0 原版 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.11.0.apk)。见[发布核验](验证记录.md#图形版发布核验)。
- 六种图形、停笔识别、控制点和直尺已接入。Room v8、归档 v8、InkCodec v4。请区分 Figure.id 与 Stroke.id，保留旧笔迹、切割轮廓、图层次序和 PDF 页内坐标。新对象需验证复制粘贴、工程恢复重映射、撤销重做及导出。
- [持续清单](ROADMAP_STATUS.md)保留真机升级、压力与笔锋、侧键、拒掌、图形误判与小窗控制点、复杂文档与阅读长帧、文字顺序和剪贴板、分栏手感等未结项。扫描页只有 OCR 接口。
- 开发入口为 `python3 tools/next.py`、`./check-env.sh`、`./build.sh test`。按需查[环境指南](DEVELOPMENT.md)、[验证记录](验证记录.md)、[代码地图](HANDOFF.md)和[版本目录](prompts/README.md)。
