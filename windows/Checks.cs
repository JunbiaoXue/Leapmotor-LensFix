using System;
using System.IO;
using System.Linq;
using System.Threading;

namespace LensFix;

internal static class Checks
{
    public static void Run(string input, string folder)
    {
        var ct = CancellationToken.None;
        using var movie = Movie.Open(input, ct);
        void Assert(bool ok, string reason) { if (!ok) throw new InvalidDataException(reason); }
        Assert(movie.Count >= 10 && movie.Fps == 25, "Invalid input for test");
        byte[] frame = new byte[movie.FrameSize];
        using (var decode = movie.Decode(movie.Count - 1, ct)) decode.Read.ReadExactly(frame);
        foreach (int view in Enumerable.Range(0, 5))
        foreach (int fov in new[] {78,96,114})
        {
            var tune = new Tune(view,fov);
            Assert(Lens.Angle(tune) <= fov && Lens.Angle(tune) > 60, "Invalid FOV");
            using var lens = new Lens(movie,tune,768);
            lens.Apply(frame);
            var pixels = new byte[768*432*4];
            Lens.Paint(lens.Output,768,432,4,pixels,768,432);
            Assert(pixels[3] == 255 && pixels.Take(768*432*4).Distinct().Count()>30, "No image");
        }
        if (movie.Count > 200) return;
        foreach (var view in new[] {0, 1, 2, 3, 4, 4})
        {
            var tune = new Tune(view);
            string result = movie.Export(tune,folder,false,ct,(_,_)=>{});
            var probe = Tool.Run(["-select_streams","v:0","-show_entries","stream=width,height,avg_frame_rate,nb_frames",
                "-of","csv=p=0",result],ct,true).Trim();
            Assert(probe == $"{tune.Width},{tune.Height},25/1,{movie.Count}", probe);
            var audio = Tool.Run(["-select_streams","a:0","-show_entries","stream=codec_name","-of","csv=p=0",result],ct,true);
            Assert(movie.Audio == (audio.Trim()=="aac"), "Audio mismatch");
        }
        using var cancel = new CancellationTokenSource();
        try
        {
            movie.Export(new Tune(),folder,false,cancel.Token,(_,_)=>cancel.Cancel());
            throw new Exception("Failed to cancel export");
        }
        catch (Exception) when (cancel.IsCancellationRequested) { }
        Assert(!Directory.EnumerateFiles(folder,".LensFix-*.mp4").Any(),"Incomplete file remained");
        Assert(Directory.EnumerateFiles(folder,"*_四路_2.mp4").Any(),"Collision handling failed");
    }
}
