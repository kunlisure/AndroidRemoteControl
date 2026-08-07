# 手动下载APK构建所需依赖库
$libsDir = "H:\AndroidRemoteControl\app\libs"
New-Item -ItemType Directory -Force -Path $libsDir | Out-Null

$deps = @(
    # Java-WebSocket
    @{ Url = "https://repo1.maven.org/maven2/org/java-websocket/Java-WebSocket/1.5.3/Java-WebSocket-1.5.3.jar"; File = "Java-WebSocket-1.5.3.jar" },
    # NanoHTTPD
    @{ Url = "https://repo1.maven.org/maven2/org/nanohttpd/nanohttpd/2.3.1/nanohttpd-2.3.1.jar"; File = "nanohttpd-2.3.1.jar" },
    # AndroidX AppCompat
    @{ Url = "https://repo1.maven.org/maven2/androidx/appcompat/appcompat/1.6.1/appcompat-1.6.1.aar"; File = "appcompat-1.6.1.aar" },
    # AndroidX Core
    @{ Url = "https://repo1.maven.org/maven2/androidx/core/core/1.10.1/core-1.10.1.aar"; File = "core-1.10.1.aar" },
    # AndroidX Activity
    @{ Url = "https://repo1.maven.org/maven2/androidx/activity/activity/1.8.0/activity-1.8.0.aar"; File = "activity-1.8.0.aar" },
    # AndroidX Annotation
    @{ Url = "https://repo1.maven.org/maven2/androidx/annotation/annotation/1.6.0/annotation-1.6.0.jar"; File = "annotation-1.6.0.jar" },
    # AndroidX Fragment
    @{ Url = "https://repo1.maven.org/maven2/androidx/fragment/fragment/1.7.0/fragment-1.7.0.aar"; File = "fragment-1.7.0.aar" },
    # AndroidX Lifecycle
    @{ Url = "https://repo1.maven.org/maven2/androidx/lifecycle/lifecycle-common/2.6.1/lifecycle-common-2.6.1.jar"; File = "lifecycle-common-2.6.1.jar" },
    # Google Material
    @{ Url = "https://repo1.maven.org/maven2/com/google/android/material/material/1.9.0/material-1.9.0.aar"; File = "material-1.9.0.aar" },
    # AndroidX ConstraintLayout
    @{ Url = "https://repo1.maven.org/maven2/androidx/constraintlayout/constraintlayout/2.1.4/constraintlayout-2.1.4.aar"; File = "constraintlayout-2.1.4.aar" },
    # AndroidX RecyclerView
    @{ Url = "https://repo1.maven.org/maven2/androidx/recyclerview/recyclerview/1.3.0/recyclerview-1.3.0.aar"; File = "recyclerview-1.3.0.aar" },
    # AndroidX ViewPager2
    @{ Url = "https://repo1.maven.org/maven2/androidx/viewpager2/viewpager2/1.0.0/viewpager2-1.0.0.aar"; File = "viewpager2-1.0.0.aar" },
    # AndroidX DrawerLayout
    @{ Url = "https://repo1.maven.org/maven2/androidx/drawerlayout/drawerlayout/1.2.0/drawerlayout-1.2.0.aar"; File = "drawerlayout-1.2.0.aar" },
    # AndroidX SwipeRefreshLayout
    @{ Url = "https://repo1.maven.org/maven2/androidx/swiperefreshlayout/swiperefreshlayout/1.1.0/swiperefreshlayout-1.1.0.aar"; File = "swiperefreshlayout-1.1.0.aar" },
    # AndroidX CardView
    @{ Url = "https://repo1.maven.org/maven2/androidx/cardview/cardview/1.0.0/cardview-1.0.0.aar"; File = "cardview-1.0.0.aar" },
    # AndroidX Preference
    @{ Url = "https://repo1.maven.org/maven2/androidx/preference/preference/1.2.0/preference-1.2.0.aar"; File = "preference-1.2.0.aar" },
    # AndroidX Loader
    @{ Url = "https://repo1.maven.org/maven2/androidx/loader/loader/1.1.0/loader-1.1.0.aar"; File = "loader-1.1.0.aar" },
    # AndroidX CoordinatorLayout
    @{ Url = "https://repo1.maven.org/maven2/androidx/coordinatorlayout/coordinatorlayout/1.2.0/coordinatorlayout-1.2.0.aar"; File = "coordinatorlayout-1.2.0.aar" },
    # AndroidX VectorDrawable
    @{ Url = "https://repo1.maven.org/maven2/androidx/vectordrawable/vectordrawable/1.1.0/vectordrawable-1.1.0.aar"; File = "vectordrawable-1.1.0.aar" },
    # AndroidX Core KTX (small, used by AppCompat)
    @{ Url = "https://repo1.maven.org/maven2/androidx/core/core-ktx/1.12.0/core-ktx-1.12.0.aar"; File = "core-ktx-1.12.0.aar" },
    # Kotlin stdlib (needed by core-ktx)
    @{ Url = "https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/1.9.10/kotlin-stdlib-1.9.10.jar"; File = "kotlin-stdlib-1.9.10.jar" },
    # Kotlin coroutines (needed by lifecycle)
    @{ Url = "https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-android/1.7.3/kotlinx-coroutines-android-1.7.3.jar"; File = "kotlinx-coroutines-android-1.7.3.jar" },
    @{ Url = "https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-core/1.7.3/kotlinx-coroutines-core-1.7.3.jar"; File = "kotlinx-coroutines-core-1.7.3.jar" },
    # OkHttp (needed by some libs)
    @{ Url = "https://repo1.maven.org/maven2/com/squareup/okhttp3/okhttp/4.11.0/okhttp-4.11.0.jar"; File = "okhttp-4.11.0.jar" },
    # Okio
    @{ Url = "https://repo1.maven.org/maven2/com/squareup/okio/okio-jvm/3.1.0/okio-jvm-3.1.0.jar"; File = "okio-jvm-3.1.0.jar" },
    # BouncyCastle (for SSL in NanoHTTPD/WebSocket)
    @{ Url = "https://repo1.maven.org/maven2/org/bouncycastle/bcprov-jdk15on/1.70/bcprov-jdk15on-1.70.jar"; File = "bcprov-jdk15on-1.70.jar" },
    # SLF4J (needed by some libs)
    @{ Url = "https://repo1.maven.org/maven2/org/slf4j/slf4j-api/1.7.36/slf4j-api-1.7.36.jar"; File = "slf4j-api-1.7.36.jar" },
    # Core SplashScreen (Android 12+ splash)
    @{ Url = "https://repo1.maven.org/maven2/androidx/core/core-splashscreen/1.0.1/core-splashscreen-1.0.1.aar"; File = "core-splashscreen-1.0.1.aar" },
    # WindowInsets (needed by AppCompat)
    @{ Url = "https://repo1.maven.org/maven2/androidx/activity/activity/1.8.0/activity-1.8.0.aar"; File = "activity-1.8.0-dup.aar" }
)

$success = 0
$failed = 0
foreach ($dep in $deps) {
    $outPath = Join-Path $libsDir $dep.File
    if (Test-Path $outPath -and (Get-Item $outPath).Length -gt 100) {
        Write-Host "SKIP: $($dep.File) already exists"
        $success++
        continue
    }
    try {
        Write-Host "Downloading $($dep.File)..."
        curl.exe -L -o $outPath $dep.Url --connect-timeout 10 --max-time 60 --silent 2>&1
        if (Test-Path $outPath -and (Get-Item $outPath).Length -gt 100) {
            $size = [math]::Round((Get-Item $outPath).Length / 1KB, 1)
            Write-Host "  OK ($size KB)"
            $success++
        } else {
            Write-Host "  FAILED"
            $failed++
            if (Test-Path $outPath) { Remove-Item $outPath -Force -ErrorAction SilentlyContinue }
        }
    } catch {
        Write-Host "  ERROR: $_"
        $failed++
    }
}

Write-Host "`nDone: $success succeeded, $failed failed"
