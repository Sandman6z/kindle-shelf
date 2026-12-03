param(
    [Parameter(Mandatory=$true)][string]$Jdk,
    [Parameter(Mandatory=$true)][string]$BuildTools,
    [Parameter(Mandatory=$true)][string]$AndroidJar,
    [Parameter(Mandatory=$true)][string]$MailJar,
    [Parameter(Mandatory=$true)][string]$ActivationJar,
    [string]$Output,
    [string]$SigningKey,
    [string]$SigningAlias
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$source = Join-Path $root 'android\app\src\main'
$build = Join-Path $root '.build\android'
$classes = Join-Path $build 'classes'
$dex = Join-Path $build 'dex'
$env:JAVA_HOME = (Resolve-Path -LiteralPath $Jdk).Path
$BuildTools = (Resolve-Path -LiteralPath $BuildTools).Path
$AndroidJar = (Resolve-Path -LiteralPath $AndroidJar).Path
$MailJar = (Resolve-Path -LiteralPath $MailJar).Path
$ActivationJar = (Resolve-Path -LiteralPath $ActivationJar).Path
if (-not $Output) { $Output = Join-Path $root 'artifacts\KindleShelf.apk' }
$Output = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Output)
New-Item -ItemType Directory -Force $classes,$dex,(Split-Path -Parent $Output) | Out-Null

function Invoke-Checked {
    param([string]$Program, [string[]]$Arguments)
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program exited with code $LASTEXITCODE" }
}

$sources = (Get-ChildItem -LiteralPath (Join-Path $source 'java') -Filter '*.java' -Recurse).FullName
Invoke-Checked "$env:JAVA_HOME\bin\javac.exe" (@('--release','8','-encoding','UTF-8',
    '-cp',"$AndroidJar;$MailJar;$ActivationJar",'-d',$classes) + $sources)
Invoke-Checked "$env:JAVA_HOME\bin\jar.exe" @('cf',"$build\app.jar",'-C',$classes,'.')
Invoke-Checked "$BuildTools\d8.bat" @('--release','--min-api','26','--lib',$AndroidJar,
    '--output',$dex,"$build\app.jar",$MailJar,$ActivationJar)
Invoke-Checked "$BuildTools\aapt2.exe" @('compile','--dir',"$source\res",'-o',"$build\res.zip")
Invoke-Checked "$BuildTools\aapt2.exe" @('link','--manifest',"$source\AndroidManifest.xml",
    '-I',$AndroidJar,'-A',"$source\assets",'-o',"$build\unsigned.apk","$build\res.zip")
Invoke-Checked 'python' @("$PSScriptRoot\assemble.py","$build\unsigned.apk",$dex,$MailJar,$ActivationJar)
Invoke-Checked "$BuildTools\zipalign.exe" @('-f','4',"$build\unsigned.apk","$build\aligned.apk")

if ($SigningKey) {
    if (-not $SigningAlias -or -not $env:KINDLE_SIGNING_PASSWORD) {
        throw 'Set -SigningAlias and the KINDLE_SIGNING_PASSWORD environment variable.'
    }
    $key = (Resolve-Path -LiteralPath $SigningKey).Path
    $password = 'env:KINDLE_SIGNING_PASSWORD'
    if ($env:KINDLE_SIGNING_KEY_PASSWORD) {
        $keyPassword = 'env:KINDLE_SIGNING_KEY_PASSWORD'
    } else {
        $keyPassword = $password
    }
} else {
    $key = Join-Path $build 'development.jks'
    $SigningAlias = 'development'
    $password = 'pass:android'
    $keyPassword = $password
    if (-not (Test-Path -LiteralPath $key)) {
        Invoke-Checked "$env:JAVA_HOME\bin\keytool.exe" @('-genkeypair','-keystore',$key,'-storepass',
            'android','-keypass','android','-alias',$SigningAlias,'-keyalg','RSA','-keysize','2048',
            '-validity','3650','-dname','CN=Kindle Shelf Development')
    }
}
Invoke-Checked "$BuildTools\apksigner.bat" @('sign','--ks',$key,'--ks-key-alias',$SigningAlias,
    '--ks-pass',$password,'--key-pass',$keyPassword,'--v4-signing-enabled','false',
    '--out',$Output,"$build\aligned.apk")
Invoke-Checked "$BuildTools\apksigner.bat" @('verify','--verbose',$Output)
