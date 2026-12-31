param(
    [string]$OutApk = "build\Orbit-2.0.0.apk",
    [string]$Keystore = "orbit-release.jks",
    [string]$KeyAlias = "orbit",
    [string]$StorePass = "orbit2026"
)
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

# Locate JDK 17
$jdk = Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1
if (-not $jdk) { throw "JDK not found under C:\Program Files\Eclipse Adoptium" }
$env:JAVA_HOME = $jdk.FullName
$javac = Join-Path $jdk.FullName "bin\javac.exe"
$keytool = Join-Path $jdk.FullName "bin\keytool.exe"

# Locate Android SDK tools
$sdkCandidates = @(
    "$env:LOCALAPPDATA\AndroidDevTools\sdk",
    "$env:LOCALAPPDATA\Android\Sdk",
    $env:ANDROID_HOME
)
$sdk = $sdkCandidates | Where-Object { $_ -and (Test-Path (Join-Path $_ "build-tools\34.0.0\aapt2.exe")) } | Select-Object -First 1
if (-not $sdk) { throw "Android SDK with build-tools 34.0.0 not found" }
$bt = Join-Path $sdk "build-tools\34.0.0"
$androidJar = Join-Path $sdk "platforms\android-34\android.jar"
$aapt2 = Join-Path $bt "aapt2.exe"
$d8 = Join-Path $bt "d8.bat"
$zipalign = Join-Path $bt "zipalign.exe"
$apksigner = Join-Path $bt "apksigner.bat"

# Clean build dir
$build = "build"
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force -Path "$build\compiled_res", "$build\classes", "$build\dex", "$build\gen" | Out-Null

Write-Host "[1/6] Compiling resources with aapt2..."
& $aapt2 compile --dir res -o "$build\compiled_res\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/6] Linking APK base & generating R.java..."
& $aapt2 link -o "$build\unaligned.apk" `
    -I $androidJar `
    --manifest AndroidManifest.xml `
    --java "$build\gen" `
    "$build\compiled_res\res.zip" `
    --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Java sources..."
$javaFiles = @(Get-ChildItem -Recurse src, "$build\gen" -Filter "*.java" | ForEach-Object { $_.FullName })
& $javac -source 8 -target 8 -encoding UTF-8 -cp $androidJar -d "$build\classes" $javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/6] Converting bytecode to DEX with d8..."
$classFiles = @(Get-ChildItem -Recurse "$build\classes" -Filter "*.class" | ForEach-Object { $_.FullName })
& $d8 --min-api 30 --lib $androidJar --output "$build\dex" $classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/6] Packaging classes.dex & aligning..."
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open((Resolve-Path "$build\unaligned.apk").Path, [System.IO.Compression.ZipArchiveMode]::Update)
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Resolve-Path "$build\dex\classes.dex").Path, "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
$zip.Dispose()

$aligned = "$build\aligned.apk"
& $zipalign -f -p 4 "$build\unaligned.apk" $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

# Generate signing keystore if missing
if (-not (Test-Path $Keystore)) {
    Write-Host "Generating release keystore $Keystore..."
    & $keytool -genkeypair -v -keystore $Keystore -alias $KeyAlias -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass $StorePass -keypass $StorePass -dname "CN=Orbit Odin,O=Orbit,C=ID" | Out-Null
}

Write-Host "[6/6] Signing APK..."
& $apksigner sign --ks $Keystore --ks-key-alias $KeyAlias --ks-pass "pass:$StorePass" --key-pass "pass:$StorePass" --out $OutApk $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

$size = (Get-Item $OutApk).Length
Write-Host "SUCCESS: $OutApk ($size bytes)"
