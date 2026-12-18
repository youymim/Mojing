# Windows PowerShell 5.1 on Windows 11 x64. Never pass a key or password on the command line.
$ErrorActionPreference = 'Stop'
$repo = 'youymim/Mojing'
$target = 'mojing-original'
$api = "repos/$repo"
$endpoint = "$api/environments/$target"
$workflowHash = '18e2f9bb0b93a073375ac06748bdec2d6d73a81239af2d2507f6c0c8844ae8e1'
$certHash = '52f711e3d62c901fd569e2ae49452da80031472bcf95493824325ffef5798ee1'
$cliHash = '0f91a3524706cd8dd4842ba269d972952683e5380dbf73c86330195e7a6e8cab'
$cli = Join-Path $PSScriptRoot 'bin/gh.exe'
$store = Join-Path $PSScriptRoot 'Mojing-0.5.0-signing.p12'

function Digest([byte[]]$data) {
    $sha = [Security.Cryptography.SHA256]::Create()
    try { return [BitConverter]::ToString($sha.ComputeHash($data)).Replace('-','') }
    finally { $sha.Dispose() }
}
function ApiCall($path, $body = $null, $verb = 'GET') {
    if ($null -eq $body) { $result = & $cli api $path }
    else { $result = ($body | ConvertTo-Json -Depth 8 -Compress) | & $cli api $path --method $verb --input - }
    if ($LASTEXITCODE -ne 0) { throw "GitHub API 请求失败 $verb $path" }
    if ($result) { return (($result -join "`n") | ConvertFrom-Json) }
}
function GuardEnvironment {
    $cfg = ApiCall $endpoint
    $rules = @($cfg.protection_rules | Where-Object { $_.type -eq 'required_reviewers' })
    if ($rules.Count -ne 1 -or $rules[0].reviewers.Count -ne 1 -or
        $rules[0].reviewers[0].type -ne 'User' -or $rules[0].reviewers[0].reviewer.id -ne 252010147 -or
        !$cfg.deployment_branch_policy.custom_branch_policies -or $cfg.deployment_branch_policy.protected_branches) {
        throw '审批人或分支保护不匹配，已停止。'
    }
    $policies = ApiCall "$endpoint/deployment-branch-policies"
    $policy = $policies.branch_policies[0]
    if ($policies.total_count -ne 1 -or $policy.name -cne 'main' -or $policy.type -ne 'branch') {
        throw '必须只允许 main 分支，不能有其他分支或标签。'
    }
    $wf = ApiCall "$api/contents/.github/workflows/original.yml?ref=main"
    if ((Digest ([Convert]::FromBase64String($wf.content))) -ne $workflowHash) {
        throw '线上签名工作流已更改，请先核对新版本。'
    }
}
function WriteSecret([string]$name, [string]$value) {
    # The official GitHub CLI encrypts with the environment public key.
    $proc = New-Object System.Diagnostics.Process
    $proc.StartInfo.FileName = $cli
    $proc.StartInfo.Arguments = "secret set $name --repo github.com/$repo --env $target"
    $proc.StartInfo.UseShellExecute = $false
    $proc.StartInfo.RedirectStandardInput = $true
    try {
        [void]$proc.Start()
        $bytes = [Text.Encoding]::UTF8.GetBytes($value)
        $proc.StandardInput.BaseStream.Write($bytes,0,$bytes.Length)
        $proc.StandardInput.Close()
        $proc.WaitForExit()
        if ($proc.ExitCode -ne 0) { throw "写入 $name 失败，未完成配置。" }
    } finally {
        if ($bytes) { [Array]::Clear($bytes,0,$bytes.Length) }
        $proc.Dispose()
    }
}
function ConfigureSigning {
    if (!(Test-Path -LiteralPath $store -PathType Leaf)) { throw '请把个人备份中 private 文件夹里的 Mojing-0.5.0-signing.p12 放在本工具旁边。' }
    $key = [IO.File]::ReadAllBytes($store)
    if ((Digest $key) -ne 'ed4c706d05135ed18589658d5ee5ac4d53923aac6e1f4aaee0c06a9b4f6f7fd1') { throw '原版密钥库文件校验失败。' }
    if (!(Test-Path -LiteralPath $cli)) {
        Write-Host '正在下载 GitHub 官方命令行工具并校验文件…'
        $zip = Join-Path ([IO.Path]::GetTempPath()) ("gh-" + [guid]::NewGuid().ToString() + ".zip")
        Invoke-WebRequest -UseBasicParsing -Uri 'https://github.com/cli/cli/releases/download/v2.108.0/gh_2.108.0_windows_amd64.zip' -OutFile $zip
        if ((Get-FileHash $zip).Hash -ne 'fbf16c540c4c167fd0b55da15e52cd62ee47a36bdb54e3092583699eff301ef7') { throw 'GitHub CLI 压缩包校验失败。' }
        Expand-Archive -LiteralPath $zip -DestinationPath $PSScriptRoot
        Remove-Item -LiteralPath $zip
    }
    if ((Get-FileHash -LiteralPath $cli).Hash -ne $cliHash) { throw 'GitHub CLI 校验失败。' }
    $env:GH_HOST = 'github.com'
    $env:GH_NO_UPDATE_NOTIFIER = '1'
    $env:GH_DEBUG = $null
    if ($env:GH_TOKEN -or $env:GITHUB_TOKEN) { throw '请从不含临时令牌的普通 Windows 窗口运行。' }
    & $cli auth status --hostname github.com
    if ($LASTEXITCODE -ne 0) {
        Write-Host '请通过浏览器在 github.com 登录 youymim。请勿将授权码、密码或令牌发送给他人。'
        & $cli auth login --hostname github.com --git-protocol https --web --skip-ssh-key
        if ($LASTEXITCODE -ne 0) { throw '登录未完成。' }
    }
    $user = ApiCall 'user'
    $project = ApiCall $api
    if ($user.id -ne 252010147 -or $project.id -ne 1500096683 -or !$project.permissions.admin) { throw '当前账号或仓库权限不正确。请以 youymim 登录。' }
    Write-Host '只配置 youymim/Mojing 的 mojing-original 环境。请在本机输入原版 .p12 密码。'
    $secret = Read-Host -AsSecureString '密钥库密码'
    try {
        $flags = [Security.Cryptography.X509Certificates.X509KeyStorageFlags]::EphemeralKeySet
        $cert = [Security.Cryptography.X509Certificates.X509Certificate2]::new($key,$secret,$flags)
        try {
            if (!$cert.HasPrivateKey -or (Digest $cert.RawData) -ne $certHash) { throw '证书与原版不一致。' }
        } finally { $cert.Dispose() }
        $existing = ApiCall "$api/environments?per_page=100"
        if ($existing.total_count -gt 100) { throw '请先检查已有环境。' }
        if ($target -notin $existing.environments.name) {
            $cfg = @{reviewers=@(@{type='User';id=252010147});prevent_self_review=$false;can_admins_bypass=$false;
                     deployment_branch_policy=@{protected_branches=$false;custom_branch_policies=$true}}
            $null = ApiCall $endpoint $cfg 'PUT'
        }
        $policies = ApiCall "$endpoint/deployment-branch-policies"
        if ($policies.total_count -eq 0) {
            $null = ApiCall "$endpoint/deployment-branch-policies" @{name='main';type='branch'} 'POST'
        }
        GuardEnvironment
        WriteSecret 'MOJING_P12_BASE64' ([Convert]::ToBase64String($key))
        WriteSecret 'MOJING_P12_PASSWORD' ([Net.NetworkCredential]::new('', $secret).Password)
    } finally {
        $secret.Dispose()
        [Array]::Clear($key,0,$key.Length)
    }
    GuardEnvironment
    $names = (ApiCall "$endpoint/secrets?per_page=100").secrets.name
    if ('MOJING_P12_BASE64' -notin $names -or 'MOJING_P12_PASSWORD' -notin $names) { throw '未确认两个密钥项，请检查 GitHub。' }
    Write-Host '已验证环境保护并保存两个密钥项。正在请求首次构建，仍须本人批准签名。'
    & $cli workflow run original.yml -R "github.com/$repo" --ref main -f sign=true
    if ($LASTEXITCODE -ne 0) { throw '密钥已配置。请在 Actions 页面手动运行 Mojing Original。' }
    Write-Host '请核对 main 提交后，点 Review deployments，选择 mojing-original，再点 Approve and deploy。'
    Start-Process "https://github.com/$repo/actions/workflows/original.yml"
}
try { ConfigureSigning }
catch { Write-Host $_.Exception.Message -ForegroundColor Red; exit 1 }
