param([string]$Maven = "mvn")
$ErrorActionPreference = "Stop"
Push-Location (Join-Path $PSScriptRoot "..")
try {
    # 测试类固定连接本机专用端口，不使用日常数据库。
    & $Maven "-Dtest=CourseLoadIT" test
    if ($LASTEXITCODE -ne 0) { throw "抢课集成测试失败" }
} finally {
    Pop-Location
}
