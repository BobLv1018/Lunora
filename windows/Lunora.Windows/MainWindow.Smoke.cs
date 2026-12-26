#if LUNORA_SMOKE
using Lunora.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Media.Imaging;
using System.Runtime.InteropServices.WindowsRuntime;
using Windows.Graphics.Imaging;
using Windows.Storage.Streams;

namespace Lunora.Desktop;

// Opt-in visual checks only. Never touch the user's database or start audio.
public sealed partial class MainWindow
{
    private static readonly string Output = Path.Combine(Environment.CurrentDirectory, "artifacts", "smoke");
    private static readonly string Report = Path.Combine(Output, "result.txt");

    public static MainWindow CreateSmokeWindow()
    {
        Directory.CreateDirectory(Output);
        File.WriteAllText(Report, "Starting\n");
        Application.Current.UnhandledException += (_, e) => File.AppendAllText(Report, e.Exception.ToString());
        try
        {
            var database = Path.Combine(Output, $"{Guid.NewGuid():N}.db");
            var window = new MainWindow(new LibraryStore(database));
            window.Root.Loaded += window.CheckViews;
            return window;
        }
        catch (Exception e)
        {
            File.AppendAllText(Report, e.ToString());
            throw;
        }
    }

    private async void CheckViews(object sender, RoutedEventArgs e)
    {
        Root.Loaded -= CheckViews;
        try
        {
            for (int i = 0; i < 100 && !ready; i++) await Task.Delay(50);
            if (!ready || tracks.Count > 0) throw new InvalidOperationException("Expected an empty test library.");
            ThemeChoice.SelectedIndex = 1;
            await Snapshot("home", 1152, 776);
            Navigate("Library");
            await Snapshot("empty", 820, 620);
            Navigate("Settings");
            ThemeChoice.SelectedIndex = 2;
            await Snapshot("settings", 1080, 740);
            Back();
            if (section != "Library") throw new InvalidOperationException("Navigation history failed.");
            Navigate("Home");
            await Snapshot("narrow", 520, 680);
            if (Search.ActualWidth < 250 || SearchRow.Content == null)
                throw new InvalidOperationException("Narrow search is clipped.");

            // WAV container with no samples. Exercise the picker-independent import path without audio.
            string path = Path.Combine(Output, "empty.wav");
            File.WriteAllBytes(path, Convert.FromHexString(
                "524946462400000057415645666D74201000000001000100401F0000803E0000020010006461746100000000"));
            await ImportAsync([Output, path]);
            if (tracks.Count != 1 || player.Playing || player.Queue.Current != null)
                throw new InvalidOperationException("File import did not stay idle or deduplicate.");
            store.Remove(path);
            var mock = Enumerable.Range(1, 12).Select(i => new Track(Path.Combine(Output, $"test-{i}.flac"),
                $"测试曲目 {i:00}", "本地艺术家", "示例专辑", 210000 + i * 1000)).ToArray();
            store.Import(mock);
            await ReloadTracks();
            Navigate("Library");
            await Snapshot("tracks", 1120, 724);
            ToggleFavorite(mock[0]);
            Navigate("Favorites");
            if (visible.Length != 1) throw new InvalidOperationException("Favorite view failed.");
            player.Queue.Replace(mock.Select(m => m.Path), mock[0].Path);
            File.WriteAllText(Path.ChangeExtension(mock[0].Path, ".lrc"), "[00:01]测试 1\n[00:03]测试 2");
            UpdateCurrent();
            Navigate("Queue");
            await Snapshot("queue", 780, 610);
            Navigate("Now");
            await Snapshot("now", 1080, 720);
            if (lyrics.Count != 2 || SearchRow.Content != null) throw new InvalidOperationException("Lyrics or search layout failed.");
            query = "02";
            Navigate("Search");
            if (visible.Length != 1 || visible[0] != mock[1]) throw new InvalidOperationException("Search failed.");
            if (player.Playing || player.Queue.Current != mock[0].Path)
                throw new InvalidOperationException("View switch changed playback.");
            File.AppendAllText(Report, "PASS\n");
        }
        catch (Exception ex) { File.AppendAllText(Report, ex.ToString()); }
        finally { Close(); }
    }

    private async Task Snapshot(string name, int width, int height)
    {
        double scale = Root.XamlRoot.RasterizationScale;
        AppWindow.ResizeClient(new((int)(width * scale), (int)(height * scale)));
        await Task.Delay(540);
        File.AppendAllText(Report, $"{name} {Root.ActualWidth} x {Root.ActualHeight} {Root.ActualTheme} {Navigation.DisplayMode}\n");
        var render = new RenderTargetBitmap();
        await render.RenderAsync(Root, (int)(width / scale), (int)(Root.ActualHeight / scale));
        var pixels = await render.GetPixelsAsync();
        using var stream = new InMemoryRandomAccessStream();
        var encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, stream);
        encoder.SetPixelData(BitmapPixelFormat.Bgra8, BitmapAlphaMode.Premultiplied, (uint)render.PixelWidth,
            (uint)render.PixelHeight, 96, 96, pixels.ToArray());
        await encoder.FlushAsync();
        stream.Seek(0);
        using var output = File.Create(Path.Combine(Output, $"{name}.png"));
        await stream.AsStreamForRead().CopyToAsync(output);
    }
}
#endif
