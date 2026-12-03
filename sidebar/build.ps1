param(
    [string]$Sdk = $(if ($env:ANDROID_HOME) {$env:ANDROID_HOME} else {$env:ANDROID_SDK_ROOT}),
    [string]$Ndk,
    [switch]$GeometryTest
)
$ErrorActionPreference = 'Stop'
if (!$Sdk) { throw '請指定 -Sdk 或設定 ANDROID_HOME。' }
$Sdk = (Resolve-Path -LiteralPath $Sdk).Path
if (!$Ndk) { $Ndk = Join-Path $Sdk 'ndk/28.2.13676358' }
$Ndk = (Resolve-Path -LiteralPath $Ndk).Path
function Run([string]$program, [string[]]$arguments) {
    & $program @arguments
    if ($LASTEXITCODE -ne 0) { throw "$program 結束狀態：$LASTEXITCODE" }
}
Push-Location $PSScriptRoot
try {
    $android = [IO.Path]::GetRelativePath($PSScriptRoot, (Join-Path $Sdk 'platforms/android-36/android.jar'))
    $tools = Join-Path $Sdk 'build-tools/36.0.0'
    $clang = Join-Path $Ndk 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe'
    if (!(Test-Path $android) -or !(Test-Path $clang)) { throw '需要 Android SDK 36 與 Android NDK r28c。' }
    $zip = [IO.Compression.ZipFile]
    New-Item -ItemType Directory -Force 'out','../dist','out/generated' | Out-Null
    $jars = @()
    $version = '13.1.5'
    foreach ($name in 'api','provider','aidl','shared') {
        $package = "out/$name-$version.aar"
        $jar = "out/$name-$version.jar"
        if (!(Test-Path $package)) {
            Invoke-WebRequest "https://repo.maven.apache.org/maven2/dev/rikka/shizuku/$name/$version/$name-$version.aar" -OutFile "$package.tmp"
            Move-Item -LiteralPath "$package.tmp" -Destination $package
        }
        $archive = $zip::OpenRead((Join-Path $PSScriptRoot $package))
        try { [IO.Compression.ZipFileExtensions]::ExtractToFile($archive.GetEntry('classes.jar'), (Join-Path $PSScriptRoot $jar), $true) }
        finally { $archive.Dispose() }
        $jars += $jar
    }
    $native = @{}
    foreach ($arch in @(@('arm64-v8a','aarch64-linux-android26'),@('x86_64','x86_64-linux-android26'))) {
        $lib = "out/$($arch[0])-libfreeform_geometry.so"
        Run $clang @("--target=$($arch[1])",'-std=c++17','-O2','-shared','-fPIC','-fvisibility=hidden','-static-libstdc++',
            '-Wl,-z,max-page-size=16384','native/geometry.cpp','native/jni.cpp','-o',$lib)
        $native[$arch[0]] = $lib
    }
    if ($GeometryTest) {
        Run $clang @('--target=aarch64-linux-android26','-std=c++17','-O2','-static-libstdc++',
            'native/geometry.cpp','native/geometry_test.cpp','-o','out/geometry-test-arm64')
    }
    Run (Join-Path $tools 'aapt2.exe') @('compile','--dir','res','-o','out/resources.zip')
    Run (Join-Path $tools 'aapt2.exe') @('link','-I',$android,'--manifest','AndroidManifest.xml','--java','out/generated','-o','out/resources.apk','out/resources.zip')
    Run (Join-Path $tools 'aidl.exe') @('-oout\generated','-Iaidl','aidl\app\freeformwindow\sidebar\ILauncher.aidl')
    $generated = 'out/generated/app/freeformwindow/sidebar/ILauncher.java'
    $lines = Get-Content -LiteralPath $generated | Where-Object { $_ -notmatch '^\s*\* Using:' }
    Set-Content -LiteralPath $generated -Value $lines -Encoding utf8NoBOM
    $classes = New-Item -ItemType Directory -Path ('out/classes-'+[guid]::NewGuid().ToString('N'))
    $classesRelative = [IO.Path]::GetRelativePath($PSScriptRoot, $classes.FullName)
    try {
        $sources = (Get-ChildItem -LiteralPath 'src','out/generated' -Recurse -Filter *.java -File |
            ForEach-Object { [IO.Path]::GetRelativePath($PSScriptRoot, $_.FullName) })
        Run 'javac' (@('-encoding','UTF-8','--release','8','-classpath',((@($android)+$jars)-join ';'),'-d',$classesRelative)+$sources)
        Run 'jar' @('cf','out/app.jar','-C',$classesRelative,'.')
    } finally {
        $resolved = (Resolve-Path -LiteralPath $classes.FullName).Path
        $out = (Resolve-Path -LiteralPath 'out').Path
        if ([IO.Path]::GetDirectoryName($resolved) -ne $out -or $classes.Name -notmatch '^classes-[a-f0-9]{32}$') { throw '建置暫存路徑不正確。' }
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
    Run (Join-Path $tools 'd8.bat') (@('--lib',$android,'--min-api','26','--output','out/dex.zip','out/app.jar')+$jars)
    $apk = $zip::Open((Join-Path $PSScriptRoot 'out/resources.apk'), [IO.Compression.ZipArchiveMode]::Update)
    $dex = $zip::OpenRead((Join-Path $PSScriptRoot 'out/dex.zip'))
    try {
        foreach ($entry in $dex.Entries) {
            $inputStream = $entry.Open(); $outputStream = $apk.CreateEntry($entry.FullName).Open()
            try { $inputStream.CopyTo($outputStream) }
            finally { $inputStream.Dispose(); $outputStream.Dispose() }
        }
        foreach ($arch in $native.Keys) {
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($apk,(Join-Path $PSScriptRoot $native[$arch]),"lib/$arch/libfreeform_geometry.so") | Out-Null
        }
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($apk,(Join-Path $PSScriptRoot 'SHIZUKU-LICENSE.txt'),'assets/SHIZUKU-LICENSE.txt') | Out-Null
    } finally { $dex.Dispose(); $apk.Dispose() }
    Run (Join-Path $tools 'zipalign.exe') @('-f','4','out/resources.apk','out/aligned.apk')
    if (!(Test-Path 'out/test-signing.jks')) {
        Run 'keytool' @('-genkeypair','-keystore','out/test-signing.jks','-storepass','android','-keypass','android',
            '-alias','androiddebugkey','-dname','CN=Android Debug,O=Android,C=US','-keyalg','RSA','-keysize','2048','-validity','10000')
    }
    $manifest = [xml](Get-Content -LiteralPath AndroidManifest.xml -Raw)
    $name = $manifest.DocumentElement.GetAttribute('versionName','http://schemas.android.com/apk/res/android')
    $final = "../dist/Freeform-window-v$name-Sidebar.apk"
    Run (Join-Path $tools 'apksigner.bat') @('sign','--ks','out/test-signing.jks','--ks-pass','pass:android',
        '--v4-signing-enabled','false','--out',$final,'out/aligned.apk')
    Run (Join-Path $tools 'apksigner.bat') @('verify','--verbose',$final)
    (Resolve-Path -LiteralPath $final).Path
} finally { Pop-Location }
