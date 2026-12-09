param(
    [Parameter(Mandatory)] [uri] $ServerUrl,
    [string] $SdkRoot = $env:ANDROID_HOME
)

$ErrorActionPreference = 'Stop'
if (!$SdkRoot -or !$env:JAVA_HOME) {
    throw 'Set ANDROID_HOME (or pass -SdkRoot) and JAVA_HOME before building.'
}
if (!$ServerUrl.IsAbsoluteUri -or $ServerUrl.Scheme -notin 'http', 'https' -or $ServerUrl.Port -eq 0 -or
    $ServerUrl.AbsolutePath -ne '/' -or $ServerUrl.UserInfo -or $ServerUrl.Query -or $ServerUrl.Fragment) {
    throw 'Pass a server origin such as http://192.168.1.10:8000 or https://gym.example.org.'
}
if ($ServerUrl.Scheme -eq 'http' -and $ServerUrl.Host -notmatch '^(10\.\d{1,3}|192\.168|172\.(1[6-9]|2[0-9]|3[01]))\.\d{1,3}\.\d{1,3}$') {
    throw 'HTTP requires a private IPv4 address. Use HTTPS for public servers.'
}

$buildTools = Join-Path $SdkRoot 'build-tools/35.0.0'
$androidJar = Join-Path $SdkRoot 'platforms/android-35/android.jar'
$javaBin = Join-Path $env:JAVA_HOME 'bin'
$output = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../out'))
$work = Join-Path $output ('apk-' + [guid]::NewGuid().ToString('N'))

function Invoke-BuildTool {
    param([string] $Tool, [string[]] $Arguments)
    & $Tool @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Tool failed with exit code $LASTEXITCODE." }
}

$classes = Join-Path $work 'classes'
$dex = Join-Path $work 'dex'
$generated = Join-Path $work 'generated'
$values = Join-Path $work 'res/values'
New-Item -ItemType Directory -Force $classes, $dex, $generated, $values | Out-Null
try {
    $origin = [Security.SecurityElement]::Escape($ServerUrl.AbsoluteUri)
    '<resources><string name="default_server">{0}</string></resources>' -f $origin |
        Set-Content -LiteralPath (Join-Path $values 'server.xml') -Encoding UTF8

    $resources = Join-Path $work 'resources.zip'
    $serverResource = Join-Path $work 'values_server.arsc.flat'
    $unsigned = Join-Path $work 'unsigned.apk'
    $aligned = Join-Path $work 'aligned.apk'
    $signed = Join-Path $work 'signed.apk'
    $aapt = Join-Path $buildTools 'aapt2.exe'
    Invoke-BuildTool $aapt @('compile', '--dir', (Join-Path $PSScriptRoot 'res'), '-o', $resources)
    Invoke-BuildTool $aapt @('compile', (Join-Path $values 'server.xml'), '-o', $work)
    Invoke-BuildTool $aapt @('link', '-I', $androidJar, '--manifest', (Join-Path $PSScriptRoot 'AndroidManifest.xml'),
        '--java', $generated, '-o', $unsigned, $resources, $serverResource)

    $activity = Join-Path $PSScriptRoot 'src/com/opengym/mobile/MainActivity.java'
    $resourceClass = Join-Path $generated 'com/opengym/mobile/R.java'
    Invoke-BuildTool (Join-Path $javaBin 'javac.exe') @('--release', '11', '-encoding', 'UTF-8',
        '-classpath', $androidJar, '-d', $classes, $activity, $resourceClass)
    $classJar = Join-Path $work 'classes.jar'
    $jarTool = Join-Path $javaBin 'jar.exe'
    Invoke-BuildTool $jarTool @('--create', '--file', $classJar, '-C', $classes, '.')
    Invoke-BuildTool (Join-Path $buildTools 'd8.bat') @('--lib', $androidJar, '--min-api', '24', '--output', $dex, $classJar)
    Invoke-BuildTool $jarTool @('--update', '--file', $unsigned, '-C', $dex, 'classes.dex')
    Invoke-BuildTool (Join-Path $buildTools 'zipalign.exe') @('-f', '4', $unsigned, $aligned)

    $keyDirectory = Join-Path $env:USERPROFILE '.android'
    $keyStore = Join-Path $keyDirectory 'opengym-debug.jks'
    if (!(Test-Path -LiteralPath $keyStore)) {
        New-Item -ItemType Directory -Force $keyDirectory | Out-Null
        Invoke-BuildTool (Join-Path $javaBin 'keytool.exe') @('-genkeypair', '-keystore', $keyStore,
            '-storepass', 'android', '-keypass', 'android', '-alias', 'opengym-debug',
            '-dname', 'CN=OpenGym Debug', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000')
    }

    $signer = Join-Path $buildTools 'apksigner.bat'
    Invoke-BuildTool $signer @('sign', '--ks', $keyStore, '--ks-pass', 'pass:android',
        '--ks-key-alias', 'opengym-debug', '--out', $signed, $aligned)
    Invoke-BuildTool $signer @('verify', '--verbose', $signed)
    $apk = Join-Path $output 'OpenGym-android-debug.apk'
    Copy-Item -LiteralPath $signed -Destination $apk -Force
    Write-Output $apk
} finally {
    $resolvedWork = (Resolve-Path -LiteralPath $work).Path
    if ($resolvedWork.StartsWith($output + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $resolvedWork -Recurse -Force
    }
}
