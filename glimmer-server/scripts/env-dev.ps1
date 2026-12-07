# 开发环境变量装配：从 keys.local.txt 读取密钥注入进程（不进 Git/不进 jar）
# 用法：pwsh -File scripts\env-dev.ps1  然后同会话内 .\mvnw spring-boot:run
# 或在 IDEA Run Configuration 里直接配同名环境变量（推荐，一次配好）
$keyFile = Join-Path $PSScriptRoot '..\keys.local.txt'
if (-not (Test-Path $keyFile)) { Write-Error "缺少 $keyFile（格式见 README 环境变量表）"; exit 1 }

$raw = Get-Content $keyFile -Raw
$sk  = [regex]::Match($raw, 'sk-[^\s}]+').Value
$ark = [regex]::Match($raw, '(ark-[A-Za-z0-9-]+)').Value

if ($sk)  { $env:GLIMMER_QWEN_API_KEY   = $sk;  Write-Host "GLIMMER_QWEN_API_KEY   <- Bailian (len $($sk.Length))" }
if ($ark) { $env:GLIMMER_DOUBAO_API_KEY = $ark; Write-Host "GLIMMER_DOUBAO_API_KEY <- Doubao (len $($ark.Length))" }

# 脱敏注入：yml 中 PG_HOST/PG_USER/PG_PASSWORD/MAIL_PASSWORD 均为占位默认，
# 真实值只存在于 keys.local.txt（gitignore）
$pgHost = [regex]::Match($raw, 'PG_HOST\s*=\s*(\S+)').Groups[1].Value
$pgUser = [regex]::Match($raw, 'PG_USER\s*=\s*(\S+)').Groups[1].Value
$pgp    = [regex]::Match($raw, 'PG_PASSWORD\s*=\s*(\S+)').Groups[1].Value
$mailp  = [regex]::Match($raw, 'MAIL_PASSWORD\s*=\s*(\S+)').Groups[1].Value
if ($pgHost) { $env:PG_HOST       = $pgHost; Write-Host "PG_HOST                <- PG (masked: $($pgHost -replace '\d','#'))" }
if ($pgUser) { $env:PG_USER       = $pgUser; Write-Host "PG_USER                <- PG (len $($pgUser.Length))" }
if ($pgp)    { $env:PG_PASSWORD   = $pgp;    Write-Host "PG_PASSWORD            <- PG (len $($pgp.Length))" }
if ($mailp)  { $env:MAIL_PASSWORD = $mailp;  Write-Host "MAIL_PASSWORD          <- 163 (len $($mailp.Length))" }

# 豆包 Character 实测模型名（账号需先在 Ark 控制台开通模型服务，否则 ModelNotOpen）
if (-not $env:GLIMMER_DOUBAO_MODEL) { $env:GLIMMER_DOUBAO_MODEL = 'doubao-seed-character-251128' }
# dev 弱 AES 密钥已在 application-dev.yml 内置；生产必须外部注入真实 32B Base64
Write-Host "DOUBAO_MODEL=$($env:GLIMMER_DOUBAO_MODEL)"
