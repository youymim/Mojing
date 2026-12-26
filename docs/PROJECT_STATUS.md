# 墨境 · 当前进度

- 当前原版：0.9.0
- 当前版本码：10
- 下一版本：0.10.0
- 当前任务：[专业笔触、橡皮擦与多指手势](prompts/0.10.0.md)。下一个 versionCode 至少为 11。前三行供 tools/next.py 读取。
- 基线为[签名测试版](https://github.com/youymim/Mojing/releases/tag/v0.9.0)，签名源码 [53b5214](https://github.com/youymim/Mojing/commit/53b5214f82b48b74418069dcc9fc5c6c213f7e45)，Room v7，归档 v6。升级对照使用[0.9.0 原版 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.9.0.apk)。见[发布核验](验证记录.md#文字版发布核验)。
- 已接入多级目录、原页跨行选字、逐处查找、可编辑文字标记与批注筛选、双栏文字摘录和双向定位。保留连续阅读、矢量笔迹、书签、独立视口与备份恢复。开发橡皮和手势时要保留文字标记的原页锚点，核对长按选字与手指书写的优先级。
- [持续清单](ROADMAP_STATUS.md) 保留小米真机升级、剪贴板、复杂字序、分栏手感、密集文档长帧、跨页书写和拒掌等未结项。扫描页只有 OCR 接口。
- 0.10.0 已接入动态笔触、局部矢量擦除与多指快捷操作。Room v8、归档 v7、InkCodec v3。原版签名与发布尚未完成。[验证与风险](验证记录.md#笔触与橡皮回归)。
- 开发入口为 `python3 tools/next.py`、`./check-env.sh`、`./build.sh test`。按需查 [环境指南](DEVELOPMENT.md)、[验证记录](验证记录.md)、[代码地图](HANDOFF.md) 和 [版本目录](prompts/README.md)。
