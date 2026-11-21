$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Set-StrictMode -Version 2
if (-not $env:ANDROID_HOME) { throw 'ANDROID_HOME is required' }
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
$jdkArchive = Join-Path $env:CI_PROJECT_DIR 'temurin-jdk17-windows.zip'
$jdkRoot = Join-Path $env:CI_PROJECT_DIR '.jdk17'
$archive = Join-Path $env:CI_PROJECT_DIR 'android-command-line-tools-windows.zip'
$extract = Join-Path $env:CI_PROJECT_DIR 'android-command-line-tools-windows'
$answers = Join-Path $env:CI_PROJECT_DIR 'android-sdk-license-answers.txt'
try {
    Write-Output 'Downloading pinned JDK 17'
    Invoke-WebRequest -UseBasicParsing -TimeoutSec 300 -Uri 'https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_windows_hotspot_17.0.21.1_2.zip' -OutFile $jdkArchive
    if ((Get-FileHash -LiteralPath $jdkArchive -Algorithm SHA256).Hash -ne 'eafba0944f777abdc74d5aad16049c9b5a1275b6ce99e2939ba9f7f3e6f08c87') {
        throw 'JDK archive hash mismatch'
    }
    Write-Output 'Extracting verified JDK 17'
    Expand-Archive -LiteralPath $jdkArchive -DestinationPath $jdkRoot
    $jdkDirectories = @(Get-ChildItem -LiteralPath $jdkRoot -Directory)
    if ($jdkDirectories.Count -ne 1) { throw 'Unexpected JDK archive layout' }
    $env:JAVA_HOME = $jdkDirectories[0].FullName
    $env:PATH = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:PATH
    $version = (& javac -version | Out-String)
    if ($LASTEXITCODE -ne 0 -or $version -notmatch '^javac 17([.\s]|$)') { throw 'JDK 17 setup failed' }
    Write-Output 'Downloading pinned Android command-line tools'
    Invoke-WebRequest -UseBasicParsing -TimeoutSec 300 -Uri 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' -OutFile $archive
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne '4d6931209eebb1bfb7c7e8b240a6a3cb3ab24479ea294f3539429574b1eec862') {
        throw 'Android command-line tools hash mismatch'
    }
    Write-Output 'Extracting verified Android command-line tools'
    Expand-Archive -LiteralPath $archive -DestinationPath $extract
    $tools = Join-Path $env:ANDROID_HOME 'cmdline-tools'
    New-Item -ItemType Directory -Force -Path $tools | Out-Null
    Move-Item -LiteralPath (Join-Path $extract 'cmdline-tools') -Destination (Join-Path $tools 'latest')
    $manager = Join-Path $tools 'latest\bin\sdkmanager.bat'
    Write-Output 'Installing Android SDK packages'
    [IO.File]::WriteAllLines($answers, [string[]]@(1..100 | ForEach-Object { 'y' }), [Text.Encoding]::ASCII)
    & $env:ComSpec /d /c "`"$manager`" `"--sdk_root=$env:ANDROID_HOME`" --licenses < `"$answers`""
    if ($LASTEXITCODE -ne 0) { throw 'Android SDK license setup failed' }
    & $manager "--sdk_root=$env:ANDROID_HOME" 'platforms;android-34' 'build-tools;34.0.0'
    if ($LASTEXITCODE -ne 0) { throw 'Android SDK package installation failed' }
} finally {
    if (Test-Path -LiteralPath $jdkArchive) { Remove-Item -LiteralPath $jdkArchive -Force }
    if (Test-Path -LiteralPath $archive) { Remove-Item -LiteralPath $archive -Force }
    if (Test-Path -LiteralPath $answers) { Remove-Item -LiteralPath $answers -Force }
    if (Test-Path -LiteralPath $extract) { Remove-Item -LiteralPath $extract -Recurse -Force }
}
