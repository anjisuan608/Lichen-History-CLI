#!/usr/bin/env pwsh
# Gradle wrapper for PowerShell (Windows PowerShell 5.1+ & PowerShell 7+ cross-platform).
# Usage: .\gradlew.ps1 <task> [args...]

$ErrorActionPreference = 'Continue'

# Project root directory and base script name (matching gradlew.bat semantics)
$appHome = $PSScriptRoot
if ([string]::IsNullOrEmpty($appHome)) {
    $appHome = (Get-Location).Path
}
$appHome = [System.IO.Path]::GetFullPath($appHome)

$appBaseName = [System.IO.Path]::GetFileNameWithoutExtension($MyInvocation.MyCommand.Name)
if ([string]::IsNullOrEmpty($appBaseName)) {
    $appBaseName = 'gradlew'
}

# Locate wrapper jar
$wrapperJar = Join-Path $appHome (Join-Path 'gradle' (Join-Path 'wrapper' 'gradle-wrapper.jar'))
if (-not (Test-Path -LiteralPath $wrapperJar)) {
    [Console]::Error.WriteLine("ERROR: Could not find Gradle wrapper jar at: $wrapperJar")
    exit 1
}

# Cross-platform Java executable name
$isWin = $true
if (Test-Path variable:IsWindows) {
    $isWin = [bool]$IsWindows
}
$javaName = if ($isWin) { 'java.exe' } else { 'java' }

# Resolve Java executable (aligned with gradlew / gradlew.bat)
$javaExe = $null
if (-not [string]::IsNullOrEmpty($env:JAVA_HOME)) {
    $javaHome = $env:JAVA_HOME.Replace('"', '')
    $candidate = Join-Path $javaHome (Join-Path 'bin' $javaName)
    if (Test-Path -LiteralPath $candidate) {
        $javaExe = $candidate
    } else {
        [Console]::Error.WriteLine('')
        [Console]::Error.WriteLine("ERROR: JAVA_HOME is set to an invalid directory: $javaHome")
        [Console]::Error.WriteLine('')
        [Console]::Error.WriteLine('Please set the JAVA_HOME variable in your environment to match the')
        [Console]::Error.WriteLine('location of your Java installation.')
        exit 1
    }
} else {
    $cmd = Get-Command $javaName -ErrorAction SilentlyContinue
    if ($cmd) {
        $javaExe = $cmd.Source
        & $javaExe -version *> $null
        if ($LASTEXITCODE -ne 0) {
            $javaExe = $null
        }
    }
    if (-not $javaExe) {
        [Console]::Error.WriteLine('')
        [Console]::Error.WriteLine("ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.")
        [Console]::Error.WriteLine('')
        [Console]::Error.WriteLine('Please set the JAVA_HOME variable in your environment to match the')
        [Console]::Error.WriteLine('location of your Java installation.')
        exit 1
    }
}

# Split JVM options respecting single/double quotes (so -Dfoo="bar baz" stays intact)
function Split-JvmOpts([string]$raw) {
    $result = New-Object System.Collections.Generic.List[string]
    if ([string]::IsNullOrWhiteSpace($raw)) {
        return $result
    }
    $sb = New-Object System.Text.StringBuilder
    $inQuote = $null
    $hasToken = $false
    for ($i = 0; $i -lt $raw.Length; $i++) {
        $c = $raw[$i]
        if ($inQuote) {
            if ($c -eq $inQuote) {
                $inQuote = $null
            } else {
                [void]$sb.Append($c)
            }
        } elseif ($c -eq '"' -or $c -eq "'") {
            $inQuote = $c
            $hasToken = $true
        } elseif ([char]::IsWhiteSpace($c)) {
            if ($hasToken -or $sb.Length -gt 0) {
                $result.Add($sb.ToString())
                [void]$sb.Clear()
                $hasToken = $false
            }
        } else {
            [void]$sb.Append($c)
            $hasToken = $true
        }
    }
    if ($hasToken -or $sb.Length -gt 0) {
        $result.Add($sb.ToString())
    }
    return $result
}

# Default JVM options matching gradlew / gradlew.bat
$rawDefaultJvmOpts = if (-not [string]::IsNullOrEmpty($env:DEFAULT_JVM_OPTS)) {
    $env:DEFAULT_JVM_OPTS
} else {
    '"-Xmx64m" "-Xms64m"'
}

$runArgs = New-Object System.Collections.Generic.List[string]
foreach ($opt in (Split-JvmOpts $rawDefaultJvmOpts)) { $runArgs.Add($opt) }
foreach ($opt in (Split-JvmOpts $env:JAVA_OPTS))       { $runArgs.Add($opt) }
foreach ($opt in (Split-JvmOpts $env:GRADLE_OPTS))     { $runArgs.Add($opt) }
$runArgs.Add("-Dorg.gradle.appname=$appBaseName")
$runArgs.Add('-jar')
$runArgs.Add($wrapperJar)
foreach ($arg in $args) { $runArgs.Add([string]$arg) }

& $javaExe @runArgs
exit $LASTEXITCODE
