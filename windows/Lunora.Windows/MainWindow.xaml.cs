using Lunora.Core;
using Lunora.Desktop.Services;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Windows.ApplicationModel.DataTransfer;
using Windows.Graphics;

namespace Lunora.Desktop;

public sealed partial class MainWindow : Window
{
    [System.Runtime.InteropServices.DllImport("user32.dll")]
    private static extern uint GetDpiForWindow(IntPtr window);

    private readonly LibraryStore store;
    private readonly PlaybackService player;
    private readonly DispatcherTimer clock = new() { Interval = TimeSpan.FromMilliseconds(250) };
    private sealed record Location(string Page, string Query, CatalogItem? List, MusicSite Site);
    private readonly Stack<Location> history = new();
    private Dictionary<string, Track> tracks = new(StringComparer.OrdinalIgnoreCase);
    private CancellationTokenSource? import;
    private bool ready, closed, picking;
    private string section = "Home";
    private string query = "";
    private Track? Lookup(string path) => tracks.GetValueOrDefault(path) ?? remote.GetValueOrDefault(path);
    private Track? CurrentTrack => player.Queue.Current is string path ? Lookup(path) : null;
    private static Visibility Show(bool value) => value ? Visibility.Visible : Visibility.Collapsed;

    public MainWindow(LibraryStore library, string dataDirectory)
    {
        InitializeComponent();
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(CaptionBar);
        AppWindow.SetIcon(Path.Combine(AppContext.BaseDirectory, "Assets", "Lunora.ico"));
        var display = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Primary);
        double scale = GetDpiForWindow(WinRT.Interop.WindowNative.GetWindowHandle(this)) / 96d;
        int width = Math.Min((int)(1250 * scale), (int)(display.WorkArea.Width * .94));
        int height = Math.Min((int)(848 * scale), (int)(display.WorkArea.Height * .94));
        AppWindow.MoveAndResize(new RectInt32(display.WorkArea.X + (display.WorkArea.Width - width) / 2,
            display.WorkArea.Y + (display.WorkArea.Height - height) / 2, width, height));
        if (AppWindow.Presenter is OverlappedPresenter presenter)
        {
            presenter.PreferredMinimumWidth = Math.Min(width, (int)(490 * scale));
            presenter.PreferredMinimumHeight = Math.Min(height, (int)(470 * scale));
        }

        store = library;
        profileDir = dataDirectory;
        vault = new AccountVault(profileDir);
        SetSite(store.SelectedSite);
        player = new PlaybackService(DispatcherQueue, Lookup, () => jellyfin);
        var state = store.LoadSession();
        player.Restore(state);
        ThemeChoice.SelectedIndex = state.Theme switch { "Light" => 1, "Dark" => 2, _ => 0 };
        Dock.Connect(player);
        Dock.ActionRequested += TransportAction;
        Home.Navigate += target => Navigate(target);
        Home.Open += OpenCatalogItem;
        Home.Visit += item => OpenOfficial(item.Site, item.OfficialPage);
        Home.RefreshRequested += () => Navigate(section, false, true);
        Home.Pin += (song, add) =>
        {
            if (Write(() => store.Bookmark(song, add))) Home.SetBookmarks(store.Bookmarks());
        };
        player.Changed += UpdateCurrent;
        player.Played += RecordPlay;
        player.Started += CloseSite;
        Web.CloseRequested += CloseSite;
        Web.SessionChanged += UpdateWebsite;
        player.Failed += () => Notify(CurrentTrack?.Remote == true
            ? "无法播放服务器歌曲。请检查网络、账号权限和媒体格式，或刷新音乐库。"
            : "无法播放这首歌曲。请检查文件是否仍可访问，以及系统是否支持该格式。", InfoBarSeverity.Error);
        clock.Tick += (_, _) => { Dock.Tick(); UpdateLine(); };
        Closed += OnClosed;
        Root.Loaded += OnReady;
    }

    private async void OnReady(object sender, RoutedEventArgs args)
    {
        Root.Loaded -= OnReady;
        try { await ReloadTracks(); }
        catch (Microsoft.Data.Sqlite.SqliteException)
        {
            Notify("音乐库读取失败。请检查本机存储后重新启动。", InfoBarSeverity.Error);
            return;
        }
        if (closed) return;
        ready = true;
        Navigate("Home", false);
        UpdateCurrent();
        clock.Start();
        await RestoreAccount();
    }

    private async Task ReloadTracks()
    {
        var library = await Task.Run(() => store.LoadTracks().ToDictionary(t => t.Path, StringComparer.OrdinalIgnoreCase));
        if (!closed) tracks = library;
    }

    private void OnClosed(object sender, WindowEventArgs args)
    {
        closed = true;
        clock.Stop();
        import?.Cancel();
        Home.Hide();
        Web.ClosePage();
        serverOps?.Cancel();
        try
        {
            var queue = player.Queue;
            if (ready)
                store.SaveSession(new(queue.Items.Where(tracks.ContainsKey).ToArray(),
                    CurrentTrack?.Remote == true ? null : queue.Current, CurrentTrack?.Remote == true ? 0 : player.PositionMs,
                    Root.RequestedTheme.ToString(), player.Volume, queue.Repeat));
        }
        catch (Microsoft.Data.Sqlite.SqliteException) { /* Never discard the previous transaction. */ }
        finally { player.Dispose(); jellyfin?.Dispose(); }
    }

    private void TogglePane(TitleBar sender, object args) => Navigation.IsPaneOpen = !Navigation.IsPaneOpen;
    private void LayoutSearch(object sender, SizeChangedEventArgs args)
    {
        bool compact = args.NewSize.Width < 720;
        Body.Padding = compact ? new Thickness(16, 12, 16, 0) : new Thickness(26, 16, 26, 0);
        AlbumPanel.Visibility = HeaderAccount.Visibility = AddButtonLabel.Visibility = PlayAllLabel.Visibility = Show(!compact);
        Grid.SetColumn(LyricsPanel, compact ? 0 : 1);
        Grid.SetColumnSpan(LyricsPanel, compact ? 2 : 1);
        Heading.FontSize = compact ? 22 : 26;
        // Keep the active playback destinations visible above the fixed account footer.
        bool belowSearch = args.NewSize.Width < 1060;
        double navHeight = args.NewSize.Height - (belowSearch ? 40 : 0);
        OnlineHeader.Visibility = Show(navHeight >= 784);
        PlayerHeader.Visibility = Show(navHeight >= 830);
        LibraryHeader.Visibility = Show(navHeight >= 722);
        EmptyRecord.Height = navHeight < 600 ? 58 : 119;
        if (belowSearch == (SearchRow.Content != null)) return;
        bool focused = Search.FocusState != FocusState.Unfocused;
        if (belowSearch)
        {
            CaptionBar.Content = null;
            SearchGroup.Width = double.NaN;
            SearchRow.Content = SearchGroup;
        }
        else
        {
            SearchRow.Content = null;
            SearchGroup.Width = 378;
            CaptionBar.Content = SearchGroup;
        }
        SearchRow.Visibility = Show(belowSearch);
        if (focused) Search.Focus(FocusState.Programmatic);
    }

    private void GoBack(TitleBar sender, object args) => Back();
    private void BackInvoked(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs e)
    {
        e.Handled = true;
        Back();
    }

    private void Back()
    {
        if (QueuePeek.Visibility == Visibility.Visible) { ShowQueuePeek(false); return; }
        if (!history.TryPop(out var previous)) return;
        query = previous.Query;
        currentPlaylist = previous.List;
        SetSite(previous.Site);
        Navigate(previous.Page, false);
    }

    private void NavigateItem(NavigationView sender, NavigationViewItemInvokedEventArgs args)
    {
        if (args.InvokedItemContainer?.Tag is string target) Navigate(target);
    }

    private bool changingScope;
    private MusicSite site, officialSite;
    private Uri? officialUrl;
    private CatalogItem? currentPlaylist;
    private Task catalogLoad = Task.CompletedTask;

    private void Navigate(string target, bool remember = true, bool refresh = false)
    {
        if (!ready || closed) return;
        ShowQueuePeek(false);
        if (target == "Server" && jellyfin == null) target = "Accounts";
        if (target != section && remember && section != "Official")
            history.Push(new(section, query, currentPlaylist, site));
        section = target;
        if (section is not ("Search" or "OnlineSearch" or "ServerSearch")) query = "";
        if (Search.Text != query) Search.Text = query;
        var item = section switch
        {
            "Library" => LibraryItem, "Favorites" => FavoritesItem, "History" => HistoryItem,
            "Queue" => QueueItem, "Now" => NowItem, "Home" => HomeItem, "Settings" => SettingsItem,
            "Charts" => ChartsItem, "Playlists" or "Playlist" => ListsItem, "Accounts" => AccountItem,
            "Bookmarks" => SavedItem, "Server" or "ServerSearch" => ServerItem, _ => null
        };
        Navigation.SelectedItem = item;
        foreach (var link in Navigation.MenuItems.Concat(Navigation.FooterMenuItems).OfType<NavigationViewItem>())
            link.FontWeight = link == item ? Microsoft.UI.Text.FontWeights.SemiBold : Microsoft.UI.Text.FontWeights.Normal;
        CaptionBar.IsBackButtonEnabled = history.Count > 0;
        Heading.Text = section switch
        {
            "Playlist" => "歌单详情", "Playlists" => "网易云精选歌单",
            "Official" => officialSite.Name(),
            "Search" or "OnlineSearch" or "ServerSearch" => "搜索结果",
            _ => item?.Content?.ToString() ?? "发现音乐"
        };
        changingScope = true;
        Scope.SelectedIndex = section switch
        {
            "Library" or "History" or "Favorites" or "Search" => 2,
            "Server" or "ServerSearch" => 3, "Official" => (int)officialSite, _ => (int)site
        };
        Scope.Visibility = Show(section is not ("Home" or "Charts" or "OnlineSearch"));
        Search.PlaceholderText = Scope.Visibility == Visibility.Collapsed ? $"搜索{site.Name()}的歌曲或艺术家" : "搜索音乐";
        changingScope = false;
        bool discovery = section is "Home" or "Charts" or "Playlists" or "Playlist" or "OnlineSearch" or "Bookmarks";
        Home.Visibility = Show(discovery);
        DiscoveryTools.Visibility = Show(discovery && section != "Bookmarks" || section == "Server");
        ServerFilter.Visibility = Show(section == "Server");
        SiteSwitch.Visibility = Show(section is "Home" or "Charts" or "OnlineSearch");
        Accounts.Visibility = Show(section == "Accounts");
        Web.Visibility = Show(section == "Official");
        ShowTransport();
        Now.Visibility = Show(section == "Now");
        Settings.Visibility = Show(section == "Settings");
        Collection.Visibility = Show(section is "Library" or "Favorites" or "History" or "Queue" or "Search" or "Server" or "ServerSearch");
        AddButton.Visibility = Show(section == "Library");
        Sort.Visibility = Show(section is "Library" or "Favorites" or "Search" or "ServerSearch" ||
            section == "Server" && ServerFilter.SelectedIndex != 2);
        ClearQueue.Visibility = Show(section == "Queue");
        Notice.IsOpen = false;
        if (discovery)
            catalogLoad = Home.Present(section, site, query, currentPlaylist, store.Bookmarks(), refresh);
        else Home.Hide();
        // NetEase routes are in the fragment. Uri.Equals ignores fragments.
        if (section == "Official" && officialUrl != null && Web.Address?.AbsoluteUri != officialUrl.AbsoluteUri)
        {
            player.PauseForWebsite();
            browserLoad = Web.OpenAsync(officialSite, officialUrl, profileDir);
        }
        Refresh();
        if (section == "Now") UpdateLine(true);
    }

    private void OpenCatalogItem(CatalogItem item)
    {
        if (item.IsPlaylist) { currentPlaylist = item; Navigate("Playlist"); }
        else OpenOfficial(item.Site, item.OfficialPage);
    }

    private void OpenOfficial(MusicSite service, Uri uri)
    {
        officialSite = service;
        officialUrl = uri;
        Navigate("Official");
    }

    private Task browserLoad = Task.CompletedTask;

    private void ShowTransport()
    {
        Dock.Visibility = Show(officialUrl == null);
        WebBar.Visibility = Show(officialUrl != null && section != "Official");
        WebLabel.Text = officialSite.Name() + "  ·  官方网页";
    }

    private void ReturnToSite(object sender, RoutedEventArgs e) => Navigate("Official");

    private void CloseSite(object sender, RoutedEventArgs e) => CloseSite();

    private void CloseSite()
    {
        if (officialUrl == null) return;
        Web.ClosePage();
        officialUrl = null;
        if (section == "Official")
        {
            if (history.Count == 0) Navigate("Home", false);
            else Back();
        }
        ShowTransport();
    }

    private void SetSite(MusicSite service)
    {
        changingScope = true;
        site = service;
        SiteChoice.SelectedIndex = (int)service;
        CloudFace.Visibility = Show(service == MusicSite.NetEase);
        QQFace.Visibility = Show(service == MusicSite.QQ);
        changingScope = false;
    }

    private void SwitchSite(object sender, SelectionChangedEventArgs e)
    {
        if (changingScope || !ready || SiteChoice.SelectedIndex < 0) return;
        SetSite((MusicSite)SiteChoice.SelectedIndex);
        Write(() => store.SelectedSite = site);
        Navigate(section, false);
    }

    private void ScopeChanged(object sender, SelectionChangedEventArgs e)
    {
        if (changingScope || !ready || Scope.SelectedIndex < 0) return;
        string previousText = Search.Text;
        if (Scope.SelectedIndex < 2)
        {
            SetSite((MusicSite)Scope.SelectedIndex);
            Navigate("Home");
        }
        else Navigate(Scope.SelectedIndex == 2 ? "Library" : "Server");
        Search.Text = previousText;
        Search.Focus(FocusState.Programmatic);
    }

    private void ReloadClick(object sender, RoutedEventArgs e)
    {
        if (section == "Server") ReloadServer();
        else Navigate(section, false, true);
    }

    private void SearchChanged(AutoSuggestBox sender, AutoSuggestBoxTextChangedEventArgs e)
    {
        if (!ready || e.Reason != AutoSuggestionBoxTextChangeReason.UserInput) return;
        if (sender.Text.Trim().Length == 0)
        {
            if (section is "Search" or "OnlineSearch" or "ServerSearch") Back();
        }
        else if (Scope.SelectedIndex > 1) SubmitSearch(sender.Text);
    }

    private void SearchSubmitted(AutoSuggestBox sender, AutoSuggestBoxQuerySubmittedEventArgs e) =>
        SubmitSearch(e.QueryText);

    private void SubmitSearch(string text)
    {
        if (string.IsNullOrWhiteSpace(text)) return;
        if (text.Length > 120) { Notify("请输入 120 个字符以内的关键词。"); return; }
        string target = Scope.SelectedIndex switch { 2 => "Search", 3 => "ServerSearch", _ => "OnlineSearch" };
        if (target == "ServerSearch" && jellyfin == null) { Navigate("Accounts"); return; }
        if (target == "OnlineSearch") SetSite((MusicSite)Scope.SelectedIndex);
        query = text.Trim();
        Navigate(target);
    }

    private void FindInvoked(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs e)
    {
        e.Handled = Search.Focus(FocusState.Keyboard);
    }

    private void OpenInvoked(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs e)
    {
        e.Handled = true;
        Pick(false);
    }

    private void ChooseFolder(object sender, RoutedEventArgs e) => Pick(true);
    private void ChooseFiles(object sender, RoutedEventArgs e) => Pick(false);
    private void OpenLibrary(object sender, RoutedEventArgs e) => Navigate("Library");
    private void CancelImport(object sender, RoutedEventArgs e) => import?.Cancel();

    private async void Pick(bool folder)
    {
        if (!ready || picking || import != null) return;
        picking = true;
        try
        {
            string[] paths = await LocalMusic.PickAsync(WinRT.Interop.WindowNative.GetWindowHandle(this), folder);
            if (!closed && paths.Length > 0) await ImportAsync(paths);
        }
        catch (Exception) { Notify("无法打开所选位置，请检查文件夹权限。", InfoBarSeverity.Error); }
        finally { picking = false; }
    }

    private void OnDragOver(object sender, DragEventArgs e)
    {
        e.AcceptedOperation = ready && import == null && e.DataView.Contains(StandardDataFormats.StorageItems)
            ? DataPackageOperation.Copy : DataPackageOperation.None;
        e.DragUIOverride.Caption = "添加到音乐库";
        e.Handled = true;
    }

    private async void OnDrop(object sender, DragEventArgs e)
    {
        if (!ready || import != null || !e.DataView.Contains(StandardDataFormats.StorageItems)) return;
        var deferral = e.GetDeferral();
        try
        {
            var files = await e.DataView.GetStorageItemsAsync();
            if (!closed) await ImportAsync(files.Select(f => f.Path).ToArray());
        }
        catch (Exception) { Notify("无法读取拖入的文件，请通过“添加音乐”选择。", InfoBarSeverity.Error); }
        finally { deferral.Complete(); }
    }

    private async Task ImportAsync(string[] paths)
    {
        if (import != null) return;
        using var operation = new CancellationTokenSource();
        import = operation;
        ImportMessage.Text = "正在读取音乐文件…";
        ImportStatus.Visibility = Visibility.Visible;
        var progress = new Progress<int>(count => ImportMessage.Text = $"已读取 {count} 首歌曲");
        try
        {
            var result = await Task.Run(() => LocalMusic.ImportAsync(store, paths, progress, operation.Token));
            if (closed) return;
            if (result.Count > 0)
            {
                await ReloadTracks();
                if (closed) return;
                Navigate("Library");
                Dock.Update(CurrentTrack, Artwork.Source);
            }
            string message = result.Count > 0 ? $"已添加或更新 {result.Count} 首歌曲。" : "没有找到支持的音乐文件。";
            if (result.Skipped > 0) message += $" 已跳过 {result.Skipped} 个无法读取的项目。";
            Notify(message, result.Count > 0 ? InfoBarSeverity.Success : InfoBarSeverity.Warning);
        }
        catch (OperationCanceledException) { Notify("已取消导入。"); }
        catch (Exception) { Notify("未能完成导入，请检查文件权限和磁盘空间。", InfoBarSeverity.Error); }
        finally
        {
            import = null;
            if (!closed) ImportStatus.Visibility = Visibility.Collapsed;
        }
    }

    private void Notify(string text, InfoBarSeverity severity = InfoBarSeverity.Informational)
    {
        if (closed) return;
        Notice.Message = text;
        Notice.Severity = severity;
        Notice.IsOpen = true;
    }

    private void ThemeChanged(object sender, SelectionChangedEventArgs e)
    {
        Root.RequestedTheme = ThemeChoice.SelectedIndex switch
        {
            1 => ElementTheme.Light, 2 => ElementTheme.Dark, _ => ElementTheme.Default
        };
        ThemeBase.Visibility = Show(Root.RequestedTheme != ElementTheme.Default ||
            !Microsoft.UI.Composition.SystemBackdrops.MicaController.IsSupported());
    }

    private async void ShowLicense(object sender, RoutedEventArgs e)
    {
        var viewer = new ScrollViewer
        {
            MaxHeight = 400,
            Content = new TextBlock
            {
                TextWrapping = TextWrapping.Wrap, IsTextSelectionEnabled = true,
                Text = await File.ReadAllTextAsync(Path.Combine(AppContext.BaseDirectory, "LICENSE.txt"))
            }
        };
        await new ContentDialog { Title = "GNU GPLv3", Content = viewer, CloseButtonText = "关闭",
            XamlRoot = Root.XamlRoot, RequestedTheme = Root.ActualTheme }.ShowAsync();
    }
}
