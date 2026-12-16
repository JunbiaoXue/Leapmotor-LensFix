using System;
using System.IO;
using System.Windows;

namespace LensFix;
public partial class App : Application
{
    protected override async void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        if (e.Args.Length == 3 && e.Args[0]=="--self-test")
        {
            var folder = Path.GetFullPath(e.Args[2]);
            try
            {
                Directory.CreateDirectory(folder);
                var window = new MainWindow(true);
                window.Show();
                await window.SmokePreview(e.Args[1],folder);
                await System.Threading.Tasks.Task.Run(() => Checks.Run(e.Args[1],folder));
                File.WriteAllText(Path.Combine(folder,"passed.txt"),"OK");
                Shutdown(0);
            }
            catch (Exception err)
            {
                File.WriteAllText(Path.Combine(folder,"failure.txt"),err.ToString());
                Shutdown(1);
            }
            return;
        }
        ShutdownMode = ShutdownMode.OnMainWindowClose;
        var ui = new MainWindow(false);
        MainWindow = ui;
        ui.Show();
        if (e.Args.Length > 0) ui.Add(e.Args);
    }
}
