# 激活后验证：读 keys.local.txt 的 Ark key + 模型 ID，直连方舟打一发
$ErrorActionPreference = 'Stop'
$raw = Get-Content "$PSScriptRoot\..\keys.local.txt" -Raw
$ak  = [regex]::Match($raw, 'ark-[A-Za-z0-9-]+').Value
$am  = [regex]::Match($raw, '(doubao-[A-Za-z0-9.-]+)').Groups[1].Value
if (-not $ak) { Write-Host '未找到 ark- 开头的 key' -ForegroundColor Red; exit 1 }
if (-not $am) { $am = 'doubao-seed-character-251128' }
Write-Host "model=$am  key=$($ak.Substring(0,[Math]::Min(12,$ak.Length)))..."
$json = '{"model":"' + $am + '","messages":[{"role":"user","content":"你是顾文，温柔陪伴。用户说：今晚加班到十点好累。回一两句。"}],"stream":false,"temperature":0.9}'
$body = [Text.Encoding]::UTF8.GetBytes($json)
try {
  $r = Invoke-RestMethod -Uri 'https://ark.cn-beijing.volces.com/api/v3/chat/completions' -Method Post -TimeoutSec 40 -Headers @{ Authorization = "Bearer $ak" } -ContentType 'application/json; charset=utf-8' -Body $body
  Write-Host 'OK 已激活' -ForegroundColor Green
  Write-Host ($r.choices[0].message.content)
  Write-Host ('usage: ' + ($r.usage | ConvertTo-Json -Compress))
} catch {
  Write-Host ('FAIL: ' + $_.Exception.Message) -ForegroundColor Red
  if ($_.ErrorDetails -and $_.ErrorDetails.Message) {
    Write-Host ('body: ' + $_.ErrorDetails.Message) -ForegroundColor Yellow
    if ($_.ErrorDetails.Message -match 'ModelNotOpen') { Write-Host '-> 模型未开通：控制台-火山方舟-模型广场 点「开通」' -ForegroundColor Cyan }
    if ($_.ErrorDetails.Message -match 'ModelNotFound') { Write-Host "-> 模型ID不存在：核对 $am 准确版本号（以控制台为准）" -ForegroundColor Cyan }
    if ($_.ErrorDetails.Message -match 'Authentication|InvalidApiKey|AccessDenied') { Write-Host '-> key 无效/区域不符/无权限' -ForegroundColor Cyan }
  }
}
