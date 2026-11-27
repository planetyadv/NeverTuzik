$ErrorActionPreference = "Stop"

$pkg = "com.axlebolt.standoff2"

$apkPath = (adb shell pm path $pkg) -replace "package:", "" -replace "`r", ""
if (-not $apkPath) { throw "package not installed or no adb device" }

adb pull $apkPath base.apk | Out-Host

if (Test-Path lib) { Remove-Item -Recurse -Force lib }
if (Test-Path assets) { Remove-Item -Recurse -Force assets }
tar -xf base.apk lib/arm64-v8a/libil2cpp.so assets/bin/Data/Managed/Metadata/global-metadata.dat

if (Get-Command Il2CppDumper.exe -ErrorAction SilentlyContinue) {
    Il2CppDumper.exe lib/arm64-v8a/libil2cpp.so assets/bin/Data/Managed/Metadata/global-metadata.dat dump | Out-Host
    Write-Host "dump ready: dump/dump.cs, dump/script.json"
} else {
    Write-Host "Il2CppDumper.exe not in PATH. extracted:"
    Write-Host "  lib/arm64-v8a/libil2cpp.so"
    Write-Host "  assets/bin/Data/Managed/Metadata/global-metadata.dat"
}
