# LensFix for Windows

[简体中文](#zh) · [English](#en)

<a id="zh"></a>
## 简体中文

Windows 版使用 WPF 和 .NET 10，和 Mac 版共用 [Lens.c](../src/Lens.c) 中的四路校正参数和透视投影算法。仅在本机处理录像。

### 安装和使用

1. 在 [Releases](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/latest) 下载文件名以 `Windows-x64-Setup.exe` 结尾的安装程序。适用于 Windows 10 1809 及以上版本和 Windows 11 的 x64 电脑。安装包未做代码签名。
2. 双击安装，在开始菜单打开 LensFix。默认安装到当前用户目录，已包含 .NET 桌面运行时、FFmpeg 和 ffprobe。Windows N 版需要系统提供 Media Foundation。
3. 拖入文件夹或按 **Ctrl+O** 选择录像。用空格播放、暂停，使用时间轴右侧箭头逐帧查看。打开「原片对比」检查画面边缘。
4. 选定镜头和预设后导出。单路输出 960 × 540，四路同屏输出 1920 × 1080。批量导出会使用当前设置逐段处理。保留原片，时间、车速等叠字可能被裁掉。
5. 若要卸载，请在 Windows 设置中的「应用」里找到 LensFix。卸载不会删除用户录像或导出的视频。

### 构建和测试

- 在 Ubuntu 24.04 安装 `gcc-mingw-w64-x86-64-win32 nasm pkg-config`。在项目根目录运行 `bash windows/media.sh`。脚本从 v1.1.0 Release 下载并校验固定版本的源码包。把生成的 `dist/media` 目录复制到 Windows 工作区的相同位置。
- 在 Windows 安装 .NET 10 SDK、Visual Studio 2022 或更新版本的 C++ 桌面构建工具和 Inno Setup 6。用 PowerShell 7 从项目根目录运行 `./windows/build.ps1`。输出在 `dist`。
- 在干净的 Windows 测试机上运行 `./windows/test.ps1`。脚本会执行真实安装和卸载，并使用合成测试录像检查窗口渲染、跳转、镜头切换、音轨、取消和重名保护。不要在已有安装的日常工作机上运行此测试。
- GitHub Actions 也可以依次运行 Windows media tools 和 Windows desktop。第二个工作流使用第一个成功运行的 ID。

<a id="en"></a>
## English

The Windows app uses WPF and .NET 10. It shares the camera parameters and rectilinear projection in [Lens.c](../src/Lens.c) with the Mac app. Video processing stays on the computer.

### Install and use

1. Download the installer ending in `Windows-x64-Setup.exe` from [Releases](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/latest). It targets x64 PCs running Windows 10 1809 or newer, including Windows 11. The installer is unsigned.
2. Run the installer, then launch LensFix from the Start menu. Installation is per user and includes the .NET Desktop Runtime, FFmpeg and ffprobe. Windows N editions need Media Foundation.
3. Drop a folder or press **Ctrl+O**. Press Space to play or pause and use the arrow buttons for frame steps. Toggle **原片对比** to compare the original and corrected views.
4. Select a view and preset. Export one camera at 960 × 540 or the four-view grid at 1920 × 1080. Batch export uses the current settings for each clip. Keep your originals because cropping may remove speed and timestamp overlays.
5. Uninstall LensFix in Windows Settings under Apps. Your recordings and exported videos are preserved.

### Build and test

- On Ubuntu 24.04, install `gcc-mingw-w64-x86-64-win32 nasm pkg-config` and run `bash windows/media.sh` from the repository root. It downloads and verifies the pinned source archive from the v1.1.0 release. Transfer the resulting `dist/media` directory to the same location in the Windows checkout.
- On Windows, install the .NET 10 SDK, Visual Studio 2022 or later with the C++ Desktop Build Tools, and Inno Setup 6. Run `./windows/build.ps1` from the repository root in PowerShell 7. Output is in `dist`.
- Run `./windows/test.ps1` on a clean Windows runner. This installs and uninstalls the actual app. It uses synthetic recordings to check window rendering, seeking, camera views, audio, cancellation and file name collisions. Avoid running the test on a machine with an existing installation.
- For GitHub Actions, run Windows media tools first, then supply the successful run ID to Windows desktop.
