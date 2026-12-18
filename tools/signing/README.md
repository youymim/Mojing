# 墨境原版签名

[打开 Mojing Original](https://github.com/youymim/Mojing/actions/workflows/original.yml) · [检查环境](https://github.com/youymim/Mojing/settings/environments) · [查看工作流](../../.github/workflows/original.yml)

## 每次出包

1. 确认 `main` 最新提交可信，尤其要审查所有工作流的变动。仅构建时保留 **Run workflow** 默认选项。需要签名时选 main 并勾选 **申请签名**。不要在尚未配置环境时申请签名。
2. 构建完成后查看本次运行的提交、候选文件摘要和工作流。仅对自己认可的提交点击 **Review deployments → mojing-original → Approve and deploy**。如有陌生运行或脚本改动，拒绝审批。该环境可被同一仓库其他工作流引用，不能只看环境名。
3. 在该次运行的 **Artifacts** 下载 **Mojing-signed-…**，解压后取 `Mojing.apk`。同包内有证书、提交和文件校验值。不要安装 unsigned 文件。构建产物有保留期限，公共仓库中有读取权限的已登录用户也可下载。不会自动发布 Release。
4. 对照上一次原版 APK 运行 `python tools/check-update.py previous.apk Mojing.apk`。工作流内的版本下限为 0.5.0 的 5，每次正式发版还要与最新版本比较。安装前先备份，测试覆盖安装、重启与笔记恢复。调试签名证书沿用原版，应用构建类型为 release。

## 首次配置（仅仓库所有者，Windows 11 x64）

- 仅在可信电脑运行。检查脚本，取本目录的 Setup.cmd 和 setup.ps1 到仓库外的独立目录，将本人备份的 `Mojing-0.5.0-signing.p12` 放到同一目录。私人配置包已经包含加密密钥库和 GitHub CLI，不得分享。密码始终单独保管。
- 如 Windows 标记下载来源，请先核对文件，再按系统提示在 ZIP 属性中解除锁定并解压。双击 **Setup.cmd**，使用 GitHub 官方登录流程确认账号 youymim。在本机隐藏输入框输入密钥库密码。不要向聊天、网页或命令行参数提供密码。无需生成个人访问令牌。
- 工具检查仓库 ID、登录身份、密钥库和证书，创建环境 `mojing-original`，限定 main 分支和唯一审批人 youymim。允许本人审批自己发起的任务。工具重新读取规则并核对线上工作流文件摘要后，才通过 GitHub CLI 加密写入两个环境 Secrets。已有不合规环境会停止，请先在仓库设置中核对。新版本工作流如有变化，需先复核，再同步脚本内的 workflowHash。
- 成功后会发起一次待审批构建。签名成功后，后续新对话只需仓库地址。如不再需要本机 CLI 登录，可运行 `bin\gh.exe auth logout --hostname github.com`。永久保留加密备份和密码，GitHub 不提供密钥回读。
- 只写入环境级 `MOJING_P12_BASE64`、`MOJING_P12_PASSWORD`，不使用仓库级 Secrets。同一工作流的签名任务使用新 runner，不检出仓库、不运行 Gradle。密钥仅传入签名步骤，临时文件退出时清理。若仓库账户、审批人或工作流被入侵仍可能泄密，请保护账户并启用双因素认证。

## 未完成配置时

可正常开发、测试和运行无签名构建。检查 GitHub Settings → Environments → mojing-original 的保护规则和密钥项名称，以实际签名成功的运行记录为准。若只有构建成功记录，不代表云端已经能签名。不要把密钥或密码发给开发者。
