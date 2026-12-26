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
    private readonly Stack<string> history = [];
    private Dictionary<string, Track> tracks = new(StringComparer.OrdinalIgnoreCase);
    private CancellationTokenSource? import;
    private bool ready, closed, picking;
    private string section = "Home";
    private string query = "";
    private Track? CurrentTrack => player.Queue.Current is string path ? tracks.GetValueOrDefault(path) : null;
    private static Visibility Show(bool value) => value ? Visibility.Visible : Visibility.Collapsed;

    public MainWindow(LibraryStore library)
    {
        InitializeComponent();
        ExtendsContentIntoTitleBar = true;
        SetTitleBar(CaptionBar);
        AppWindow.SetIcon(Path.Combine(AppContext.BaseDirectory, "Assets", "Lunora.ico"));
        var display = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Primary);
        double scale = GetDpiForWindow(WinRT.Interop.WindowNative.GetWindowHandle(this)) / 96d;
        int width = Math.Min((int)(1152 * scale), (int)(display.WorkArea.Width * .94));
        int height = Math.Min((int)(800 * scale), (int)(display.WorkArea.Height * .94));
        AppWindow.MoveAndResize(new RectInt32(display.WorkArea.X + (display.WorkArea.Width - width) / 2,
            display.WorkArea.Y + (display.WorkArea.Height - height) / 2, width, height));
        if (AppWindow.Presenter is OverlappedPresenter presenter)
        {
            presenter.PreferredMinimumWidth = Math.Min(width, (int)(490 * scale));
            presenter.PreferredMinimumHeight = Math.Min(height, (int)(470 * scale));
        }

        store = library;
        player = new PlaybackService(DispatcherQueue, path => tracks.GetValueOrDefault(path));
        var state = store.LoadSession();
        player.Restore(state);
        ThemeChoice.SelectedIndex = state.Theme switch { "Light" => 1, "Dark" => 2, _ => 0 };
        RecentTracks.ItemTemplate = Songs.ItemTemplate;
        Dock.Connect(player);
        Dock.ActionRequested += TransportAction;
        Home.ActionRequested += HomeAction;
        player.Changed += UpdateCurrent;
        player.Played += RecordPlay;
        player.Failed += () => Notify("无法播放这首歌曲。请检查文件是否仍可访问，以及系统是否支持该格式。", InfoBarSeverity.Error);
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
        try
        {
            var queue = player.Queue;
            if (ready)
                store.SaveSession(new(queue.Items.ToArray(), queue.Current, player.PositionMs,
                    Root.RequestedTheme.ToString(), player.Volume, queue.Repeat));
        }
        catch (Microsoft.Data.Sqlite.SqliteException) { /* Never discard the previous transaction. */ }
        finally { player.Dispose(); }
    }

    private void TogglePane(TitleBar sender, object args) => Navigation.IsPaneOpen = !Navigation.IsPaneOpen;
    private void LayoutSearch(object sender, SizeChangedEventArgs args)
    {
        bool narrow = args.NewSize.Width < 880;
        if (narrow == (SearchRow.Content != null)) return;
        bool focused = Search.FocusState != FocusState.Unfocused;
        if (narrow)
        {
            CaptionBar.Content = null;
            Search.Width = double.NaN;
            SearchRow.Content = Search;
        }
        else
        {
            SearchRow.Content = null;
            Search.Width = 340;
            CaptionBar.Content = Search;
        }
        SearchRow.Visibility = Show(narrow);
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
        if (history.TryPop(out var previous)) Navigate(previous, false);
    }

    private void NavigateItem(NavigationView sender, NavigationViewItemInvokedEventArgs args)
    {
        if (args.InvokedItemContainer?.Tag is string target) Navigate(target);
    }

    private void Navigate(string target, bool remember = true)
    {
        if (!ready) return;
        if (target != section && remember && section != "Search") history.Push(section);
        section = target;
        if (section != "Search")
        {
            query = "";
            Search.Text = "";
        }
        var item = section switch
        {
            "Library" => LibraryItem, "Favorites" => FavoritesItem, "History" => HistoryItem,
            "Queue" => QueueItem, "Now" => NowItem, "Home" => HomeItem, "Settings" => SettingsItem,
            _ => null
        };
        Navigation.SelectedItem = item;
        CaptionBar.IsBackButtonEnabled = history.Count > 0;
        Heading.Text = item?.Content?.ToString() ?? "搜索结果";
        HomeScroll.Visibility = Show(section == "Home");
        Now.Visibility = Show(section == "Now");
        Settings.Visibility = Show(section == "Settings");
        Collection.Visibility = Show(section is "Library" or "Favorites" or "History" or "Queue" or "Search");
        AddButton.Visibility = Show(section == "Library");
        Sort.Visibility = Show(section is "Library" or "Favorites" or "Search");
        ClearQueue.Visibility = Show(section == "Queue");
        Notice.IsOpen = false;
        Refresh();
        if (section == "Now") UpdateLine(true);
    }

    private void HomeAction(string action)
    {
        switch (action)
        {
            case "Folder": Pick(true); break;
            case "Files": Pick(false); break;
            case "Play": PlayTracks(tracks.Values, Latest ?? tracks.Values.FirstOrDefault()); break;
            default: Navigate(action); break;
        }
    }

    private void SearchChanged(AutoSuggestBox sender, AutoSuggestBoxTextChangedEventArgs e)
    {
        if (!ready || e.Reason != AutoSuggestionBoxTextChangeReason.UserInput) return;
        query = sender.Text.Trim();
        if (query.Length > 0) Navigate("Search");
        else if (section == "Search") Back();
    }

    private void SearchSubmitted(AutoSuggestBox sender, AutoSuggestBoxQuerySubmittedEventArgs e)
    {
        query = e.QueryText.Trim();
        if (query.Length > 0) Navigate("Search");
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
