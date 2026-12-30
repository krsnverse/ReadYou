param([Parameter(Mandatory=$true)][string]$Zip)
$ErrorActionPreference = "Stop"
$adb = Join-Path $PSScriptRoot "adb.exe"
if (!(Test-Path $adb)) { $adb = (Get-Command adb.exe).Source }
$devices = @(& $adb devices | Where-Object { $_ -match '^\S+\s+device$' })
if ($devices.Count -ne 1) { throw "Connect exactly one authorised Android device with adb connect first." }
$serial = ($devices[0] -split '\s+')[0]
$dir = Join-Path $env:TEMP ([guid]::NewGuid().ToString())
try {
  Expand-Archive -LiteralPath $Zip -DestinationPath $dir
  $files = @(Get-ChildItem -LiteralPath $dir -Recurse -Filter *.apk -File)
  if ($files.Count -gt 1) {
    $abi = (& $adb -s $serial shell getprop ro.product.cpu.abi).Trim()
    $files = @($files | Where-Object { $_.Name.Contains($abi) })
  }
  if ($files.Count -ne 1) { throw "Could not select a unique APK. Nothing installed." }
  Write-Host "Updating $serial with $($files[0].Name)"
  & $adb -s $serial install -r $files[0].FullName
  if ($LASTEXITCODE -ne 0) { throw "Update failed. Keep the existing app installed." }
} finally {
  if (Test-Path $dir) { Remove-Item -LiteralPath $dir -Recurse -Force }
}
