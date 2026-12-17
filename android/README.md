# LensFix · Android

[简体中文](#zh) · [English](#en) · [APK](https://github.com/JunbiaoXue/Leapmotor-LensFix/releases/download/v1.1.0/LensFix-1.1.0-Android.apk) · [GitHub Actions](https://github.com/JunbiaoXue/Leapmotor-LensFix/actions/workflows/android.yml)

<a id="zh"></a>
## 简体中文

适用于 Android 10 及以上版本，界面为简体中文。下载 Release 中的已签名 APK，打开并按系统提示安装。应用没有网络权限，通过系统文件选择器读取你选中的录像。无需安装 FFmpeg。

1. 点「导入录像」，选择手机或 OTG 存储卡上的一段或多段录像。多选后，点顶部文件名切换片段。
2. 选择前、后、左、右或四路。默认「均衡」适合日常行车。「对比」左边显示原片，右边显示矫正结果。双指缩放和拖动仅影响预览，双击复位。点击「微调镜头」可改变实际导出画面。
3. 点「保存到相册」或「全部」，保持应用在前台。输出保存在 `Movies/LensFix`，可用相册或文件管理器查看。批量导出使用当前设置，取消时已完成的文件会保留。

### 格式和限制

- 按 1920 × 1536 四路拼图调校，上排前、后，下排左、右。裸 Annex B H.264（`.h264`、`.264`）按 25 fps 读取，单段小于 2 GiB。也可尝试系统支持的同布局恒定帧率 MP4、MOV 或 M4V。预览静音，导出保留第一条 AAC 音轨，其他音频编码暂不支持。
- 单路输出为 960 × 540，四路为 1920 × 1080。使用 Android MediaCodec 和 OpenGL ES，手机需要支持原片分辨率的解码和相应输出分辨率的 H.264 编码。部分设备即使支持 1080p，也可能无法解码 1920 × 1536。
- 应用会临时缓存输入和输出。请留足存储空间，批量处理时还需考虑已保存的成片。裁剪会损失部分边缘和叠字，请保留原片。

### 构建和测试

在仓库根目录运行下方命令。需要 JDK 17 或 21、Android SDK Platform 35、Build Tools 35.0.0 和 zip，设置好 `ANDROID_HOME`。第一条命令生成未签名的 `dist/android/LensFix-unsigned.apk`。其余命令仅用于空白测试模拟器，会用临时密钥安装测试应用。测试网格由 `android/tests/fixtures.sh` 使用 FFmpeg 合成。

<a id="en"></a>
## English

Requires Android 10 or later. Open the signed APK from Releases and follow the installation prompts. The app has a Simplified Chinese interface, uses the system file picker and requests no Internet permission. No FFmpeg installation is needed.

1. Tap **导入录像** to select recordings on your phone or a USB drive via OTG. Tap the filename at the top to switch between selected clips.
2. Select front, rear, left, right or all four cameras. **均衡** is the default. **对比** shows the input on the left and the corrected image on the right. Pinch and drag to inspect the preview or double-tap to reset. Use **微调镜头** for adjustments that affect exports.
3. Tap **保存到相册** for one clip or **全部** for the batch. Keep the app in the foreground. Look for the MP4 files in `Movies/LensFix`. Batch exports share the current settings. Cancelling keeps completed files.

### Formats and limits

- Tuned for 1920 × 1536 footage with front and rear above left and right. Raw Annex B H.264 (`.h264`, `.264`) is read at 25 fps and must be under 2 GiB per clip. Constant-frame-rate MP4, MOV and M4V with the same layout depend on system support. Preview is silent. Export passes through the first audio track if it is AAC. Other audio codecs are unsupported.
- Output is 960 × 540 for one view or 1920 × 1080 for all four. The app uses Android MediaCodec and OpenGL ES. The device must decode the input resolution and encode the output resolution in H.264. Support for 1080p alone may be insufficient for 1920 × 1536 decoding.
- Leave room for cached input, temporary output and saved clips. Keep the originals because cropping can remove timestamps and details near the edges.

### Build and test

From the repository root, use JDK 17 or 21, Android SDK Platform 35, Build Tools 35.0.0 and zip with `ANDROID_HOME` set. The first command creates `dist/android/LensFix-unsigned.apk`. The remaining commands install an ephemeral test build on a clean emulator. Test fixtures are synthetic grids generated with FFmpeg by `android/tests/fixtures.sh`.

```sh
bash android/build.sh
TEST_BUILD=1 bash android/build.sh
bash android/test.sh
```

GitHub Actions 编译并测试 APK。发布使用单独保管的本地密钥签名。GitHub Actions builds and tests the APK. Release builds are signed separately using an offline key.
