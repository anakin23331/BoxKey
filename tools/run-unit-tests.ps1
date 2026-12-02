# 密盒 BoxKey —— Windows JVM 单元测试快捷脚本
#
# 若仓库所在目录包含非 ASCII 字符（例如中文目录名），Windows 上 Gradle 传递超长
# 测试类路径给 @argfile 时可能触发系统编码乱码；本脚本会自动在纯 ASCII 路径下
# 建立临时目录联接（junction，无需管理员权限）后再调用 gradlew。
# 若仓库本身已位于纯 ASCII 路径（推荐），则直接就地运行。
#
# 用法：
#   pwsh -File tools\run-unit-tests.ps1
#   pwsh -File tools\run-unit-tests.ps1 --tests "*LanCryptoTest*"

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$workDir = $root

if ($root -match '[^\x00-\x7F]') {
    $link = Join-Path (Split-Path -Parent $root) 'boxkey-ascii-link'
    if (-not (Test-Path $link)) {
        New-Item -ItemType Junction -Path $link -Target $root | Out-Null
        Write-Host "已建立 ASCII 软链接：$link -> $root"
    }
    $workDir = $link
}

Push-Location $workDir
try {
    & (Join-Path $workDir 'gradlew.bat') ':app:testDebugUnitTest' @args
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
