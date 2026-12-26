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
            var window = new MainWindow(new LibraryStore(database), Output);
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
            await catalogLoad;
            await Snapshot("home", 1152, 776);
            ThemeChoice.SelectedIndex = 2;
            SiteChoice.SelectedIndex = 1;
            await catalogLoad;
            await Snapshot("qq", 1190, 820);
            Navigate("Charts");
            await catalogLoad;
            await Snapshot("charts", 1120, 730);
            SubmitSearch("Lunora");
            await catalogLoad;
            await Snapshot("results", 1080, 720);
            SiteChoice.SelectedIndex = 0;
            await catalogLoad;
            Navigate("Playlists");
            await catalogLoad;
            await Snapshot("playlists", 1080, 760);
            if (Home.FirstPlaylist is { } list)
            {
                OpenCatalogItem(list);
                await catalogLoad;
                await Snapshot("playlist", 1080, 740);
            }
            ThemeChoice.SelectedIndex = 1;
            Navigate("Accounts");
            await Snapshot("accounts", 1120, 760);
            await CheckAccounts();
            await CheckPrivateLibrary();
            Navigate("Library");
            await Snapshot("empty", 820, 620);
            Navigate("Settings");
            ThemeChoice.SelectedIndex = 2;
            await Snapshot("settings", 1080, 740);
            Back();
            if (section != "Library") throw new InvalidOperationException("Navigation history failed.");
            Navigate("Home");
            await Snapshot("narrow", 520, 680);
            if (Search.ActualWidth < 200 || SearchRow.Content == null)
                throw new InvalidOperationException("Narrow search is clipped.");

            // WAV container with no samples. Exercise the picker-independent import path without audio.
            var fixtures = Directory.CreateDirectory(Path.Combine(Output, "fixtures")).FullName;
            string path = Path.Combine(fixtures, "empty.wav");
            File.WriteAllBytes(path, Convert.FromHexString(
                "524946462400000057415645666D74201000000001000100401F0000803E0000020010006461746100000000"));
            await ImportAsync([fixtures, path]);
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

    private async Task CheckAccounts()
    {
        var isolated = new Services.AccountVault(Path.Combine(Output, "test-vault"));
        var fake = new JellyfinSession
        {
            Server = "https://example.invalid/", UserId = "test", Name = "Test",
            DeviceId = Guid.NewGuid().ToString("N"), AccessToken = Guid.NewGuid().ToString("N")
        };
        await isolated.SaveAsync(fake);
        if ((await isolated.LoadAsync())?.AccessToken != fake.AccessToken)
            throw new InvalidOperationException("Session round trip failed.");
        isolated.Clear();
        if (await isolated.LoadAsync() != null) throw new InvalidOperationException("Session removal failed.");
        File.AppendAllText(Report, "Protected session OK\n");
        foreach (var service in Enum.GetValues<MusicSite>())
        {
            OpenOfficial(service, service.Profile());
            await browserLoad;
            var initialLoad = browserLoad;
            Back();
            if (WebBar.Visibility != Visibility.Visible || Web.Address != service.Profile())
                throw new InvalidOperationException("Background website was lost.");
            Navigate("Official");
            if (initialLoad != browserLoad) throw new InvalidOperationException("Unexpected website reload.");
            if (service == MusicSite.NetEase)
            {
                var next = new CatalogItem(service, "1", "Test", "", "", "", 0);
                OpenCatalogItem(next);
                await browserLoad;
                if (Web.Address?.Fragment != next.OfficialPage.Fragment)
                    throw new InvalidOperationException("Website ignored a fragment-only change.");
            }
            CloseSite();
            if (section != "Accounts" || Dock.Visibility != Visibility.Visible || Web.Address != null)
                throw new InvalidOperationException("Failed to restore player.");
            await Web.ClearAsync(service, profileDir);
            File.AppendAllText(Report, $"{service} WebView2 lifecycle OK\n");
        }
    }

    private sealed class TestLibrary : HttpMessageHandler
    {
        public bool Expired { get; set; }

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken token)
        {
            token.ThrowIfCancellationRequested();
            if (Expired) return Task.FromResult(new HttpResponseMessage(System.Net.HttpStatusCode.Unauthorized));
            string path = request.RequestUri!.AbsolutePath;
            string? data = path switch
            {
                "/Users/AuthenticateByName" => System.Text.Json.JsonSerializer.Serialize(new
                {
                    User = new { Id = "a", Name = "Lunora Test" }, AccessToken = Guid.NewGuid().ToString("N")
                }),
                "/Users/a/Items" => System.Text.Json.JsonSerializer.Serialize(new
                {
                    TotalRecordCount = 8,
                    Items = Enumerable.Range(1, 8).Select(i => new { Id = i.ToString(), Name = $"服务器测试曲目 {i:00}",
                        Artists = new[] { "示例艺术家" }, Album = "示例专辑", RunTimeTicks = 2100000000,
                        UserData = new { IsFavorite = i % 3 == 0, LastPlayedDate = i == 4 ? "2020-01-01T00:00:00Z" : "" } })
                }),
                _ => null
            };
            return Task.FromResult(data == null ? new HttpResponseMessage(System.Net.HttpStatusCode.NotFound) :
                new HttpResponseMessage(System.Net.HttpStatusCode.OK) { Content = new StringContent(data) });
        }
    }

    private async Task CheckPrivateLibrary()
    {
        var handler = new TestLibrary();
        var client = new JellyfinClient("https://example.invalid", handler: handler);
        await RunServer(token => SignIn(client, "test", "", false, token));
        if (jellyfin != client || remote.Count != 8) throw new InvalidOperationException("Private library login failed.");
        await Snapshot("connected", 1120, 760);
        Navigate("Server");
        await Snapshot("server", 1120, 760);
        ServerFilter.SelectedIndex = 1;
        if (visible.Length != 2 || visible.Any(t => !t.Favorite)) throw new InvalidOperationException("Server favorites failed.");
        ServerFilter.SelectedIndex = 2;
        if (visible.Length != 1 || visible[0].LastPlayed == 0) throw new InvalidOperationException("Server history failed.");
        ServerFilter.SelectedIndex = 0;
        SubmitSearch("03");
        if (visible.Length != 1 || !visible[0].Remote) throw new InvalidOperationException("Server search failed.");
        player.Queue.Append(visible[0].Path);
        handler.Expired = true;
        await RunServer(async token => { await client.LibraryAsync(token); });
        if (section != "Accounts" || player.Queue.Items.Count != 0 || jellyfin != null || remote.Count > 0)
            throw new InvalidOperationException("Expired private session was not detached.");
        File.AppendAllText(Report, "Isolated Jellyfin login, search and session expiry OK\n");
    }

    private async Task Snapshot(string name, int width, int height)
    {
        double scale = Root.XamlRoot.RasterizationScale;
        AppWindow.ResizeClient(new((int)(width * scale), (int)(height * scale)));
        await Task.Delay(name is "home" or "qq" or "charts" or "results" ? 2700 : 600);
        File.AppendAllText(Report, $"{name} {Root.ActualWidth} x {Root.ActualHeight} {Root.ActualTheme} {Navigation.DisplayMode}" +
            (Home.Visibility == Visibility.Visible ? $" catalog items {Home.ResultCount}" : "") + "\n");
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
