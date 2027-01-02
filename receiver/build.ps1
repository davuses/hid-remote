$ErrorActionPreference = 'Stop'

$csc = 'C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe'
if (-not (Test-Path $csc)) {
    throw "csc.exe not found at $csc"
}

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$src = Join-Path $scriptDir 'HidRemoteReceiver.cs'
$ico = Join-Path $scriptDir 'HidRemoteReceiver.ico'
$out = Join-Path $scriptDir 'HidRemoteReceiver.exe'

if (-not (Test-Path $ico)) {
    throw "Icon file not found at $ico"
}

Write-Host "Compiling $src -> $out ..."
& $csc -nologo -target:winexe -optimize+ -platform:x64 `
    -win32icon:$ico `
    -r:System.Windows.Forms.dll `
    -r:System.Drawing.dll `
    -out:$out `
    $src
if ($LASTEXITCODE -ne 0) {
    throw "csc.exe failed with exit code $LASTEXITCODE"
}

Write-Host "Running self-test..."
$testOutput = & $out --self-test | Out-String
$exitCode = $LASTEXITCODE
Write-Host $testOutput.Trim()
if ($exitCode -ne 0 -or $testOutput -notmatch 'SELF-TEST PASSED') {
    throw "Self-test failed (exit code $exitCode)"
}

Write-Host "Done: $out"
