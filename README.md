<p align="center">
  <img src="assets/LensFix.png" width="124" alt="LensFix" />
</p>
<h1 align="center">零跑镜头矫正 · Leapmotor LensFix</h1>
<p align="center">
  <a href="#zh">简体中文</a> · <a href="#en">English</a> ·
  <a href="https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/latest">下载 / Download</a> ·
  <a href="LICENSE">MIT</a>
</p>

<a id="zh"></a>
## 简体中文

把零跑行车记录仪的四路鱼眼录像转成普通透视 MP4。可以单独导出前、后、左、右任一镜头，也能保留四路同屏。支持 Android、Windows 和 macOS，视频只在本机处理。界面为简体中文。

![左侧为合成鱼眼网格，右侧为 LensFix 矫正结果](assets/projection.png)

*左图是按镜头模型生成的测试网格，右图是程序以均衡模式实际处理的结果。实拍效果取决于镜头和安装角度。*

### 先确认录像布局

本项目按 **1920 × 1536、25 fps、四路拼图** 的零跑录像调校。画面左上为前视、右上为后视、左下为左视、右下为右视。程序会检查 5∶4 画幅，但无法识别摄像头顺序。

| 项目 | 支持范围 |
| --- | --- |
| 输入 | 裸流 `.h264` / `.264` 固定按 25 fps 读取。相同布局的恒定帧率 MP4、MOV、M4V 使用文件帧率 |
| 输出 | H.264 MP4，单路 960 × 540，四路同屏 1920 × 1080 |
| 音频 | 预览静音。桌面版将第一条音轨转为 AAC。安卓版保留原有 AAC 音轨，暂不支持其他音频格式 |
| 编码 | Android 使用系统 MediaCodec。Windows 使用 Media Foundation，Mac 使用 VideoToolbox。桌面版可回退到 libx264 |

### Android 安装

**[下载 Android 安装包（APK）](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/download/v1.1.0/LensFix-1.1.0-Android.apk)** · [安卓使用与构建说明](android/README.md#zh)

适用于 Android 10 及以上版本。打开 APK 按系统提示安装。点击「导入录像」，从手机或 OTG 存储卡选择片段，选好镜头后点击「保存到相册」。成片位于 `Movies/LensFix`。导出期间请保持应用在前台。设备需支持原片分辨率的解码和 H.264 编码，单个裸流应小于 2 GiB。

### Windows 安装

**[下载 Windows x64 安装程序（.exe）](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/download/v1.1.0/LensFix-1.1.0-Windows-x64-Setup.exe)** · [Windows 构建与使用说明](windows/README.md#zh)

适用于 Windows 10 1809 及以上版本和 Windows 11 的 x64 电脑。双击安装，在开始菜单打开 LensFix，按 **Ctrl+O** 导入录像。已内置 .NET 桌面运行时、FFmpeg 和 ffprobe。安装包未签名，Windows 可能显示发布者警告。Windows N 版需具备 Media Foundation。

### Mac 安装

1. **[下载安装包（.pkg）](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/download/v1.1.0/LensFix-1.1.0-macOS-arm64.pkg)**。适用于 Apple 芯片 Mac，macOS 14 或更高版本。双击安装包，按提示安装到“应用程序”。已内置 FFmpeg 和 ffprobe，无需 Homebrew。
2. 安装包未使用 Apple 开发者证书签名，也未经公证。若 macOS 阻止安装，可从源码构建。原有 ZIP 轻量版与普通源码构建版需要另行安装 FFmpeg，可通过 [Homebrew](https://brew.sh/) 运行 `brew install ffmpeg`。

### 桌面版预览和导出

1. 拖入录像或文件夹，或按 **Ctrl+O**（Windows）或 **⌘O**（Mac）。文件夹仅读取第一层。单独导入一个文件夹后，应用下次启动会重新载入它。清空列表可取消。
2. 选择镜头，打开「原片对比」，拖动进度条或按空格播放。先用**均衡 96°**，看路口可选广角 114°，希望减少边缘拉伸可选标准 78°。为避开黑边，实际视野有时会收窄。
3. 点击「导出当前视频」或「导出全部」，选择保存目录。批量导出会将同一组设置应用到列表中每一段，重名自动编号。

### Mac 源码构建

安装 Xcode 命令行工具和 FFmpeg 后运行以下命令。测试脚本使用合成视频，无需提供私人录像。

```sh
git clone https://github.com/JunbiaoXue/Leapmotor-LensFix.git
cd Leapmotor-LensFix
./build.sh
open "./零跑镜头矫正.app"
./scripts/test.sh
```

### 原理与限制

[投影代码](src/Lens.c) 按四个镜头分别估计俯仰角和等距鱼眼参数，预先计算透视画面到原片的采样位置，再逐帧进行双线性插值。参数来自实拍估计，未经厂家标定。不同车型和安装角度可能需要微调。单镜头、其他拼图布局及可变帧率录像不适用。

矫正会裁掉边缘视野，时间、车速等叠字可能丢失。请保留原片用于取证。裸流预览需要临时磁盘空间，约为一份原片的大小。

本项目为非官方社区工具，与零跑汽车无隶属关系。源码采用 [MIT 许可证](LICENSE)。桌面安装包内的 FFmpeg 与 x264 适用 GPL v2 或后续版本。完整源码及构建脚本见 [Releases](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/tag/v1.1.0) 中的 `LensFix-1.1.0-Installer-Sources.tar.gz`。

---

<a id="en"></a>
## English

LensFix turns a four-camera Leapmotor dashcam recording into a rectilinear MP4 on Android, Windows and macOS. Export a single camera or keep all four views in one video. Processing stays local. The app interface is in Simplified Chinese.

![Synthetic fisheye grid on the left and the corrected output on the right](assets/projection.png)

*The left panel shows a synthetic grid generated from the lens model. The right panel shows actual output from the Balanced preset. Real footage varies with camera placement.*

### Check your recording

LensFix was tuned for **1920 × 1536, 25 fps** recordings with the front and rear cameras on the top row and the left and right cameras on the bottom row. It checks the 5:4 aspect ratio but cannot detect camera order.

| Feature | Supported formats |
| --- | --- |
| Input | Raw `.h264` / `.264` at an assumed 25 fps, or constant-frame-rate MP4, MOV and M4V with the same layout at their recorded rate |
| Output | H.264 MP4, 960 × 540 for one camera or 1920 × 1080 for the four-view grid |
| Audio | Silent preview. Desktop builds convert the first audio track to AAC. Android passes through AAC and does not accept other audio formats |
| Encoding | Android MediaCodec, Windows Media Foundation, or Apple VideoToolbox. Desktop builds can fall back to libx264 |

### Android installation

**[Download the Android APK](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/download/v1.1.0/LensFix-1.1.0-Android.apk)** · [Android usage and build guide](android/README.md#en)

Requires Android 10 or later. Open the APK and follow the installation prompts. Tap **导入录像** to select files on the phone or USB storage via OTG. Choose a view and tap **保存到相册**. Keep the app in the foreground until the MP4 appears in `Movies/LensFix`. Your device must support decoding the source resolution and encoding H.264. Each raw stream must be under 2 GiB.

### Windows installation

**[Download the Windows x64 installer (.exe)](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/download/v1.1.0/LensFix-1.1.0-Windows-x64-Setup.exe)** · [Windows build and usage guide](windows/README.md#en)

For x64 PCs running Windows 10 1809 or later, including Windows 11. Run Setup, open LensFix from the Start menu and press **Ctrl+O** to import a clip. Includes .NET Desktop Runtime, FFmpeg and ffprobe. The installer is unsigned and Windows may show a publisher warning. Windows N editions need Media Foundation.

### Mac installation

1. **[Download the Mac installer (.pkg)](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/download/v1.1.0/LensFix-1.1.0-macOS-arm64.pkg)** for Apple silicon and macOS 14 or newer. Double-click the package and follow the prompts to install LensFix in Applications. FFmpeg and ffprobe are bundled. No Homebrew installation is required.
2. The installer is unsigned and has no Apple notarization. If macOS blocks installation, you can build from source. The original lightweight ZIP and the default source build need a separate FFmpeg installation. Run `brew install ffmpeg` with [Homebrew](https://brew.sh/).

### Desktop preview and export

1. Drop recordings or a folder into the window, or press **Ctrl+O** on Windows or **⌘O** on Mac. Only the top level is scanned. Importing a single folder makes it reopen at launch. Clear the clip list to forget it.
2. Select **前视** (front), **后视** (rear), **左视** (left), **右视** (right) or **四路** (grid). Toggle **原片对比** for a synchronized comparison. Scrub the timeline or press Space to play.
3. Start with **均衡** (Balanced, 96°). Choose **广角** (Wide, 114°) for intersections or **标准** (Standard, 78°) for less stretching near the edges. LensFix may narrow the field of view to avoid black borders.
4. Click **导出当前视频** (export current clip) or **导出全部** (export all) and choose a destination. Batch export applies the current settings to each clip. File name collisions are resolved by adding a number.

### Build for Mac from source

Install the Xcode Command Line Tools and FFmpeg first. Tests generate synthetic footage locally.

```sh
git clone https://github.com/JunbiaoXue/Leapmotor-LensFix.git
cd Leapmotor-LensFix
./build.sh
open "./零跑镜头矫正.app"
./scripts/test.sh
```

### How it works and limitations

The [projection engine](src/Lens.c) uses per-camera pitch estimates and an equidistant fisheye model. It precomputes an inverse mapping from the output image to the recording and samples each frame with bilinear interpolation. The parameters are estimates from real footage. Other vehicles and mounting angles may need manual adjustment. Single-camera footage, different layouts and variable frame rates are unsupported.

Cropping may remove timestamps, speed overlays and peripheral details. Keep the original recordings for evidence. Previewing a raw stream temporarily needs about one extra copy of the recording on disk.

This is an independent community project with no affiliation to Leapmotor. The source is available under the [MIT License](LICENSE). Desktop FFmpeg tools with x264 are distributed under GPL v2 or later. The [release](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/tag/v1.1.0) includes the complete corresponding source and build scripts in `LensFix-1.1.0-Installer-Sources.tar.gz`.
