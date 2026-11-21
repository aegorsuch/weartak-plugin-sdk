$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 2

if ($env:CI_DEBUG_TRACE -and $env:CI_DEBUG_TRACE -notin @('false', 'FALSE', '0')) {
    throw 'CI debug tracing must be disabled'
}
foreach ($name in @('CI_JOB_TOKEN', 'CI_PROJECT_DIR', 'ANDROID_HOME', 'GRADLE_USER_HOME')) {
    if (-not [Environment]::GetEnvironmentVariable($name)) { throw "$name is required" }
}
foreach ($command in @('git', 'java', 'javac')) {
    if (-not (Get-Command $command -ErrorAction SilentlyContinue)) { throw "$command is required" }
}

$sdkCommit = '259d7d9a654fde18f4fede071eadae811d212b8c'
$sdkTree = 'ae6849b93d6eac241227cb7ce44400f30bc5fd4c'
$coreCommit = '86710418b3f7cf12168fa81bb5f9a7e7e34e8aa3'
$coreTree = 'b73301802e4031ffe5fcae7429775e77a295bb5b'
$archiveHash = 'a51f54fbfc1c95a9583ac97daeec2f957fb42de87d27a9bbd823597184033ffd'
$inventoryHash = 'a818af15b3328b817b972e2fe81d9585cb54e9a952a0ec8e13936ee5987ee6a6'
$work = Join-Path $env:CI_PROJECT_DIR ('.combined-sdk-windows-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null

function Invoke-Git {
    param([string[]]$Arguments)
    & git @Arguments
    if ($LASTEXITCODE -ne 0) { throw 'Git command failed' }
}

try {
    $env:GIT_CONFIG_NOSYSTEM = '1'
    $env:GIT_CONFIG_GLOBAL = 'NUL'
    $env:GIT_TERMINAL_PROMPT = '0'
    $env:GIT_CONFIG_COUNT = '3'
    $env:GIT_CONFIG_KEY_0 = 'credential.interactive'
    $env:GIT_CONFIG_VALUE_0 = 'never'
    $env:GIT_CONFIG_KEY_1 = 'http.followRedirects'
    $env:GIT_CONFIG_VALUE_1 = 'false'
    $env:GIT_CONFIG_KEY_2 = 'http.https://git.tak.gov/core/weartak-core/wearos-tak-civ.git.extraHeader'
    $encoded = [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("gitlab-ci-token:$env:CI_JOB_TOKEN"))
    $env:GIT_CONFIG_VALUE_2 = "Authorization: Basic $encoded"
    $core = Join-Path $work 'core.git'
    Invoke-Git @('init', '--bare', '--quiet', $core)
    & git -C $core fetch --quiet --no-tags --depth=1 'https://git.tak.gov/core/weartak-core/wearos-tak-civ.git' $coreCommit 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'Pinned core source fetch failed; verify job-token access' }
    Remove-Item Env:GIT_CONFIG_VALUE_2
    Remove-Item Env:CI_JOB_TOKEN
    $env:GIT_CONFIG_COUNT = '2'

    if ((Invoke-Git @('-C', $core, 'rev-parse', 'FETCH_HEAD^{commit}')) -ne $coreCommit) { throw 'Core commit mismatch' }
    if ((Invoke-Git @('-C', $core, 'rev-parse', 'FETCH_HEAD^{tree}')) -ne $coreTree) { throw 'Core tree mismatch' }
    if ((Invoke-Git @('-C', $env:CI_PROJECT_DIR, 'rev-parse', "$sdkCommit^{commit}")) -ne $sdkCommit) { throw 'SDK commit mismatch' }
    if ((Invoke-Git @('-C', $env:CI_PROJECT_DIR, 'rev-parse', "$sdkCommit^{tree}")) -ne $sdkTree) { throw 'SDK tree mismatch' }

    $coreZip = Join-Path $work 'core.zip'
    $sdkZip = Join-Path $work 'sdk.zip'
    Invoke-Git @('-C', $core, 'archive', '--format=zip', "--output=$coreZip", $coreCommit, 'ci/plugin-sdk-transport')
    Invoke-Git @('-C', $env:CI_PROJECT_DIR, '-c', 'core.autocrlf=false', 'archive', '--format=zip', "--output=$sdkZip", $sdkCommit)
    $coreFiles = Join-Path $work 'core'
    $sdk = Join-Path $work 'sdk'
    Expand-Archive -LiteralPath $coreZip -DestinationPath $coreFiles
    Expand-Archive -LiteralPath $sdkZip -DestinationPath $sdk
    $tracked = @(Invoke-Git @('-C', $env:CI_PROJECT_DIR, 'ls-tree', '-r', '--name-only', $sdkCommit))
    foreach ($path in $tracked) {
        if ($path -cnotmatch '^[A-Za-z0-9._/-]+$' -or $path.Split('/') -contains '..') {
            throw 'Invalid SDK source path'
        }
        $destination = Join-Path $sdk $path.Replace('/', '\')
        if (-not (Test-Path -LiteralPath $destination -PathType Leaf)) { throw 'SDK archive is missing a tracked file' }
        $process = New-Object System.Diagnostics.Process
        $process.StartInfo.FileName = (Get-Command git).Source
        $process.StartInfo.Arguments = "cat-file blob ${sdkCommit}:$path"
        $process.StartInfo.WorkingDirectory = $env:CI_PROJECT_DIR
        $process.StartInfo.UseShellExecute = $false
        $process.StartInfo.RedirectStandardOutput = $true
        if (-not $process.Start()) { throw 'Git blob read failed' }
        $output = [IO.File]::Open($destination, [IO.FileMode]::Create, [IO.FileAccess]::Write)
        try { $process.StandardOutput.BaseStream.CopyTo($output) }
        finally { $output.Dispose() }
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw 'Git blob read failed' }
        $process.Dispose()
    }
    $archive = Join-Path $coreFiles 'ci\plugin-sdk-transport\transport-v1-overlay.zip'
    $inventory = Join-Path $coreFiles 'ci\plugin-sdk-transport\overlay-source.sha256'
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $archiveHash) { throw 'Overlay archive hash mismatch' }
    if ((Get-FileHash -LiteralPath $inventory -Algorithm SHA256).Hash -ne $inventoryHash) { throw 'Overlay inventory hash mismatch' }

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $expected = @{}
    foreach ($line in [IO.File]::ReadAllLines($inventory)) {
        if ($line -cnotmatch '^([0-9a-f]{64})  (src/(main/aidl|main/java|test/java)/com/weartak/plugin/sdk/transport/[A-Za-z0-9_./-]+)$') {
            throw 'Invalid overlay inventory entry'
        }
        $path = $Matches[2]
        if ($path.Split('/') -contains '..' -or $expected.ContainsKey($path)) { throw 'Duplicate or invalid overlay path' }
        $expected[$path] = $Matches[1]
    }
    if ($expected.Count -ne 17) { throw 'Unexpected overlay inventory size' }
    $zip = [IO.Compression.ZipFile]::OpenRead($archive)
    try {
        if ($zip.Entries.Count -ne $expected.Count) { throw 'Overlay archive inventory mismatch' }
        foreach ($entry in $zip.Entries) {
            $path = $entry.FullName
            if (-not $expected.ContainsKey($path)) { throw 'Unexpected or duplicate overlay entry' }
            $destination = Join-Path $sdk $path.Replace('/', '\')
            if (Test-Path -LiteralPath $destination) { throw 'Overlay overlaps SDK source' }
            $stream = $entry.Open()
            $hash = [Security.Cryptography.SHA256]::Create()
            try { $actual = ([BitConverter]::ToString($hash.ComputeHash($stream))).Replace('-', '').ToLowerInvariant() }
            finally { $hash.Dispose(); $stream.Dispose() }
            if ($actual -cne $expected[$path]) { throw 'Overlay source hash mismatch' }
            New-Item -ItemType Directory -Force -Path (Split-Path -Parent $destination) | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $destination)
            $expected.Remove($path)
        }
        if ($expected.Count -ne 0) { throw 'Missing overlay entries' }
    } finally { $zip.Dispose() }

    Push-Location $sdk
    try {
        & .\gradlew.bat assembleRelease --no-daemon --max-workers=2 '-Pkotlin.compiler.execution.strategy=in-process' --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Combined SDK build failed' }
    } finally { Pop-Location }
    $aar = Join-Path $sdk 'build\outputs\aar\weartak-plugin-sdk-release.aar'
    $hash = (Get-FileHash -LiteralPath $aar -Algorithm SHA256).Hash.ToLowerInvariant()
    Write-Output "Combined SDK Windows SHA-256: $hash"
    Write-Output "SDK commit=$sdkCommit tree=$sdkTree core commit=$coreCommit tree=$coreTree overlay=$inventoryHash"
} finally {
    if (Test-Path -LiteralPath $work) {
        $extended = "\\?\$work"
        foreach ($file in [IO.Directory]::EnumerateFiles($extended, '*', [IO.SearchOption]::AllDirectories)) {
            $attributes = [IO.File]::GetAttributes($file)
            if ($attributes -band [IO.FileAttributes]::ReadOnly) {
                [IO.File]::SetAttributes($file, ($attributes -band (-bnot [int][IO.FileAttributes]::ReadOnly)))
            }
        }
        [IO.Directory]::Delete($extended, $true)
    }
}
