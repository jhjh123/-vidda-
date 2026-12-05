# Build com.ju.signalkey WITHOUT Gradle (aapt2 + javac + d8 + zipalign + apksigner).
# Use this when the machine has Android SDK build-tools but no Gradle / Android Studio.
#
#   powershell -ExecutionPolicy Bypass -File .\build-aapt2.ps1
#   powershell -ExecutionPolicy Bypass -File .\build-aapt2.ps1 -SdkRoot "D:\Android\Sdk"
#
param(
    [string]$ProjectRoot = $PSScriptRoot,
    [string]$SdkRoot = "",
    [string]$OutApk = ""
)

$ErrorActionPreference = 'Stop'

function Find-Sdk {
    param([string]$hint)
    if ($hint -and (Test-Path -LiteralPath $hint)) { return $hint }
    foreach ($c in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))) {
        if ($c -and (Test-Path -LiteralPath $c)) { return $c }
    }
    throw "Android SDK not found. Pass -SdkRoot <path> or set ANDROID_HOME."
}

$Sdk      = Find-Sdk $SdkRoot
$App      = Join-Path $ProjectRoot 'app\src\main'
$Manifest = Join-Path $App 'AndroidManifest.xml'
$Pkg      = 'com.ju.signalkey'

# newest build-tools that actually has aapt2 + d8
$bt = Get-ChildItem -LiteralPath (Join-Path $Sdk 'build-tools') -Directory |
      Where-Object { (Test-Path (Join-Path $_.FullName 'aapt2.exe')) -and (Test-Path (Join-Path $_.FullName 'd8.bat')) } |
      Sort-Object { [version]($_.Name -replace '[^\d\.].*$','') } -Descending |
      Select-Object -First 1
if (-not $bt) { throw "No build-tools with aapt2.exe + d8.bat under $Sdk\build-tools" }
$BtDir = $bt.FullName

# platform jar: prefer 30, else newest
$platforms = Get-ChildItem -LiteralPath (Join-Path $Sdk 'platforms') -Directory -ErrorAction Stop
$plat = $platforms | Where-Object { $_.Name -eq 'android-30' } | Select-Object -First 1
if (-not $plat) { $plat = $platforms | Sort-Object Name -Descending | Select-Object -First 1 }
$AndroidJar = Join-Path $plat.FullName 'android.jar'

# JDK
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) {
    $javac = (Get-Command javac.exe -ErrorAction SilentlyContinue).Source
    if (-not $javac) { throw "javac not found. Set JAVA_HOME to a JDK 8/11/17." }
    $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $javac)
}

Write-Host "SDK        : $Sdk"
Write-Host "build-tools: $($bt.Name)"
Write-Host "android.jar: $AndroidJar"
Write-Host "JDK        : $env:JAVA_HOME"

$Work = Join-Path $ProjectRoot 'build\aapt2'
if (Test-Path -LiteralPath $Work) { Remove-Item -LiteralPath $Work -Recurse -Force }
New-Item -ItemType Directory -Force -Path "$Work\gen","$Work\classes" | Out-Null

Write-Host '[1/6] aapt2 compile res'
& (Join-Path $BtDir 'aapt2.exe') compile --dir (Join-Path $App 'res') -o "$Work\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host '[2/6] aapt2 link (package from AndroidManifest.xml)'
& (Join-Path $BtDir 'aapt2.exe') link `
    -I $AndroidJar `
    --manifest $Manifest `
    --java "$Work\gen" `
    --min-sdk-version 17 `
    --target-sdk-version 25 `
    --version-code 8 `
    --version-name 1.7 `
    --auto-add-overlay `
    -o "$Work\base.apk" `
    "$Work\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host '[3/6] javac (UTF-8 source)'
$srcs = @(Get-ChildItem -Path (Join-Path $App 'java') -Recurse -Filter *.java | ForEach-Object FullName) +
        @(Get-ChildItem -Path "$Work\gen" -Recurse -Filter *.java | ForEach-Object FullName)
& (Join-Path $env:JAVA_HOME 'bin\javac.exe') -encoding UTF-8 -source 8 -target 8 `
    -bootclasspath $AndroidJar -d "$Work\classes" @srcs
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host '[4/6] d8 -> classes.dex'
$classFiles = Get-ChildItem -Path "$Work\classes" -Recurse -Filter *.class | ForEach-Object FullName
$a = @('--min-api','17','--output',"$Work","--lib",$AndroidJar) + $classFiles
& (Join-Path $BtDir 'd8.bat') @a
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host '[5/6] put classes.dex into base.apk'
Copy-Item -LiteralPath "$Work\base.apk" -Destination "$Work\unsigned.apk" -Force
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::Open("$Work\unsigned.apk", 'Update')
try {
    $e = $zip.CreateEntry('classes.dex', [IO.Compression.CompressionLevel]::Optimal)
    $s = $e.Open()
    try { $bytes = [IO.File]::ReadAllBytes("$Work\classes.dex"); $s.Write($bytes, 0, $bytes.Length) }
    finally { $s.Dispose() }
} finally { $zip.Dispose() }

Write-Host '[6/6] zipalign + apksigner'
& (Join-Path $BtDir 'zipalign.exe') -f -p 4 "$Work\unsigned.apk" "$Work\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

$ks = Join-Path $Work 'debug.keystore'
if (-not (Test-Path -LiteralPath $ks)) {
    # cmd /c keeps keytool's chatter off PowerShell's stderr (5.1 would treat it as a terminating error)
    $kt = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
    cmd /c "`"$kt`" -genkeypair -keystore `"$ks`" -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname `"CN=Android Debug,O=Android,C=US`" >nul 2>&1"
    if (-not (Test-Path -LiteralPath $ks)) { throw "keytool failed to create debug.keystore" }
}
& (Join-Path $BtDir 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android `
    --out "$Work\signed.apk" "$Work\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

if (-not $OutApk) { $OutApk = Join-Path $ProjectRoot 'build\SignalKey-v1.7.apk' }
Copy-Item -LiteralPath "$Work\signed.apk" -Destination $OutApk -Force

$h = (Get-FileHash -LiteralPath $OutApk -Algorithm SHA256).Hash
Write-Host ""
Write-Host "APK   : $OutApk"
Write-Host "bytes : $((Get-Item -LiteralPath $OutApk).Length)"
Write-Host "sha256: $h"
Write-Host "install: adb install -r `"$OutApk`""
