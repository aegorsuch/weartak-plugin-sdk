$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 2
if (-not (Get-Command java -ErrorAction SilentlyContinue) -or -not (Get-Command javac -ErrorAction SilentlyContinue)) {
    throw 'Windows runner image must provide JDK 17'
}
$version = (& javac -version | Out-String)
if ($LASTEXITCODE -ne 0 -or $version -notmatch '^javac 17([.\s]|$)') { throw 'Windows runner image must provide JDK 17' }
if (-not $env:ANDROID_HOME) { throw 'ANDROID_HOME is required' }
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$archive = Join-Path $env:CI_PROJECT_DIR 'android-command-line-tools-windows.zip'
$extract = Join-Path $env:CI_PROJECT_DIR 'android-command-line-tools-windows'
try {
    Invoke-WebRequest -UseBasicParsing -Uri 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' -OutFile $archive
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne '4d6931209eebb1bfb7c7e8b240a6a3cb3ab24479ea294f3539429574b1eec862') {
        throw 'Android command-line tools hash mismatch'
    }
    Expand-Archive -LiteralPath $archive -DestinationPath $extract
    $tools = Join-Path $env:ANDROID_HOME 'cmdline-tools'
    New-Item -ItemType Directory -Force -Path $tools | Out-Null
    Move-Item -LiteralPath (Join-Path $extract 'cmdline-tools') -Destination (Join-Path $tools 'latest')
    $manager = Join-Path $tools 'latest\bin\sdkmanager.bat'
    (1..100 | ForEach-Object { 'y' }) | & $manager "--sdk_root=$env:ANDROID_HOME" --licenses | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Android SDK license setup failed' }
    & $manager "--sdk_root=$env:ANDROID_HOME" 'platforms;android-34' 'build-tools;34.0.0'
    if ($LASTEXITCODE -ne 0) { throw 'Android SDK package installation failed' }
} finally {
    if (Test-Path -LiteralPath $archive) { Remove-Item -LiteralPath $archive -Force }
    if (Test-Path -LiteralPath $extract) { Remove-Item -LiteralPath $extract -Recurse -Force }
}
