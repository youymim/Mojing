# 墨境 · 当前进度

0.9.0（10）在途，应用已升级至 Room v7、归档 v6。签名通过并发布后再切换下方基线。此时 tools/next.py 会提示源码与发布基线不同，请直接读[本版任务](prompts/0.9.0.md)。

- 当前原版：0.8.1
- 当前版本码：9
- 下一版本：0.9.0
- 当前任务：[原页选字、检索与文字批注](prompts/0.9.0.md)。下一个 versionCode 至少为 10。以上三行供 tools/next.py 读取，发布后同步更新，路线完结时下一版本填「完成」。
- 基线为[签名测试版](https://github.com/youymim/Mojing/releases/tag/v0.8.1)，签名源码 0e2f08e，Room v6，归档 v5。自动化改造未变更应用版本。签名升级对照使用[原版 APK](https://raw.githubusercontent.com/youymim/Mojing/downloads/Mojing-0.8.1.apk)，不要拿预览版比较。
- 已有连续阅读、横纵分页、缩略图、PDF 页面书签、画布位置书签、双栏摘录、矢量笔迹与备份恢复。0.8.1 优化连续阅读，保留[未完成和待验证项](ROADMAP_STATUS.md)，尤其密集文档长帧、小米真机升级、跨页书写、分栏缩放和拒掌。
- 开发入口：`python3 tools/next.py`，`./check-env.sh`，`./build.sh test`。按需查 [构建说明](DEVELOPMENT.md)、[历史验证](验证记录.md)、[代码地图](HANDOFF.md) 和 [版本目录](prompts/README.md)。
