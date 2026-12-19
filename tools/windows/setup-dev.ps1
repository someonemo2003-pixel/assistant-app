<#
.SYNOPSIS
  Checks (and, if asked, fixes) a Windows 11 PC for building Nova: JDK 21, Gradle 9.9.3, Android SDK 37.2,
  local.properties and TDLib. Matches what CI uses (.github/workflows/build.yml).

.DESCRIPTION
  DRY RUN BY DEFAULT: with no switches it only reports what it finds and what it would do. Nothing is changed.

    -Apply           Set JAVA_HOME and PATH for THIS PowerShell window only, and create local.properties if it is
                     missing (never overwrites it).
    -InstallMissing  With -Apply: install what's missing. JDK 21 through winget (Eclipse Temurin), Gradle by
                     downloading the official zip and checking its SHA-256 against gradle.org. Asks first.
    -Persist         With -Apply: also make JAVA_HOME and PATH permanent for your Windows user (User scope, never
                     Machine). Asks first, and saves the old values to a backup file before changing them.
    -Yes             Don't ask (for -InstallMissing and -Persist). Use only when you've read what it will do.

  It never touches Git (no checkout, clean, reset or commit), never deletes files, never changes signing keys or
  secrets, never installs or uninstalls Nova on a phone, and never edits the untracked Gradle wrapper files.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File tools\windows\setup-dev.ps1
  powershell -ExecutionPolicy Bypass -File tools\windows\setup-dev.ps1 -Apply
  powershell -ExecutionPolicy Bypass -File tools\windows\setup-dev.ps1 -Apply -InstallMissing -Persist
#>
[CmdletBinding()]
param(
    [switch]$Apply,
    [switch]$InstallMissing,
    [switch]$Persist,
    [switch]$Yes,
    [string]$GradleVersion = '9.9.3',
    [string]$GradleRoot = 'C:\gradle',
    [string]$JdkPath = '',
    [string]$SdkPath = ''
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 3

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$script:Problems = New-Object System.Collections.Generic.List[string]
$script:Actions = New-Object System.Collections.Generic.List[string]

function Say([string]$msg, [string]$kind = 'info') {
    $color = @{ ok = 'Green'; warn = 'Yellow'; bad = 'Red'; info = 'Gray'; head = 'Cyan'; plan = 'Magenta' }[$kind]
    $tag = @{ ok = '[ok]  '; warn = '[warn]'; bad = '[fix] '; info = '      '; head = ''; plan = '[plan]' }[$kind]
    Write-Host ("$tag $msg").TrimStart(" ") -ForegroundColor $color
}
function Problem([string]$msg) { $script:Problems.Add($msg); Say $msg 'bad' }
function Plan([string]$msg) { $script:Actions.Add($msg); Say $msg 'plan' }
function Ask([string]$question) {
    if ($Yes) { return $true }
    $a = Read-Host "$question [y/N]"
    return $a -match '^(y|yes)$'
}

if ($InstallMissing -and -not $Apply) { Say '-InstallMissing does nothing without -Apply (dry run).' 'warn' }
if ($Persist -and -not $Apply) { Say '-Persist does nothing without -Apply (dry run).' 'warn' }
Say "Nova dev setup ($(if ($Apply) { 'APPLY' } else { 'DRY RUN: nothing will be changed' }))" 'head'
Say "Repository: $RepoRoot"

# ---------------------------------------------------------------- JDK 21
Say "`nJDK 21 (CI: Temurin 21)" 'head'
function Get-JdkMajor([string]$jdkHome) {
    $release = Join-Path $jdkHome 'release'
    if (-not (Test-Path $release)) { return 0 }
    $line = Select-String -Path $release -Pattern '^JAVA_VERSION="(\d+)' | Select-Object -First 1
    if ($line) { return [int]$line.Matches[0].Groups[1].Value } else { return 0 }
}
$jdk = $null
$candidates = @()
if ($JdkPath) { $candidates += $JdkPath }
if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
foreach ($pattern in @(
        "$env:ProgramFiles\Eclipse Adoptium\jdk-21*",
        "$env:ProgramFiles\Java\jdk-21*",
        "$env:ProgramFiles\Microsoft\jdk-21*",
        "$env:ProgramFiles\Zulu\zulu-21*",
        "$env:ProgramFiles\Android\Android Studio\jbr")) {
    $candidates += @(Get-ChildItem -Path $pattern -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | ForEach-Object FullName)
}
foreach ($c in $candidates) {
    if ($c -and (Test-Path (Join-Path $c 'bin\java.exe')) -and (Get-JdkMajor $c) -eq 21) { $jdk = $c; break }
}
if ($env:JAVA_HOME) {
    $m = Get-JdkMajor $env:JAVA_HOME
    if ($m -eq 21) { Say "JAVA_HOME = $env:JAVA_HOME (JDK 21)" 'ok' }
    else { Say "JAVA_HOME = $env:JAVA_HOME (JDK $m). CI uses 21; the build needs 17 or newer." 'warn' }
} else { Say 'JAVA_HOME is not set in this window.' 'warn' }
if ($jdk) {
    Say "Found JDK 21: $jdk" 'ok'
    if ($env:JAVA_HOME -ne $jdk) { Plan "Set JAVA_HOME to $jdk and put its bin first on PATH" }
} else {
    Problem 'No JDK 21 found.'
    Plan 'Install Eclipse Temurin 21: winget install --id EclipseAdoptium.Temurin.21.JDK -e'
}

# ---------------------------------------------------------------- Gradle
Say "`nGradle $GradleVersion (CI pins it; the repo has no wrapper)" 'head'
$gradleHome = Join-Path $GradleRoot "gradle-$GradleVersion"
$gradleBin = Join-Path $gradleHome 'bin'
$onPath = Get-Command gradle -ErrorAction SilentlyContinue
if ($onPath) {
    $v = (& $onPath.Source --version 2>$null | Select-String -Pattern '^Gradle (\S+)' | Select-Object -First 1)
    $ver = if ($v) { $v.Matches[0].Groups[1].Value } else { '?' }
    if ($ver -eq $GradleVersion) { Say "gradle on PATH is $ver ($($onPath.Source))" 'ok' }
    else { Say "gradle on PATH is $ver ($($onPath.Source)); CI uses $GradleVersion. Pin one version on this PC." 'warn' }
} else { Say 'No gradle on PATH.' 'warn' }
if (Test-Path (Join-Path $gradleBin 'gradle.bat')) {
    Say "Found Gradle $GradleVersion at $gradleHome" 'ok'
    Plan "Put $gradleBin first on PATH"
} else {
    Problem "Gradle $GradleVersion is not in $gradleHome."
    Plan "Download gradle-$GradleVersion-bin.zip from services.gradle.org, check its SHA-256, unzip to $GradleRoot"
}

# Untracked wrapper files seen on the owner's PC: report only.
$wrapperProps = Join-Path $RepoRoot 'gradle\wrapper\gradle-wrapper.properties'
if (Test-Path $wrapperProps) {
    $url = (Select-String -Path $wrapperProps -Pattern 'distributionUrl=(.*)' | Select-Object -First 1)
    $tracked = $false
    if (Get-Command git -ErrorAction SilentlyContinue) {
        & git -C $RepoRoot ls-files --error-unmatch 'gradle/wrapper/gradle-wrapper.properties' *> $null
        $tracked = ($LASTEXITCODE -eq 0)
    }
    $what = if ($url) { $url.Matches[0].Groups[1].Value } else { '?' }
    if (-not $tracked) {
        Say "Untracked Gradle wrapper files exist ($what). Left alone. Don't commit them; to add a wrapper later, run 'gradle wrapper --gradle-version $GradleVersion' with the owner's OK." 'warn'
    }
}

# ---------------------------------------------------------------- Android SDK
Say "`nAndroid SDK (compileSdk 37.2, build-tools 37)" 'head'
$sdk = $null
foreach ($c in @($SdkPath, $env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk")) {
    if ($c -and (Test-Path (Join-Path $c 'platforms'))) { $sdk = $c; break }
}
if ($sdk) {
    Say "SDK: $sdk" 'ok'
    if (Test-Path (Join-Path $sdk 'platforms\android-37.2')) { Say 'Platform android-37.2 installed' 'ok' }
    else { Problem 'Platform android-37.2 missing: Android Studio > SDK Manager > SDK Platforms > Android API 37.2 (show package details).' }
    $bt = @(Get-ChildItem (Join-Path $sdk 'build-tools') -Directory -ErrorAction SilentlyContinue | Where-Object Name -like '37.*')
    if ($bt.Count -gt 0) { Say "Build-tools: $($bt.Name -join ', ')" 'ok' } else { Problem 'Build-tools 37 missing (SDK Manager > SDK Tools).' }
    $adb = Join-Path $sdk 'platform-tools\adb.exe'
    if (Test-Path $adb) {
        Say 'platform-tools (adb) installed' 'ok'
        if (-not (Get-Command adb -ErrorAction SilentlyContinue)) { Plan "Put $(Split-Path $adb) on PATH (for adb)" }
    } else { Problem 'platform-tools (adb) missing (SDK Manager > SDK Tools).' }
} else {
    Problem 'Android SDK not found. Install Android Studio and the SDK, or pass -SdkPath.'
}

# local.properties
$localProps = Join-Path $RepoRoot 'local.properties'
if (Test-Path $localProps) {
    $line = Select-String -Path $localProps -Pattern '^sdk\.dir=' | Select-Object -First 1
    if ($line) { Say "local.properties has $($line.Line)" 'ok' } else { Say 'local.properties has no sdk.dir line (left alone).' 'warn' }
} elseif ($sdk) {
    Plan "Create local.properties with sdk.dir=$sdk"
}

# ---------------------------------------------------------------- TDLib
Say "`nTDLib (git-ignored, needed to compile)" 'head'
if ((Test-Path (Join-Path $RepoRoot 'app\tdlib\java')) -and (Test-Path (Join-Path $RepoRoot 'app\tdlib\libs\arm64-v8a'))) {
    Say 'app\tdlib\java and app\tdlib\libs\arm64-v8a present' 'ok'
} else {
    Problem 'TDLib missing. See docs/DEVELOPMENT.md section 2 (gh release download tdlib-<commit> -p tdlib.zip, unzip into app\).'
}

# ---------------------------------------------------------------- PC notes
Say "`nThis PC" 'head'
if ($RepoRoot -match 'OneDrive') {
    Say 'The repository is inside OneDrive. Syncing build\ and .gradle\ can slow builds and lock files; consider a folder outside OneDrive, or exclude those folders from sync.' 'warn'
}
try {
    $ramGb = [math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB)
    $jvm = Select-String -Path (Join-Path $RepoRoot 'gradle.properties') -Pattern '^org\.gradle\.jvmargs=(.*)' -ErrorAction SilentlyContinue | Select-Object -First 1
    $jvmText = if ($jvm) { $jvm.Matches[0].Groups[1].Value } else { 'no jvmargs' }
    Say "RAM: $ramGb GB. gradle.properties: $jvmText"
    if ($ramGb -le 8) { Say 'With 8 GB, Gradle -Xmx4g plus the Kotlin daemon is tight. Close other apps for builds; measure before changing gradle.properties.' 'warn' }
} catch { Say 'Could not read RAM size.' 'warn' }

# ---------------------------------------------------------------- Apply
if (-not $Apply) {
    Say "`nDry run finished. $($script:Problems.Count) problem(s), $($script:Actions.Count) planned step(s)." 'head'
    Say 'Run again with -Apply to set this window up (add -InstallMissing and/or -Persist for more).'
    exit 0
}

Say "`nApplying" 'head'

if (-not $jdk -and $InstallMissing) {
    if (Ask 'Install Eclipse Temurin 21 with winget now?') {
        & winget install --id EclipseAdoptium.Temurin.21.JDK -e --accept-package-agreements --accept-source-agreements
        $jdk = Get-ChildItem "$env:ProgramFiles\Eclipse Adoptium\jdk-21*" -Directory -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName
        if ($jdk) { Say "Installed: $jdk" 'ok' } else { Problem 'winget finished but no JDK 21 folder was found. Open a new window and run this again.' }
    }
}

if (-not (Test-Path (Join-Path $gradleBin 'gradle.bat')) -and $InstallMissing) {
    if (Ask "Download Gradle $GradleVersion to $GradleRoot now?") {
        $zip = Join-Path $env:TEMP "gradle-$GradleVersion-bin.zip"
        $base = "https://services.gradle.org/distributions/gradle-$GradleVersion-bin.zip"
        Invoke-WebRequest -Uri $base -OutFile $zip -UseBasicParsing
        # Saved to a file and read back as text: Windows PowerShell 5.1 returns .Content as a byte array for this URL.
        $sumFile = "$zip.sha256"
        Invoke-WebRequest -Uri "$base.sha256" -OutFile $sumFile -UseBasicParsing
        $expected = @((Get-Content -Raw -Path $sumFile) -split '\s+' | Where-Object { $_ })[0]
        Remove-Item $sumFile -ErrorAction SilentlyContinue
        $actual = (Get-FileHash $zip -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actual -ne $expected.ToLowerInvariant()) { throw "Gradle zip checksum mismatch (expected $expected, got $actual). Nothing was unzipped." }
        New-Item -ItemType Directory -Force -Path $GradleRoot | Out-Null
        Expand-Archive -Path $zip -DestinationPath $GradleRoot -Force
        Say "Gradle $GradleVersion unzipped to $gradleHome (checksum ok)" 'ok'
    }
}

# This window
$pathAdds = @()
if ($jdk) { $env:JAVA_HOME = $jdk; $pathAdds += (Join-Path $jdk 'bin') }
if (Test-Path (Join-Path $gradleBin 'gradle.bat')) { $pathAdds += $gradleBin }
if ($sdk -and (Test-Path (Join-Path $sdk 'platform-tools'))) { $pathAdds += (Join-Path $sdk 'platform-tools') }
if ($pathAdds.Count -gt 0) {
    $rest = ($env:Path -split ';') | Where-Object { $_ -and ($pathAdds -notcontains $_) }
    $env:Path = (@($pathAdds) + @($rest)) -join ';'
    Say "This window: JAVA_HOME=$env:JAVA_HOME; PATH starts with $($pathAdds -join ';')" 'ok'
}

if (-not (Test-Path $localProps) -and $sdk) {
    $escaped = $sdk.Replace('\', '\\').Replace(':', '\:')
    Set-Content -Path $localProps -Value "sdk.dir=$escaped" -Encoding ASCII
    Say "Created local.properties (sdk.dir=$escaped)" 'ok'
}

# Permanent (User scope only)
if ($Persist -and $pathAdds.Count -gt 0) {
    $oldJava = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
    $oldPath = [Environment]::GetEnvironmentVariable('Path', 'User')
    Say "Permanent change for your Windows user: JAVA_HOME=$jdk; add to the front of your user PATH: $($pathAdds -join ';')" 'plan'
    if (Ask 'Make these permanent?') {
        $backup = Join-Path $env:USERPROFILE ("nova-env-backup-{0}.txt" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
        Set-Content -Path $backup -Value @("JAVA_HOME(User)=$oldJava", "Path(User)=$oldPath") -Encoding UTF8
        Say "Old values saved to $backup" 'ok'
        if ($jdk) { [Environment]::SetEnvironmentVariable('JAVA_HOME', $jdk, 'User') }
        $userRest = ($oldPath -split ';') | Where-Object { $_ -and ($pathAdds -notcontains $_) }
        [Environment]::SetEnvironmentVariable('Path', ((@($pathAdds) + @($userRest)) -join ';'), 'User')
        Say 'Saved. Open a NEW terminal (and restart Android Studio) to pick it up.' 'ok'
    } else { Say 'Permanent change skipped.' 'warn' }
}

# Verify in this window
Say "`nCheck" 'head'
try {
    if ($jdk) { & (Join-Path $jdk 'bin\java.exe') -version 2>&1 | Select-Object -First 1 | ForEach-Object { Say "java: $_" 'ok' } }
    $g = Get-Command gradle -ErrorAction SilentlyContinue
    if ($g) { & $g.Source --version 2>$null | Select-String '^Gradle ' | ForEach-Object { Say "$_ ($($g.Source))" 'ok' } }
} catch { Say "Could not run java/gradle to check: $($_.Exception.Message)" 'warn' }
Say 'Next: gradle :app:compileDebugKotlin, then gradle :app:testDebugUnitTest (docs/DEVELOPMENT.md).'
