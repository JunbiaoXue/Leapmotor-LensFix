using System;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Microsoft.Win32;

namespace LensFix;

public partial class MainWindow : Window
{
    private readonly bool testing;
    private readonly string prefs = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"LensFix","settings.json");
    private readonly SemaphoreSlim serial = new(1);
    private CancellationTokenSource pending = new();
    private CancellationTokenSource? exporting;
    private Task work = Task.CompletedTask;
    private Tune tune = new();
    private Movie? movie;
    private bool ready, updating, playing, closing, closed;
    private int frame, cachedFrame = -1;
    private byte[]? cache;
    private string? destination;
    private string? lastFolder;
    private record Preferences(Tune Settings, string? Folder);

    internal MainWindow(bool test)
    {
        testing = test;
        InitializeComponent();
        if (!testing && File.Exists(prefs))
        {
            try
            {
                var config = JsonSerializer.Deserialize<Preferences>(File.ReadAllText(prefs));
                if (config?.Settings?.Valid == true) tune = config.Settings;
                lastFolder = config?.Folder;
            }
            catch (Exception) { /* Keep defaults when preferences are unreadable. */ }
        }
        ready = true;
        SetTune(tune);
        if (!test && Environment.GetCommandLineArgs().Length == 1 && Directory.Exists(lastFolder))
            Loaded += (_,_) => Add([lastFolder!]);
    }

    private void SetTune(Tune t)
    {
        updating = true;
        tune = t;
        ((RadioButton)Views.Children[t.View]).IsChecked = true;
        foreach (RadioButton p in Presets.Children) p.IsChecked = (string)p.Tag == t.Fov.ToString();
        Fov.Value = t.Fov; Strength.Value = t.Strength; Yaw.Value = t.Yaw;
        Down.Value = t.Down; Roll.Value = t.Roll;
        FovLabel.Text = $"{t.Fov}°"; StrengthLabel.Text = $"{t.Strength}%";
        YawLabel.Text = $"{t.Yaw}°"; DownLabel.Text = $"{t.Down}°"; RollLabel.Text = $"{t.Roll}°";
        double angle = Lens.Angle(t);
        AngleInfo.Text = angle < t.Fov ? $"已避开黑边  ·  实际视野 {angle:0.#}°" : "自动避开黑边  ·  参数自动保存";
        FormatInfo.Text = $"MP4  /  H.264    ·    {t.Width} × {t.Height}";
        ViewText.Text = "矫正后   ·   " + Tune.Names[t.View];
        updating = false;
        RefreshPreview(45);
    }
    private void ViewChanged(object s, RoutedEventArgs e)
    {
        if (ready && !updating) SetTune(tune with { View = int.Parse((string)((RadioButton)s).Tag) });
    }
    private void Preset(object s, RoutedEventArgs e) => SetTune(new(tune.View, int.Parse((string)((RadioButton)s).Tag)));
    private void Reset(object s, RoutedEventArgs e) => SetTune(new(tune.View));
    private void Adjust(object s, RoutedPropertyChangedEventArgs<double> e)
    {
        if (ready && !updating)
            SetTune(new(tune.View,(int)Fov.Value,(int)Strength.Value,(int)Yaw.Value,(int)Down.Value,(int)Roll.Value));
    }
    private void CompareChanged(object s, RoutedEventArgs e) => RefreshPreview();
    private void ChooseFiles(object s, RoutedEventArgs e)
    {
        var dlg = new OpenFileDialog { Filter="四路录像|*.h264;*.264;*.mov;*.mp4;*.m4v",Multiselect=true };
        if (dlg.ShowDialog(this)==true) Add(dlg.FileNames);
    }
    private void ChooseFolder(object s, RoutedEventArgs e)
    {
        var dlg = new OpenFolderDialog { Title="选择录像文件夹" };
        if (dlg.ShowDialog(this)==true) Add([dlg.FolderName]);
    }
    private void FilesDropped(object s, DragEventArgs e)
    {
        if (e.Data.GetData(DataFormats.FileDrop) is string[] paths) Add(paths);
    }
    public void Add(string[] paths)
    {
        if (exporting != null || closing) return;
        try
        {
            var list = paths.SelectMany(path => Directory.Exists(path) ? Directory.EnumerateFiles(path) : new[]{path})
                .Where(p => Movie.Supported(p) && File.Exists(p)).Select(Path.GetFullPath)
                .Distinct(StringComparer.OrdinalIgnoreCase).OrderBy(p=>p,StringComparer.OrdinalIgnoreCase).ToArray();
            if (list.Length==0) { Status.Text = "未找到可用录像，请选择 H.264、MP4、MOV 或 M4V。"; return; }
            lastFolder = paths.Length==1 && Directory.Exists(paths[0]) ? paths[0] : null;
            var known = Clips.Items.Cast<FileInfo>().ToDictionary(f=>f.FullName,StringComparer.OrdinalIgnoreCase);
            foreach (string path in list)
            {
                if (known.ContainsKey(path)) continue;
                known[path] = new FileInfo(path);
                Clips.Items.Add(known[path]);
            }
            Total.Text = $"{known.Count} 段";
            All.Content = $"导出全部 ({known.Count})";
            if (Clips.SelectedItem == known[list[0]]) LoadSelection();
            else Clips.SelectedItem = known[list[0]];
        }
        catch (Exception ex) { Status.Text = ex.Message; }
    }
    private void Clear(object s, RoutedEventArgs e)
    {
        lastFolder = null;
        Clips.Items.Clear(); Total.Text="0 段"; All.Content="导出全部";
        if (movie!=null) LoadSelection();
    }
    private void SelectClip(object s, SelectionChangedEventArgs e) => LoadSelection();
    private CancellationToken ReplacePending()
    {
        pending.Cancel();
        pending.Dispose();
        pending = new();
        return pending.Token;
    }
    private void LoadSelection()
    {
        var ct = ReplacePending();
        var prior = movie;
        movie = null; frame=0; SetPlaying(false);
        var selected = (Clips.SelectedItem as FileInfo)?.FullName;
        Transport.IsEnabled = One.IsEnabled = All.IsEnabled = false;
        Details.Text = FrameText.Text = "";
        Clock.Text = Duration.Text = "00:00";
        Placeholder.Visibility = Visibility.Visible;
        ViewBadge.Visibility = Visibility.Collapsed;
        Hint.Text = selected==null ? "拖入零跑录像或文件夹" : "正在准备预览…";
        Original.Source = Corrected.Source = null;
        Status.Text = selected ?? "已就绪";
        work = LoadAsync(selected,prior,ct);
    }
    private async Task LoadAsync(string? path, Movie? prior, CancellationToken ct)
    {
        await serial.WaitAsync();
        try
        {
            prior?.Dispose();
            cache=null; cachedFrame=-1;
            if (path==null || ct.IsCancellationRequested) return;
            var loaded = await Task.Run(()=>Movie.Open(path,ct));
            if (ct.IsCancellationRequested) { loaded.Dispose(); return; }
            movie=loaded;
            updating=true;
            Timeline.Maximum=loaded.Count-1; Timeline.Value=0;
            updating=false;
            Duration.Text = Time(loaded.Count / loaded.Fps);
            Details.Text = $"{loaded.Width} × {loaded.Height}    ·    {loaded.Fps:0.##} fps    ·    {(loaded.Audio?"预览静音":"无音轨")}";
            Transport.IsEnabled = One.IsEnabled = All.IsEnabled = true;
        }
        catch (Exception ex) when (ct.IsCancellationRequested || ex is IOException or InvalidDataException or Win32Exception or UnauthorizedAccessException or JsonException or FormatException or OverflowException or InvalidOperationException or System.Collections.Generic.KeyNotFoundException)
        {
            if (!ct.IsCancellationRequested)
            {
                Hint.Text = "无法读取此录像"; Status.Text = ex.Message;
                All.IsEnabled = Clips.Items.Count>1;
            }
            return;
        }
        finally { serial.Release(); }
        if (!ct.IsCancellationRequested) await PreviewAsync(ct,0);
    }
    private static string Time(double seconds) => $"{(int)seconds/60:00}:{(int)seconds%60:00}";
    private void SetPlaying(bool active) { playing=active; Play.Content=playing?"Ⅱ":"▶"; }
    private void PlayPause(object s, RoutedEventArgs e)
    {
        if (movie==null || exporting!=null) return;
        if (playing) { SetPlaying(false); pending.Cancel(); return; }
        if (frame>=movie.Count-1) frame=0;
        SetPlaying(true);
        RefreshPreview();
    }
    private void MoveTo(int target)
    {
        if (movie==null || exporting!=null) return;
        SetPlaying(false); SetPosition(Math.Clamp(target,0,movie.Count-1));
        RefreshPreview(65);
    }
    private void SetPosition(int pos)
    {
        if (movie==null) return;
        frame=pos; updating=true; Timeline.Value=frame; updating=false;
        Clock.Text=Time(frame/movie.Fps); FrameText.Text=$"第 {frame+1} / {movie.Count} 帧";
    }
    private void NextFrame(object s, RoutedEventArgs e) => MoveTo(frame+1);
    private void PreviousFrame(object s, RoutedEventArgs e) => MoveTo(frame-1);
    private void Seek(object s, RoutedPropertyChangedEventArgs<double> e)
    {
        if (ready && !updating) MoveTo((int)Math.Round(e.NewValue));
    }
    private void Shortcut(object s, KeyEventArgs e)
    {
        if (exporting!=null || closing || Clips.IsDropDownOpen) return;
        if (e.Key==Key.Space) PlayPause(s,e);
        else if (e.Key==Key.O && Keyboard.Modifiers==ModifierKeys.Control) ChooseFiles(s,e);
        else return;
        e.Handled=true;
    }
    private void RefreshPreview(int delay=0)
    {
        if (movie==null || exporting!=null || closing) return;
        work=PreviewAsync(ReplacePending(),delay);
    }
    private async Task PreviewAsync(CancellationToken ct, int delay)
    {
        if (movie is not Movie m) return;
        bool compare=Compare.IsChecked==true, animate=playing;
        int start=frame, w=compare?768:1024, h=w*9/16;
        var settings=tune;
        try
        {
            await Task.Delay(delay,ct);
            await serial.WaitAsync(ct);
            try
            {
                var fixedBitmap = new WriteableBitmap(w,h,96,96,PixelFormats.Bgra32,null);
                var originalBitmap = compare ? new WriteableBitmap(640,512,96,96,PixelFormats.Bgra32,null) : null;
                await Task.Run(() =>
                {
                    ct.ThrowIfCancellationRequested();
                    using var lens = new Lens(m,settings,w);
                    bool reuse = !animate && cachedFrame==start && cache!=null;
                    using var decoder = reuse ? null : m.Decode(start,ct);
                    var raw = cache ?? new byte[m.FrameSize];
                    var result = new byte[w*h*4]; var before = compare ? new byte[640*512*4] : null;
                    var timer = new Stopwatch();
                    for (int pos=start; pos<m.Count; pos++)
                    {
                        ct.ThrowIfCancellationRequested();
                        if (decoder!=null)
                        {
                            cachedFrame=-1;
                            decoder.Read.ReadExactly(raw);
                            cache=raw; cachedFrame=pos;
                        }
                        if (pos==start) timer.Start();
                        double wait = (pos-start)/m.Fps-timer.Elapsed.TotalSeconds;
                        if (animate && wait < -0.08 && pos<m.Count-1) continue;
                        if (wait > 0 && ct.WaitHandle.WaitOne(TimeSpan.FromSeconds(wait))) return;
                        lens.Apply(raw);
                        Lens.Paint(lens.Output,w,h,4,result,w,h);
                        if (before!=null) Lens.Paint(raw,m.Width,m.Height,settings.View,before,640,512);
                        Dispatcher.Invoke(() =>
                        {
                            if (ct.IsCancellationRequested) return;
                            fixedBitmap.WritePixels(new Int32Rect(0,0,w,h),result,w*4,0);
                            if (before!=null) originalBitmap!.WritePixels(new Int32Rect(0,0,640,512),before,640*4,0);
                            OriginalPanel.Visibility=compare ? Visibility.Visible : Visibility.Collapsed;
                            Original.Source=originalBitmap; Corrected.Source=fixedBitmap;
                            Placeholder.Visibility=Visibility.Collapsed;
                            ViewBadge.Visibility=Visibility.Visible;
                            SetPosition(pos);
                        });
                        if (!animate) break;
                    }
                });
            }
            finally { serial.Release(); }
        }
        catch (Exception ex)
        {
            if (!ct.IsCancellationRequested)
            {
                Status.Text = ex.Message; Hint.Text="预览失败，请切换片段或时间点";
                Placeholder.Visibility=Visibility.Visible;
            }
        }
        finally { if (!ct.IsCancellationRequested) SetPlaying(false); }
    }

    private void ExportOne(object s, RoutedEventArgs e) => Save(false);
    private void ExportAll(object s, RoutedEventArgs e) => Save(true);
    private void CancelJob(object s,RoutedEventArgs e) => exporting?.Cancel();
    private void OpenOutput(object s, RoutedEventArgs e)
    {
        if (Directory.Exists(destination)) Process.Start(new ProcessStartInfo(destination){UseShellExecute=true});
    }
    private async void Save(bool all)
    {
        if (exporting!=null || closing || Clips.SelectedItem is not FileInfo file) return;
        SetPlaying(false); pending.Cancel();
        var picker = new OpenFolderDialog {Title="选择 MP4 导出目录", InitialDirectory=destination??file.DirectoryName!};
        if (picker.ShowDialog(this)!=true) { RefreshPreview(); return; }
        destination=picker.FolderName;
        var paths = all ? Clips.Items.Cast<FileInfo>().Select(f=>f.FullName).ToArray() : new[]{file.FullName};
        var settings=tune;
        exporting=new();
        var ct=exporting.Token;
        Workspace.IsEnabled=Header.IsEnabled=false;
        SavePanel.Visibility=Reveal.Visibility=Visibility.Collapsed;
        Progress.Visibility=Cancel.Visibility=Visibility.Visible; Progress.Value=0;
        Status.Text="正在检查编码器…";
        var errors=new System.Collections.Generic.List<string>();
        int done=0;
        await serial.WaitAsync();
        try
        {
            await Task.Run(() =>
            {
                bool hardware=Movie.Hardware(settings.Width,settings.Height,ct);
                for (int i=0; i<paths.Length; i++)
                {
                    ct.ThrowIfCancellationRequested();
                    try
                    {
                        using var extra = movie?.Source==paths[i] ? null : Movie.Open(paths[i],ct);
                        var current = extra ?? movie!;
                        current.Export(settings,destination,hardware,ct,(percent,mode) => Dispatcher.Invoke(() =>
                        {
                            Progress.Value=(i+percent)/paths.Length;
                            Status.Text=$"正在导出 {i+1} / {paths.Length}   ·   {mode}   ·   {Progress.Value:P0}";
                        }));
                        done++;
                    }
                    catch (Exception ex) when (!ct.IsCancellationRequested) { errors.Add(Path.GetFileName(paths[i])+"  "+ex.Message); }
                }
            });
            Status.Text=$"已导出 {done} 个视频"+(errors.Count>0?$"，{errors.Count} 个失败":"");
            if (errors.Count!=0) MessageBox.Show(this,string.Join(Environment.NewLine,errors.Take(8)),"部分文件未能导出");
        }
        catch (Exception ex) { Status.Text=ct.IsCancellationRequested?$"已取消，保留 {done} 个视频":ex.Message; }
        finally
        {
            serial.Release();
            exporting.Dispose(); exporting=null;
            Workspace.IsEnabled=Header.IsEnabled=true;
            SavePanel.Visibility=Visibility.Visible;
            Reveal.Visibility=done>0?Visibility.Visible:Visibility.Collapsed;
            Progress.Visibility=Cancel.Visibility=Visibility.Collapsed;
        }
    }
    private async void OnClosing(object? sender,CancelEventArgs e)
    {
        if (closed) return;
        e.Cancel=true;
        if (closing) return;
        if (exporting!=null && MessageBox.Show(this,"取消当前导出并关闭？已完成的文件会保留。","LensFix",MessageBoxButton.YesNo)!=MessageBoxResult.Yes) return;
        closing=true; IsEnabled=false; exporting?.Cancel(); pending.Cancel();
        await Task.Yield();
        await serial.WaitAsync();
        movie?.Dispose();
        if (!testing)
        {
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(prefs)!);
                File.WriteAllText(prefs,JsonSerializer.Serialize(new Preferences(tune,lastFolder)));
            }
            catch (Exception) { /* Avoid blocking exit on a read-only profile. */ }
        }
        closed=true; Close();
    }

    internal async Task SmokePreview(string input,string folder)
    {
        Compare.IsChecked=true;
        Add([input]); await work;
        if (movie==null || Corrected.Source==null || Original.Source==null) throw new Exception(Status.Text);
        SetTune(new Tune(4)); await work;
        MoveTo(8); await work;
        if (frame!=8 || Placeholder.IsVisible || !OriginalPanel.IsVisible) throw new Exception("Preview failed: "+Status.Text);
        UpdateLayout();
        var bitmap = new RenderTargetBitmap((int)ActualWidth,(int)ActualHeight,96,96,PixelFormats.Pbgra32);
        bitmap.Render(this);
        var png=new PngBitmapEncoder();
        png.Frames.Add(BitmapFrame.Create(bitmap));
        using var f=File.Create(Path.Combine(folder,"preview.png"));
        png.Save(f);
        movie.Dispose(); movie=null;
    }
}
