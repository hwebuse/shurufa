<#
.SYNOPSIS
  Shurufa 阶段 0 一键初始化脚本 (Windows PowerShell 5.1+)
  1. 在仓库目录外部生成 ../shurufa_private_keys/release.jks (有效期 25 年)
  2. 生成独立随机密码备忘文件 (不向终端打印任何明文密码)
  3. 通过 gh secret set 静默写入 4 个 GitHub Actions Secrets
  4. 如不存在，创建私有数据同步仓 hwebuse/shurufa_data

.NOTES
  前置工具要求:
    - JDK 17 (提供 keytool): winget install EclipseAdoptium.Temurin.17.JDK
    - GitHub CLI (提供 gh):  winget install GitHub.cli
    - 登录 GitHub CLI:       gh auth login
  本脚本不会打印任何密码、Token 或 Base64 密钥内容。
#>

[CmdletBinding()]
param(
    [string]$CodeRepo = "hwebuse/shurufa",
    [string]$DataRepo = "hwebuse/shurufa_data",
    [string]$KeyAlias = "shurufa",
    [int]$ValidityDays = 9131,
    [int]$KeySize = 4096,
    [string]$DName = "CN=Shurufa, OU=OpenSource, O=hwebuse, L=CN, S=CN, C=CN"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

function Resolve-ToolPath {
    param([string]$Name, [string[]]$Fallbacks)
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($fb in $Fallbacks) {
        if (Test-Path $fb) { return $fb }
    }
    return $null
}

function New-RandomPassword {
    param([int]$Length = 32)
    $chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%^&*-_=+"
    $bytes = New-Object byte[] ($Length * 2)
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($bytes)
    } finally {
        $rng.Dispose()
    }
    $sb = New-Object System.Text.StringBuilder
    for ($i = 0; $i -lt $bytes.Length -and $sb.Length -lt $Length; $i++) {
        $idx = $bytes[$i] % $chars.Length
        [void]$sb.Append($chars[$idx])
    }
    return $sb.ToString()
}

function Invoke-NativeQuiet {
    param(
        [string]$FilePath,
        [string[]]$Arguments
    )
    $prev = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & $FilePath @Arguments *> $null
        return $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
}

function Set-GitHubSecretSilent {
    param(
        [string]$GhExe,
        [string]$Repo,
        [string]$SecretName,
        [string]$SecretValue
    )
    # 使用 ProcessStartInfo 直接通过 stdin 写入精确字节，无换行符、不经过命令行参数、不打印明文
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $GhExe
    $psi.Arguments = "secret set $SecretName --repo $Repo"
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = $true
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.CreateNoWindow = $true

    $proc = [System.Diagnostics.Process]::Start($psi)
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    $bytes = $utf8NoBom.GetBytes($SecretValue)
    $proc.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
    $proc.StandardInput.BaseStream.Flush()
    $proc.StandardInput.Close()

    $err = $proc.StandardError.ReadToEnd()
    [void]$proc.StandardOutput.ReadToEnd()
    $proc.WaitForExit()
    if ($proc.ExitCode -ne 0) {
        throw "写入 Secret '$SecretName' 到 '$Repo' 失败 (exit $($proc.ExitCode)): $err"
    }
    Write-Host "[OK] 已静默写入 Secret: $SecretName -> $Repo" -ForegroundColor Green
}

# 1. 解析仓库路径并强制将密钥目录放在仓库外部
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = (Resolve-Path (Split-Path -Parent $ScriptDir)).Path
$ParentDir = Split-Path -Parent $RepoRoot
$KeyDir = Join-Path $ParentDir "shurufa_private_keys"

# 安全防线：确认 KeyDir 不在 RepoRoot 内（追加路径分隔符避免前缀误判 shurufa_private_keys）
$RepoRootWithSep = $RepoRoot.TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
$KeyDirNormalized = [System.IO.Path]::GetFullPath($KeyDir).TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
if ($KeyDirNormalized.Equals($RepoRootWithSep, [System.StringComparison]::OrdinalIgnoreCase) -or
    $KeyDirNormalized.StartsWith($RepoRootWithSep, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "安全检查失败: 密钥目录 '$KeyDir' 位于源码仓库 '$RepoRoot' 内部，已终止。"
}

$JksPath = Join-Path $KeyDir "release.jks"
$MemoPath = Join-Path $KeyDir "keystore_backup.txt"

# 2. 检查 keytool 与 gh
$KeytoolExe = Resolve-ToolPath -Name "keytool" -Fallbacks @(
    "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"
)
if (-not $KeytoolExe) {
    $adoptium = Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1
    if ($adoptium) {
        $cand = Join-Path $adoptium.FullName "bin\keytool.exe"
        if (Test-Path $cand) { $KeytoolExe = $cand }
    }
}
if (-not $KeytoolExe) {
    Write-Host "[缺少依赖] 未找到 keytool。请先安装 JDK 17：" -ForegroundColor Yellow
    Write-Host "  winget install --id EclipseAdoptium.Temurin.17.JDK -e"
    exit 1
}

$GhExe = Resolve-ToolPath -Name "gh" -Fallbacks @(
    "C:\Program Files\GitHub CLI\gh.exe"
)
if (-not $GhExe) {
    Write-Host "[缺少依赖] 未找到 GitHub CLI (gh)。请先安装：" -ForegroundColor Yellow
    Write-Host "  winget install --id GitHub.cli -e"
    exit 1
}

# 3. 验证 gh 登录状态
if ((Invoke-NativeQuiet -FilePath $GhExe -Arguments @("auth", "status")) -ne 0) {
    Write-Host "[未登录] 请先运行 gh auth login 完成授权后再执行本脚本。" -ForegroundColor Yellow
    exit 1
}
Write-Host "[OK] 已检测到 keytool 与已登录的 gh CLI。" -ForegroundColor Green

# 4. 创建外部密钥目录并收紧 ACL 权限
if (-not (Test-Path $KeyDir)) {
    New-Item -ItemType Directory -Path $KeyDir -Force | Out-Null
}
$CurrentUser = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
[void](Invoke-NativeQuiet -FilePath "icacls.exe" -Arguments @($KeyDir, "/inheritance:r", "/grant:r", "${CurrentUser}:(OI)(CI)F"))

# 5. 生成或拒绝覆盖现有签名文件
if (Test-Path $JksPath) {
    Write-Host "[中止] 检测到已存在签名文件: $JksPath" -ForegroundColor Yellow
    Write-Host "       为防止覆盖导致已安装 APK 无法升级，本脚本拒绝覆盖。"
    Write-Host "       如确认要仅重新上传 Secrets，请手动读取备忘文件后使用 gh secret set。"
    exit 1
}

# PKCS12 规范下 storepass 与 keypass 保持一致，避免 JDK 17 警告与不兼容
$StorePassword = New-RandomPassword -Length 32
$KeyPassword = $StorePassword

Write-Host "[执行] 正在生成 25 年有效期签名证书 ($KeySize-bit RSA, PKCS12)..." -ForegroundColor Cyan
$env:SHURUFA_STORE_PASS = $StorePassword
$env:SHURUFA_KEY_PASS = $KeyPassword
try {
    $keytoolExit = Invoke-NativeQuiet -FilePath $KeytoolExe -Arguments @(
        "-genkeypair",
        "-storetype", "PKCS12",
        "-keystore", $JksPath,
        "-alias", $KeyAlias,
        "-keyalg", "RSA",
        "-keysize", "$KeySize",
        "-validity", "$ValidityDays",
        "-dname", $DName,
        "-storepass:env", "SHURUFA_STORE_PASS",
        "-keypass:env", "SHURUFA_KEY_PASS"
    )
    if ($keytoolExit -ne 0) {
        throw "keytool 生成签名证书失败 (exit $keytoolExit)"
    }
} finally {
    Remove-Item Env:SHURUFA_STORE_PASS -ErrorAction SilentlyContinue
    Remove-Item Env:SHURUFA_KEY_PASS -ErrorAction SilentlyContinue
}

# 6. 写入独立密码备忘文件（仅限当前用户可读）
$CreatedAt = (Get-Date).ToString("yyyy-MM-dd HH:mm:ss zzz")
$MemoContent = @(
    "# Shurufa Android Release Keystore Backup"
    "# 警告: 严禁将此文件或 release.jks 提交到任何公有仓库，请离线妥善备份！"
    "CreatedAt=$CreatedAt"
    "KeystoreFile=$JksPath"
    "StoreType=PKCS12"
    "ValidityDays=$ValidityDays"
    "KEY_ALIAS=$KeyAlias"
    "KEYSTORE_PASSWORD=$StorePassword"
    "KEY_PASSWORD=$KeyPassword"
) -join "`r`n"

$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($MemoPath, $MemoContent, $Utf8NoBom)
[void](Invoke-NativeQuiet -FilePath "icacls.exe" -Arguments @($MemoPath, "/inheritance:r", "/grant:r", "${CurrentUser}:F"))

Write-Host "[OK] 签名文件已生成: $JksPath" -ForegroundColor Green
Write-Host "[OK] 密码备忘已写入: $MemoPath (未在终端打印明文)" -ForegroundColor Green

# 7. 检查目标代码仓存在性并静默写入 4 个 Actions Secrets
if ((Invoke-NativeQuiet -FilePath $GhExe -Arguments @("repo", "view", $CodeRepo)) -ne 0) {
    Write-Host "[提示] 未找到代码仓库 $CodeRepo，请确认仓库已创建且当前账号有写权限。" -ForegroundColor Yellow
    exit 1
}

$KeystoreBase64 = [System.Convert]::ToBase64String([System.IO.File]::ReadAllBytes($JksPath))
Set-GitHubSecretSilent -GhExe $GhExe -Repo $CodeRepo -SecretName "KEYSTORE_BASE64" -SecretValue $KeystoreBase64
Set-GitHubSecretSilent -GhExe $GhExe -Repo $CodeRepo -SecretName "KEYSTORE_PASSWORD" -SecretValue $StorePassword
Set-GitHubSecretSilent -GhExe $GhExe -Repo $CodeRepo -SecretName "KEY_ALIAS" -SecretValue $KeyAlias
Set-GitHubSecretSilent -GhExe $GhExe -Repo $CodeRepo -SecretName "KEY_PASSWORD" -SecretValue $KeyPassword

# 清理内存变量
$KeystoreBase64 = $null
$StorePassword = $null
$KeyPassword = $null

# 8. 创建私有数据同步仓（如不存在）
if ((Invoke-NativeQuiet -FilePath $GhExe -Arguments @("repo", "view", $DataRepo)) -eq 0) {
    Write-Host "[OK] 私有同步仓已存在: $DataRepo (跳过创建)" -ForegroundColor Green
} else {
    Write-Host "[执行] 正在创建私有同步仓: $DataRepo ..." -ForegroundColor Cyan
    & $GhExe repo create $DataRepo --private --add-readme
    if ($LASTEXITCODE -ne 0) {
        throw "创建私有同步仓 $DataRepo 失败 (exit $LASTEXITCODE)"
    }
    Write-Host "[OK] 已创建私有同步仓: $DataRepo" -ForegroundColor Green
}

Write-Host ""
Write-Host "===== 阶段 0 密钥与仓库初始化完成 =====" -ForegroundColor Green
Write-Host "1. 请立即将 $KeyDir 离线备份到安全位置（如加密 U 盘 / 密码管理器）。"
Write-Host "2. 已在 $CodeRepo 配置 Secrets: KEYSTORE_BASE64 / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD"
Write-Host "3. 私有同步仓就绪: https://github.com/$DataRepo"
