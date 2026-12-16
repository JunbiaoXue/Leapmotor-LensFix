$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Set-Location (Split-Path $PSScriptRoot -Parent)
$test = Join-Path $env:TEMP ("LensFix Test " + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $test | Out-Null
$installed = Join-Path $test 'Installed App'
$setup = (Get-Item 'dist/LensFix-1.1.0-Windows-x64-Setup.exe').FullName
function RunProcess([string] $exe, [string] $arguments) {
    $process = Start-Process -FilePath $exe -ArgumentList $arguments -PassThru
    if (!$process.WaitForExit(120000)) { $process.Kill($true); throw "Timeout: $exe" }
    if ($process.ExitCode -ne 0) {
        Get-ChildItem -Path $test -Recurse -Filter 'failure.txt' | Get-Content
        throw "Exit code $($process.ExitCode) from $exe"
    }
}
RunProcess $setup "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /DIR=`"$installed`""
$ff = Join-Path $installed 'ffmpeg.exe'
$program = Join-Path $installed 'LensFix.exe'
& $ff -version
& $ff -v error -f lavfi -i 'testsrc2=size=1920x1536:rate=25:duration=1' -f lavfi -i 'sine=duration=1' -c:v libx264 -preset ultrafast -g 25 -bf 0 -c:a aac "$test/测试 01.mp4"
& $ff -v error -i "$test/测试 01.mp4" -c:v copy -an -bsf:v h264_mp4toannexb "$test/测试 02.h264"
foreach ($file in @('测试 01.mp4','测试 02.h264')) {
    $result = "$test/$file-results"
    RunProcess $program "--self-test `"$test/$file`" `"$result`""
    if (!(Test-Path "$result/passed.txt")) { throw 'Missing test results' }
    Copy-Item "$result/preview.png" "dist/preview.png" -Force
    Write-Host "Passed GUI, seek, comparison, export, cancellation and collision tests for $file"
}
RunProcess "$installed/unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES /NORESTART'
if (Test-Path $program) { throw 'Uninstall failed' }
Write-Host 'Uninstall passed'
