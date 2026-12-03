param(
    [Parameter(Mandatory=$true)][string]$Jdk,
    [Parameter(Mandatory=$true)][string]$AndroidJar,
    [Parameter(Mandatory=$true)][string]$MailJar,
    [Parameter(Mandatory=$true)][string]$ActivationJar
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$java = (Resolve-Path -LiteralPath $Jdk).Path
$deps = @($AndroidJar, $MailJar, $ActivationJar) | ForEach-Object { (Resolve-Path -LiteralPath $_).Path }
$build = Join-Path $root '.build\android-test'
$classes = Join-Path $build 'classes'
$keystore = Join-Path $build 'localhost.p12'
New-Item -ItemType Directory -Force $classes | Out-Null
$source = Join-Path $root 'android\app\src\main\java\app\paperwhite\send'
$test = Join-Path $root 'tests\android\TransferSmoke.java'
& "$java\bin\javac.exe" -encoding UTF-8 -cp ($deps -join ';') -d $classes "$source\BookFiles.java" "$source\BookProvider.java" "$source\MailSettings.java" "$source\SiteAddress.java" $test
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
if (-not (Test-Path -LiteralPath $keystore)) {
    & "$java\bin\keytool.exe" -genkeypair -keyalg RSA -storetype PKCS12 -keystore $keystore -storepass localtest -alias localhost -dname CN=localhost -ext SAN=dns:localhost -validity 3650
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
$classpath = (@($classes) + $deps) -join ';'
& "$java\bin\java.exe" "-Djavax.net.ssl.keyStore=$keystore" '-Djavax.net.ssl.keyStorePassword=localtest' "-Djavax.net.ssl.trustStore=$keystore" '-Djavax.net.ssl.trustStorePassword=localtest' -cp $classpath app.paperwhite.send.TransferSmoke
exit $LASTEXITCODE
