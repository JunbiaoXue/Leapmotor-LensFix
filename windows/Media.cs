using System;
using System.Diagnostics;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;

namespace LensFix;

internal sealed record Tune(int View = 0, int Fov = 96, int Strength = 100, int Yaw = 0, int Down = 1, int Roll = 0)
{
    internal static readonly string[] Names = ["前视", "后视", "左视", "右视", "四路"];
    internal int Width => View == 4 ? 1920 : 960;
    internal int Height => Width * 9 / 16;
    internal bool Valid => View is >= 0 and <= 4 && Fov is >= 65 and <= 122 && Strength is >= 80 and <= 116
        && Yaw is >= -22 and <= 22 && Down is >= -10 and <= 18 && Roll is >= -8 and <= 8;
}

internal sealed class Lens : IDisposable
{
    [StructLayout(LayoutKind.Sequential)]
    private struct Settings(Tune t)
    {
        public int View = t.View;
        public double Fov = t.Fov, Strength = t.Strength / 100d, Yaw = t.Yaw, Down = t.Down, Roll = t.Roll;
    }
    private const string Native = "LensNative";
    [DllImport(Native)] private static extern double safeFOV(Settings s);
    [DllImport(Native)] private static extern IntPtr makeLens(int w, int h, int ow, int oh, Settings s);
    [DllImport(Native)] private static extern void releaseLens(IntPtr lens);
    [DllImport(Native)] private static extern void transformFrame(IntPtr lens, [In] byte[] src, [Out] byte[] dst);
    [DllImport(Native)] private static extern void renderRGB([In] byte[] src, int w, int h, int view, [Out] byte[] pixels, int dw, int dh);
    private IntPtr map;
    internal readonly byte[] Output;
    internal static double Angle(Tune t) => safeFOV(new Settings(t));
    internal Lens(Movie movie, Tune tune, int width)
    {
        if (!tune.Valid || width is not (768 or 960 or 1024 or 1920)) throw new ArgumentException("镜头参数无效");
        int height = width * 9 / 16;
        Output = new byte[width * height * 3 / 2];
        map = makeLens(movie.Width, movie.Height, width, height, new Settings(tune));
        if (map == IntPtr.Zero) throw new OutOfMemoryException();
    }
    internal void Apply(byte[] frame) => transformFrame(map, frame, Output);
    internal static void Paint(byte[] frame, int w, int h, int view, byte[] bgra, int dw, int dh)
        => renderRGB(frame, w, h, view, bgra, dw, dh);
    public void Dispose() => releaseLens(Interlocked.Exchange(ref map, IntPtr.Zero));
}

// Feed arguments individually, including Unicode file names. Never invoke a shell.
internal sealed class Tool : IDisposable
{
    private readonly Process process;
    private readonly Task<string> errors;
    private readonly CancellationTokenRegistration registration;
    private readonly CancellationToken token;
    internal Stream Read => process.StandardOutput.BaseStream;
    internal Stream Write => process.StandardInput.BaseStream;
    internal Tool(string[] args, CancellationToken cancel, bool probe = false, bool write = false)
    {
        token = cancel;
        token.ThrowIfCancellationRequested();
        var start = new ProcessStartInfo(Path.Combine(AppContext.BaseDirectory, probe ? "ffprobe.exe" : "ffmpeg.exe"))
        {
            UseShellExecute = false, CreateNoWindow = true, RedirectStandardError = true,
            RedirectStandardOutput = !write, RedirectStandardInput = write,
            StandardErrorEncoding = Encoding.UTF8
        };
        start.ArgumentList.Add("-v");
        start.ArgumentList.Add("error");
        if (!probe) start.ArgumentList.Add("-nostdin");
        foreach (var arg in args) start.ArgumentList.Add(arg);
        process = Process.Start(start) ?? throw new IOException("无法启动视频组件");
        errors = process.StandardError.ReadToEndAsync();
        registration = token.Register(Stop);
    }
    private void Stop()
    {
        try { if (!process.HasExited) process.Kill(); } catch (InvalidOperationException) { }
        catch (System.ComponentModel.Win32Exception) { }
    }
    internal void Finish()
    {
        process.WaitForExit();
        token.ThrowIfCancellationRequested();
        var error = errors.GetAwaiter().GetResult().Trim();
        if (process.ExitCode != 0)
            throw new InvalidDataException(error.Length == 0 ? "视频处理失败，请检查录像是否完整。" : error[..Math.Min(error.Length, 400)]);
    }
    internal static string Run(string[] args, CancellationToken ct, bool probe = false)
    {
        using var tool = new Tool(args, ct, probe);
        var output = tool.process.StandardOutput.ReadToEnd();
        tool.Finish();
        return output;
    }
    public void Dispose()
    {
        registration.Dispose();
        Stop();
        process.WaitForExit();
        process.Dispose();
    }
}

internal sealed record Movie(string Source, string Input, int Width, int Height, int Count, string Rate,
    double Fps, bool Audio) : IDisposable
{
    internal int FrameSize => Width * Height * 3 / 2;
    internal static bool Supported(string path) => Path.GetExtension(path).ToLowerInvariant() is ".h264" or ".264" or ".mov" or ".mp4" or ".m4v";
    private static void Remove(string path)
    {
        try { File.Delete(path); } catch (IOException) { } catch (UnauthorizedAccessException) { }
    }
    internal static Movie Open(string file, CancellationToken ct)
    {
        string input = file;
        try
        {
            if (Path.GetExtension(file).ToLowerInvariant() is ".h264" or ".264")
            {
                input = Path.Combine(Path.GetTempPath(), $"LensFix-{Guid.NewGuid():N}.mp4");
                Tool.Run(["-xerror", "-r", "25", "-i", file, "-map", "0:v:0", "-c:v", "copy", "-n", input], ct);
            }
            string json = Tool.Run(["-show_entries","stream=codec_type,width,height,avg_frame_rate,nb_frames,duration",
                "-of","json",input], ct, true);
            using var doc = JsonDocument.Parse(json);
            var streams = doc.RootElement.GetProperty("streams").EnumerateArray().ToArray();
            var video = streams.FirstOrDefault(s => s.GetProperty("codec_type").GetString() == "video");
            if (video.ValueKind == JsonValueKind.Undefined) throw new InvalidDataException("没有视频轨道。");
            int w = video.GetProperty("width").GetInt32(), h = video.GetProperty("height").GetInt32();
            if (w is < 480 or > 4096 || h != w * 4 / 5 || w * 4 != h * 5 || w % 4 != 0 || h % 4 != 0)
                throw new InvalidDataException("请选择零跑 5∶4 四路拼图录像，例如 1920 × 1536。");
            string rate = video.GetProperty("avg_frame_rate").GetString() ?? "";
            var pair = rate.Split('/');
            if (pair.Length != 2 || !int.TryParse(pair[0], out int num) || !int.TryParse(pair[1], out int den)
                || den <= 0 || (double)num / den is < 1 or > 120) throw new InvalidDataException("无法识别帧率。");
            double fps = (double)num / den;
            int count = 0;
            if (video.TryGetProperty("nb_frames", out var frames)) int.TryParse(frames.ToString(), out count);
            if (count == 0 && video.TryGetProperty("duration", out var sec))
                count = checked((int)Math.Round(double.Parse(sec.ToString(), CultureInfo.InvariantCulture) * fps));
            if (count <= 0) throw new InvalidDataException("无法识别录像时长。");
            return new(file, input, w, h, count, rate, fps, streams.Any(s => s.GetProperty("codec_type").GetString() == "audio"));
        }
        catch { if (file != input) Remove(input); throw; }
    }
    public void Dispose() { if (Source != Input) Remove(Input); }
    internal Tool Decode(int first, CancellationToken ct) => new([
        "-xerror", "-threads","4","-ss", (first / Fps).ToString("F8", CultureInfo.InvariantCulture),
        "-noautorotate","-i",Input,"-map","0:v:0","-fps_mode","passthrough","-pix_fmt","yuv420p","-f","rawvideo","pipe:1"], ct);

    internal static bool Hardware(int width, int height, CancellationToken ct)
    {
        try
        {
            Tool.Run(["-f","lavfi","-i",$"color=s={width}x{height}:r=25","-frames:v","3","-c:v","h264_mf",
                "-hw_encoding","1","-pix_fmt","nv12","-b:v","4M","-f","null","-"], ct);
            return true;
        }
        catch (InvalidDataException) { return false; }
    }
    internal string Export(Tune tune, string folder, bool tryHardware, CancellationToken ct, Action<double,string> report)
    {
        ct.ThrowIfCancellationRequested();
        using var lens = new Lens(this, tune, tune.Width);
        var raw = new byte[FrameSize];
        string Encode(bool hw)
        {
            var output = Path.Combine(folder, $".LensFix-{Guid.NewGuid():N}.mp4");
            try
            {
                string[] sound = Audio ? ["-i",Input,"-map","0:v:0","-map","1:a:0","-c:a","aac","-b:a","160k"] : [];
                string[] codec = hw ? ["-c:v","h264_mf","-hw_encoding","1","-pix_fmt","nv12","-b:v",tune.View==4 ? "12M":"4M"]
                    : ["-c:v","libx264","-pix_fmt","yuv420p","-preset","veryfast","-crf","17","-threads","5"];
                using (var decoder = Decode(0,ct))
                using (var encoder = new Tool(["-f","rawvideo","-pix_fmt","yuv420p","-video_size",$"{tune.Width}x{tune.Height}",
                    "-framerate",Rate,"-i","pipe:0",..sound,..codec,"-movflags","+faststart","-n",output],ct, write:true))
                {
                    string mode = hw ? "硬件编码" : "软件编码";
                    for (int i=0; i<Count; i++)
                    {
                        ct.ThrowIfCancellationRequested();
                        decoder.Read.ReadExactly(raw);
                        lens.Apply(raw);
                        encoder.Write.Write(lens.Output);
                        if (i % 10 == 0) report((double)i/Count,mode);
                    }
                    encoder.Write.Close();
                    if (decoder.Read.ReadByte()!=-1) throw new InvalidDataException("帧数不一致，请使用恒定帧率录像。");
                    decoder.Finish();
                    encoder.Finish();
                }
                ct.ThrowIfCancellationRequested();
                string stem = Path.GetFileNameWithoutExtension(Source) + "_" + Tune.Names[tune.View];
                for (int index = 1; ; index++)
                {
                    string dest = Path.Combine(folder, stem + (index == 1 ? "" : $"_{index}") + ".mp4");
                    try { File.Move(output, dest); return dest; }
                    catch (IOException) when (File.Exists(dest)) { }
                }
            }
            finally { Remove(output); }
        }
        if (tryHardware)
        {
            try { return Encode(true); }
            catch (Exception e) when (!ct.IsCancellationRequested && e is IOException or InvalidDataException) { }
        }
        return Encode(false);
    }
}
