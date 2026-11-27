$ErrorActionPreference = "Stop"

$pkg  = "com.axlebolt.standoff2"
$port = 27099

adb connect 127.0.0.1:5555 | Out-Host
Start-Sleep -Milliseconds 800

if (-not (adb devices | Select-String "device$")) {
    throw "no adb device. start BlueStacks, enable ADB + root in Settings > Advanced"
}

adb root | Out-Host
Start-Sleep -Milliseconds 800

$helper = "target\x86_64-linux-android\release\s2helper"
if (-not (Test-Path $helper)) {
    throw "helper not built. run: cargo build --release -p s2helper --target x86_64-linux-android"
}

adb push $helper /data/local/tmp/s2helper | Out-Host
adb shell su -c "chmod 755 /data/local/tmp/s2helper" | Out-Host
adb shell su -c "kill `$(pidof s2helper) 2>/dev/null; nohup /data/local/tmp/s2helper $port $pkg >/dev/null 2>&1 &" | Out-Host
Start-Sleep -Milliseconds 500
adb forward tcp:$port tcp:$port | Out-Host

if (-not (Test-Path offsets.json)) {
    Copy-Item offsets.example.json offsets.json
    Write-Host "offsets.json created from example - fill real offsets from dump.ps1 output"
}

& .\target\release\s2host.exe --helper 127.0.0.1:$port --offsets offsets.json --esp --aim
