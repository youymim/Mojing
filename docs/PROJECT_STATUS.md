# 墨境 · 当前进度

0.11.0（12）开发候选已提交，待原版审批、验签与升级核验。正式基线仍为 0.10.0。源码与已发布版本不同期间 tools/next.py 会提示核对，请按[当前任务](prompts/0.11.0.md)完成交接。

- 当前原版：0.10.0
- 当前版本码：11
- 下一版本：0.11.0
- 当前任务：[智能形状与直尺](prompts/0.11.0.md)。下一个 versionCode 至少为 12。前三行供 tools/next.py 读取。
- 基线为[签名测试版](https://github.com/youymim/Mojing/releases/tag/v0.10.0)，签名源码 [4b4ff4f](https://github.com/youymim/Mojing/commit/4b4ff4ff921b1dc0028e4d5c64e8bf2b94c09b19)。升级对照使用[0.10.0 原版 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.10.0.apk)。见[发布核验](验证记录.md#笔触版发布核验)。
- 四种动态笔触、预览、局部和区域擦除、只擦荧光笔和多指手势已经接入。Room v8、归档 v7、InkCodec v3。保留旧笔迹、文字标记与双向定位。新形状需兼容切割前后对象 ID 配对、原始采样与轮廓、图层顺序、撤销重做及导出。
- [持续清单](ROADMAP_STATUS.md)保留真机升级、压力与笔锋、侧键、拒掌、复杂文档和阅读长帧、文字顺序和剪贴板、分栏手感等未结项。扫描页只有 OCR 接口。
- 开发入口为 `python3 tools/next.py`、`./check-env.sh`、`./build.sh test`。按需查[环境指南](DEVELOPMENT.md)、[验证记录](验证记录.md)、[代码地图](HANDOFF.md)和[版本目录](prompts/README.md)。
