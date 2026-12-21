# 墨境 Android 工程

只需读取本页、[项目状态](docs/PROJECT_STATUS.md) 和目标版本任务。简体中文沟通，默认按用户指定版本开发；只说“下一版”时，在仓库根运行 `python3 tools/next.py`。该命令只打印目标任务与验收条件。无需读全套路线、旧对话或大段日志。

1. 检查 `git status -sb`、`git fetch origin` 和 `git log -1 origin/main`。有本地改动或其他人同时开发时保留现场，核对差异再集成，禁止强推、重置或覆盖用户数据。项目状态滞后时先校正，不能把 versionCode 当路线序号。
2. Linux 执行 `./check-env.sh`。缺工具时 `./setup.sh`，有缓存直接运行 `./build.sh test`。详见 [环境指南](docs/DEVELOPMENT.md)。日志放在忽略目录，先看报错与末尾。每模块编译测试，最终执行 `./build.sh full`。Windows 原生开发可使用 README 中的 Gradle Wrapper 命令。缓存不能替代测试。
3. 只维护 cn.mojing。全离线，无联网权限或 WebView。保持矢量笔迹、原件与标注分离、平板横竖屏和双栏独立视口。避免阻塞主线程。变更存储时提供 Room 迁移、旧归档兼容、往返和中断恢复测试。禁止用卸载、清数据、破坏性迁移解决问题。不得使用个人笔记做测试。
4. 实现真实功能，逐项验证。用 [持续清单](docs/ROADMAP_STATUS.md) 记录状态、证据与遗留项。保留前版未结项。没有真机就明确待测。同步 README、验证记录、更新日志、START_HERE 与 PROJECT_STATUS。当前目标未完成不要提前移动下一版指针。
5. 只在用户授权范围内提交、推送、申请签名和发布。仅开发或测试时不发布。原版签名已配置，使用 Mojing Original 工作流；由所有者亲自审批。不得索取密钥、口令、私人交接包，不改用临时私钥，不自动审批。按需读 [签名说明](tools/signing/README.md)。只有通过验签、包名和递增检查的产物才可作为升级候选。正式发布时核实长期下载链接及文件摘要。
