$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Set-Location (Split-Path $PSScriptRoot -Parent)
$vswhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
$vs = & $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
if (!$vs) { throw "Visual C++ Build Tools required" }
$dev = Join-Path $vs 'Common7\Tools\VsDevCmd.bat'
$dist = Join-Path $PWD 'dist'
if (Test-Path "$dist/app") { throw "Please use a clean dist/app directory" }
dotnet publish windows/LensFix.csproj -c Release -r win-x64 --self-contained true -o "$dist/app"
@"
@echo off
call "$dev" -arch=x64 -host_arch=x64 || exit /b 1
cl /nologo /EHsc /O2 /MT /std:c++17 /TP /LD src\Lens.c /Fodist\Lens.obj /link /DEF:windows\Lens.def /OUT:dist\app\LensNative.dll /IMPLIB:dist\Lens.lib
exit /b %errorlevel%
"@ | Set-Content -Encoding ascii -Path "$dist/native.cmd"
cmd.exe /d /c dist\native.cmd
Copy-Item "$dist/media/ffmpeg.exe","$dist/media/ffprobe.exe","windows/THIRD-PARTY.txt","LICENSE" "$dist/app"
Copy-Item "$dist/media/COPYING.GPLv2","$dist/media/x264-COPYING.txt" "$dist/app"
$compiler = "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe"
if (!(Test-Path $compiler)) { $compiler = (Get-Command iscc.exe).Source }
& $compiler /Qp windows/LensFix.iss
