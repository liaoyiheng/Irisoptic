param(
    [string]$JavaHome = "D:\Dev\Caches\toolchain\jdk-21.0.13+9",
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$Gradlew = Join-Path $ScriptDir "gradlew.bat"
$JlinkExe = Join-Path $JavaHome "bin\jlink.exe"
$BuildDir = Join-Path $ScriptDir "build"
$RuntimeDir = Join-Path $BuildDir "runtime"
$LibsDir = Join-Path $BuildDir "libs"

if (-not (Test-Path $JlinkExe)) {
    throw "jlink.exe not found at: $JlinkExe"
}
if (-not (Test-Path $Gradlew)) {
    throw "gradlew.bat not found at: $Gradlew"
}

$env:JAVA_HOME = $JavaHome

Write-Host "[1/4] Building jar-host with Gradle (JAVA_HOME=$JavaHome)..."
Push-Location $ScriptDir
try {
    if ($SkipTests) {
        & $Gradlew fatJar --no-daemon
    } else {
        & $Gradlew test fatJar --no-daemon
    }
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed with exit code $LASTEXITCODE"
    }
} finally {
    Pop-Location
}

$FatJar = Get-ChildItem -Path $LibsDir -Filter "irisoptic-jar-host-*-all.jar" | Select-Object -First 1
if ($null -eq $FatJar) {
    throw "Fat JAR not found under $LibsDir"
}
Write-Host "Built fat JAR: $($FatJar.FullName) ($([Math]::Round($FatJar.Length / 1KB, 1)) KB)"

Write-Host "[2/4] Creating minimal JRE with jlink..."
if (Test-Path $RuntimeDir) {
    Remove-Item -Recurse -Force $RuntimeDir
}

$Modules = "java.base,java.compiler,java.logging,java.naming,java.net.http,java.sql,java.xml,jdk.crypto.ec,jdk.unsupported,jdk.zipfs"
& $JlinkExe `
    --add-modules $Modules `
    --strip-debug `
    --no-man-pages `
    --no-header-files `
    --compress=zip-6 `
    --output $RuntimeDir
if ($LASTEXITCODE -ne 0) {
    throw "jlink failed with exit code $LASTEXITCODE"
}

$JreBytes = (Get-ChildItem -Recurse -File $RuntimeDir | Measure-Object -Property Length -Sum).Sum
$JreMb = [Math]::Round($JreBytes / 1MB, 2)
Write-Host "Minimal JRE created at: $RuntimeDir ($JreMb MB)"

Write-Host "[3/4] Staging jar-host.jar into runtime bundle..."
$StagedJar = Join-Path $RuntimeDir "jar-host.jar"
Copy-Item -Force $FatJar.FullName $StagedJar

Write-Host "[4/4] Verifying minimal JRE with NDJSON ping smoke test..."
$RuntimeJava = Join-Path $RuntimeDir "bin\java.exe"
$Payload = '{"id":1,"op":"ping"}' + "`n" + '{"id":2,"op":"shutdown"}' + "`n"

$Psi = New-Object System.Diagnostics.ProcessStartInfo
$Psi.FileName = $RuntimeJava
$Psi.Arguments = "-jar `"$StagedJar`""
$Psi.UseShellExecute = $false
$Psi.RedirectStandardInput = $true
$Psi.RedirectStandardOutput = $true
$Psi.RedirectStandardError = $true
$Psi.StandardOutputEncoding = [System.Text.Encoding]::UTF8
$Psi.StandardErrorEncoding = [System.Text.Encoding]::UTF8

$Proc = [System.Diagnostics.Process]::Start($Psi)
$Proc.StandardInput.Write($Payload)
$Proc.StandardInput.Close()
$Stdout = $Proc.StandardOutput.ReadToEnd()
$Stderr = $Proc.StandardError.ReadToEnd()
$Proc.WaitForExit()

if ($Proc.ExitCode -ne 0) {
    throw "Smoke test failed with exit code $($Proc.ExitCode). Stderr: $Stderr"
}

$ResponseLines = $Stdout.Trim() -split "\r?\n"
if ($ResponseLines.Count -lt 2) {
    throw "Unexpected smoke test output: $Stdout"
}
if ($ResponseLines[0] -notmatch '"ok":true' -or $ResponseLines[0] -notmatch '"data":"pong"') {
    throw "Unexpected ping response: $($ResponseLines[0])"
}

Write-Host "Ping response: $($ResponseLines[0])"
Write-Host "Shutdown response: $($ResponseLines[1])"
Write-Host "Build and verification succeeded. Runtime JRE size: $JreMb MB"
