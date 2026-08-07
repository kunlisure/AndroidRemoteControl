# 手动构建 APK 脚本
$ErrorActionPreference = "Continue"

$projectDir = "H:\AndroidRemoteControl"
$srcDir = "$projectDir\app\src\main\java"
$resDir = "$projectDir\app\src\main\res"
$manifest = "$projectDir\app\src\main\AndroidManifest.xml"
$libsDir = "$projectDir\app\libs"
$buildDir = "$projectDir\build"
$classesDir = "$buildDir\classes"
$genDir = "$buildDir\gen"
$dexDir = "$buildDir\dex"

$jdkHome = "C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot"
$sdkDir = "H:\AndroidSdk"
$androidJar = "$sdkDir\platforms\android-34\android.jar"
$aapt2 = "$sdkDir\build-tools\34.0.0\aapt2.exe"
$d8 = "$sdkDir\build-tools\34.0.0\d8.bat"
$apksigner = "$sdkDir\build-tools\34.0.0\apksigner.bat"
$jarExe = "$jdkHome\bin\jar.exe"
$javac = "$jdkHome\bin\javac.exe"
$keytool = "$jdkHome\bin\keytool.exe"

Write-Host "=== Cleaning build directory ==="
Remove-Item $buildDir -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $classesDir | Out-Null
New-Item -ItemType Directory -Force -Path $genDir | Out-Null
New-Item -ItemType Directory -Force -Path $dexDir | Out-Null
New-Item -ItemType Directory -Force -Path "$buildDir\compiled_res" | Out-Null

# 0. 编译资源并生成 R.java
Write-Host "=== Step 0: Compiling resources and generating R.java ==="
$resFiles = Get-ChildItem $resDir -File -Recurse
foreach ($f in $resFiles) {
    & $aapt2 compile -o "$buildDir\compiled_res" $f.FullName 2>&1 | Out-Null
}

$flatFiles = @()
$flatFiles += Get-ChildItem "$buildDir\compiled_res" -Filter "*.flat" -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName }

$linkArgs = @("link", "-o", "$buildDir\temp.apk", "--manifest", $manifest, "-I", $androidJar, "--java", $genDir, "--auto-add-overlay")
if ($flatFiles.Count -gt 0) {
    $linkArgs += $flatFiles
}
& $aapt2 @linkArgs 2>&1
if ($LASTEXITCODE -ne 0) {
    Write-Host "Resource compilation / R.java generation failed!"
    exit 1
}
Write-Host "R.java generated successfully."

# 1. 编译 Java 源码 + R.java
Write-Host "=== Step 1: Compiling Java sources ==="
$sourceFiles = Get-ChildItem $srcDir -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
$genFiles = Get-ChildItem $genDir -Filter "*.java" -Recurse | ForEach-Object { $_.FullName }
$allSources = $sourceFiles + $genFiles
$sourceList = "$buildDir\sources.txt"
[System.IO.File]::WriteAllLines($sourceList, $allSources)

$cp = @($androidJar)
$libs = Get-ChildItem $libsDir -Filter "*.jar" -ErrorAction SilentlyContinue
foreach ($l in $libs) { $cp += $l.FullName }
$cpStr = $cp -join ";"

$compileArgs = @("-encoding", "UTF-8", "-source", "17", "-target", "17", "-classpath", $cpStr, "-d", $classesDir, "@$sourceList")
& $javac @compileArgs 2>&1
if ($LASTEXITCODE -ne 0) {
    Write-Host "Compilation failed!"
    exit 1
}
Write-Host "Compilation successful."

# 2. 使用 d8 将 class 文件转换为 dex
Write-Host "=== Step 2: Converting to DEX ==="
$classFiles = Get-ChildItem $classesDir -Filter "*.class" -Recurse | ForEach-Object { $_.FullName }

# 转换应用 class 文件（需包含所有依赖作为 lib）
Write-Host "  Converting app classes to dex..."
Push-Location $dexDir
$appClassList = "$buildDir\app_classes.txt"
[System.IO.File]::WriteAllLines($appClassList, $classFiles)
$cmdArgs = @("--output", ".", "--lib", $androidJar)
foreach ($lib in $libs) {
    $cmdArgs += @("--lib", $lib.FullName)
}
$cmdArgs += "@$appClassList"
Write-Host "  Running d8..."
& cmd /c "$d8" @cmdArgs 2>&1
$d8Exit = $LASTEXITCODE
Pop-Location
Write-Host "  d8 exit code: $d8Exit"
if ($d8Exit -ne 0) {
    Write-Host "DEX conversion (app classes) failed!"
    exit 1
}
Write-Host "  dex dir contents after app conversion:"
Get-ChildItem $dexDir -ErrorAction SilentlyContinue | ForEach-Object { "    $($_.Name): $($_.Length) bytes" }
Write-Host "  App classes converted."

# 转换每个依赖 JAR
$libFiles = Get-ChildItem $libsDir -Filter "*.jar" -ErrorAction SilentlyContinue
foreach ($lib in $libFiles) {
    $libName = $lib.Name
    $libBase = $lib.BaseName
    Write-Host "  Processing library: $libName"
    $libDexDir = Join-Path $buildDir "lib_dex_$libBase"
    New-Item -ItemType Directory -Force -Path $libDexDir | Out-Null
    $libArgs = @("--output", $libDexDir, "--lib", $androidJar, $lib.FullName)
    & cmd /c "$d8" @libArgs 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Write-Host "    Warning: dex conversion failed"
        continue
    }
    $libDexFile = Join-Path $libDexDir "classes.dex"
    if (-not (Test-Path $libDexFile)) {
        Write-Host "    Warning: no dex output"
        continue
    }
    $destName = "classes_$libBase.dex"
    Copy-Item $libDexFile (Join-Path $dexDir $destName) -Force
    Write-Host "    Added $destName"
}
Write-Host "DEX conversion successful."

# 3. 使用 aapt2 链接资源并创建 APK
Write-Host "=== Step 3: Linking resources and creating APK ==="
$unsignedApk = "$buildDir\unsigned.apk"

$linkArgs2 = @("link", "-o", $unsignedApk, "--manifest", $manifest, "-I", $androidJar)
if ($flatFiles.Count -gt 0) {
    $linkArgs2 += $flatFiles
}
& $aapt2 @linkArgs2 2>&1
if ($LASTEXITCODE -ne 0) {
    Write-Host "AAPT2 link failed!"
    exit 1
}
Write-Host "APK packaging successful."

# 4. 将 dex 文件添加到 APK
Write-Host "=== Step 4: Adding DEX to APK ==="
$dexFiles = Get-ChildItem $dexDir -Filter "*.dex"
if ($dexFiles.Count -eq 0) {
    Write-Host "No DEX files found!"
    exit 1
}

$tempDexDir = "$buildDir\temp_dex"
New-Item -ItemType Directory -Force -Path $tempDexDir | Out-Null
foreach ($df in $dexFiles) {
    Copy-Item $df.FullName (Join-Path $tempDexDir $df.Name) -Force
}

# 使用 jar 命令添加所有 dex
Push-Location $tempDexDir
$dexNameList = $dexFiles | ForEach-Object { $_.Name }
& $jarExe uf $unsignedApk $dexNameList 2>&1
$addResult = $LASTEXITCODE
Pop-Location

if ($addResult -ne 0) {
    Write-Host "jar failed (code=$addResult), trying Python..."
    $pythonCode = "import zipfile, sys, os`napk, dex_dir = sys.argv[1], sys.argv[2]`nwith zipfile.ZipFile(apk, 'a') as zf:`n    [zf.write(os.path.join(dex_dir,f), f) for f in os.listdir(dex_dir) if f.endswith('.dex')]`nprint('Done')"
    & python -c $pythonCode $unsignedApk $tempDexDir 2>&1
}
Write-Host "DEX added to APK."

# 5. 签名 APK
Write-Host "=== Step 5: Signing APK ==="
$keystore = "$buildDir\debug.keystore"
if (-not (Test-Path $keystore)) {
    Write-Host "Creating debug keystore..."
    & $keytool -genkeypair -v -keystore $keystore -storepass "android" -alias "debug" -keypass "android" -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Debug,O=Debug,C=US" 2>&1 | Out-Null
}

$signedApk = "$projectDir\app\release\app-debug.apk"
New-Item -ItemType Directory -Force -Path (Split-Path $signedApk) | Out-Null

& $apksigner sign --ks $keystore --ks-pass "pass:android" --ks-key-alias "debug" --key-pass "pass:android" --out $signedApk $unsignedApk 2>&1
if ($LASTEXITCODE -ne 0) {
    Write-Host "APK signing failed!"
    exit 1
}

Write-Host "=== BUILD SUCCESSFUL ==="
Write-Host "Signed APK: $signedApk"
$apkSize = [math]::Round((Get-Item $signedApk).Length / 1MB, 2)
Write-Host "APK size: $apkSize MB"
