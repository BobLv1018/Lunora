using Lunora.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;

namespace Lunora.Desktop;

public sealed partial class HomeView : UserControl
{
    private static readonly HttpClient Client = new(new HttpClientHandler
    {
        UseCookies = false, AllowAutoRedirect = false, AutomaticDecompression = System.Net.DecompressionMethods.All
    }) { Timeout = TimeSpan.FromSeconds(12), MaxResponseContentBufferSize = 6 * 1024 * 1024 };

    private readonly MusicCatalog catalog = new(Client);
    private readonly Dictionary<string, (DateTime Time, IReadOnlyList<CatalogItem> Rows)> cache = [];
    private CancellationTokenSource? pending;
    private IReadOnlyList<CatalogItem> songs = [], cards = [];
    private HashSet<string> saved = [];
    private string section = "";
    private int slide, chart, columns;
    private MusicSite site;

#if LUNORA_SMOKE
    internal CatalogItem? FirstPlaylist => cards.FirstOrDefault(i => i.IsPlaylist);
    internal int ResultCount => songs.Count + cards.Count + SongList.Items.Count;
#endif

    internal event Action<string>? Navigate;
    internal event Action<CatalogItem>? Open;
    internal event Action<CatalogItem>? Visit;
    internal event Action<CatalogItem, bool>? Pin;
    internal event Action? RefreshRequested;
    internal int Chart
    {
        get => chart;
        set { chart = value; ChartChoice.SelectedItem = ChartChoice.Items[value]; }
    }

    public HomeView()
    {
        InitializeComponent();
        Chart = 0;
    }

    private static Visibility Show(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;

    internal void Hide()
    {
        pending?.Cancel();
        section = "";
    }

    internal void SetBookmarks(IReadOnlyList<CatalogItem> items)
    {
        saved = items.Select(i => i.Key).ToHashSet();
        if (section == "Bookmarks") ShowSongs(items);
    }

    internal async Task Present(string target, MusicSite service, string query, CatalogItem? list,
        IReadOnlyList<CatalogItem> bookmarks, bool refresh = false)
    {
        Hide();
        using var cancel = new CancellationTokenSource();
        pending = cancel;
        var token = cancel.Token;
        (section, site) = (target, service);
        SetBookmarks(bookmarks);
        var home = section == "Home";
        var collections = section == "Playlists";
        ChartChoice.Visibility = Show(section == "Charts");
        PlaylistHeader.Visibility = Show(section == "Playlist" && list != null);
        if (section == "Playlist" && list != null)
        {
            ListCover.Source = Uri.TryCreate(list.Cover, UriKind.Absolute, out var cover) ? new BitmapImage(cover) : null;
            ListName.Text = list.Title;
            ToolTipService.SetToolTip(ListName, list.Title);
            ListInfo.Text = list.SourceName + "  ·  " + list.Artist;
            ListPin.Tag = list;
            Mark(ListPin, list);
        }
        Genre.Visibility = Show(collections);
        Hero.Visibility = Show(home);
        Scroll.Visibility = Show(home || collections);
        Scroll.ChangeView(null, 0, null, true);
        Empty.Visibility = SongList.Visibility = Visibility.Collapsed;
        PreviewSongs.ItemsSource = SongList.ItemsSource = null;
        songs = cards = [];
        Cards.Children.Clear();
        Cards.Visibility = ShelfHeader.Visibility = SongsHeader.Visibility = Visibility.Collapsed;
        Error.IsOpen = false;
        BusyBar.Visibility = Show(section != "Bookmarks");
        slide = 0;
        UpdateHero();

        try
        {
            if (section == "Bookmarks") { ShowSongs(bookmarks); return; }
            string category = Genre.SelectedItem as string ?? "全部";
            if (home)
            {
                var hot = Fetch($"{service}:0", () => catalog.ChartAsync(service, 0, token));
                var covers = service == MusicSite.NetEase
                    ? Fetch("lists:全部", () => catalog.PlaylistsAsync("全部", token))
                    : Fetch("QQ:1", () => catalog.ChartAsync(service, 1, token));
                await Task.WhenAll(hot, covers);
                if (token.IsCancellationRequested) return;
                songs = hot.Result;
                cards = covers.Result;
                UpdateHero();
                PreviewSongs.ItemsSource = Ranked(songs.Take(8));
                SongsHeader.Visibility = Show(songs.Count > 0);
                ShelfHeader.Visibility = Show(cards.Count > 0);
                ShelfTitle.Text = site == MusicSite.NetEase ? "精选歌单" : "新歌首发";
                DisplayCards();
            }
            else if (collections)
            {
                var result = await Fetch("lists:" + category, () => catalog.PlaylistsAsync(category, token));
                if (token.IsCancellationRequested) return;
                cards = result;
                DisplayCards();
            }
            else
            {
                var result = target switch
                {
                    "Playlist" when list != null => await Fetch(list.Key, () => catalog.PlaylistAsync(list.Id, token)),
                    "OnlineSearch" => await Fetch("query", () => catalog.SearchAsync(service, query, token)),
                    _ => await Fetch($"{service}:{chart}", () => catalog.ChartAsync(service, chart, token))
                };
                if (token.IsCancellationRequested) return;
                if (section == "Playlist" && list != null)
                    ListInfo.Text = $"{list.SourceName}  ·  共 {list.Artist}  ·  公开预览 {result.Count} 首";
                ShowSongs(result);
            }
        }
        finally
        {
            if (pending == cancel)
            {
                pending = null;
                BusyBar.Visibility = Visibility.Collapsed;
            }
        }

        async Task<IReadOnlyList<CatalogItem>> Fetch(string key, Func<Task<IReadOnlyList<CatalogItem>>> request)
        {
            var cached = cache.GetValueOrDefault(key);
            if (!refresh && DateTime.UtcNow - cached.Time < TimeSpan.FromMinutes(15)) return cached.Rows;
            try
            {
                var rows = await request();
                if (!token.IsCancellationRequested && key != "query")
                {
                    if (cache.Count > 32) cache.Remove(cache.MinBy(x => x.Value.Time).Key);
                    cache[key] = (DateTime.UtcNow, rows);
                }
                return rows;
            }
            catch (Exception ex) when (ex is HttpRequestException or InvalidDataException or
                System.Text.Json.JsonException or OperationCanceledException or IOException)
            {
                if (!token.IsCancellationRequested)
                {
                    Error.Message = cached.Rows != null ? "更新失败，正在显示上次加载的内容。" :
                        "暂时无法获取在线内容，请检查网络或稍后重试。";
                    Error.IsOpen = true;
                }
                return cached.Rows ?? Array.Empty<CatalogItem>();
            }
        }
    }

    private static CatalogItem[] Ranked(IEnumerable<CatalogItem> items) =>
        items.Select((song, index) => song with { Rank = index + 1 }).ToArray();

    private void ShowSongs(IReadOnlyList<CatalogItem> items)
    {
        SongList.Visibility = Show(items.Count > 0);
        SongList.ItemsSource = Ranked(items);
        Empty.Visibility = Show(items.Count == 0 && !Error.IsOpen);
        EmptyText.Text = section == "Bookmarks" ? "点击星标，把在线歌曲或歌单收藏到这台电脑。" :
            "没有找到相关歌曲，请换个关键词。";
    }

    private void UpdateHero()
    {
        if (section != "Home") return;
        bool netease = site == MusicSite.NetEase;
        Backdrop.Source = new BitmapImage(new Uri(netease ? "ms-appx:///Assets/Vocal.png" : "ms-appx:///Assets/Guitar.png"));
        CatalogItem? item = songs.ElementAtOrDefault(slide);
        Kicker.Text = item == null ? site.Name() : $"{site.Name()}  ·  热歌榜   {slide + 1:00}";
        Lead.Text = item?.Title ?? "发现音乐";
        Credit.Text = item?.Artist ?? "热门歌曲与精选榜单";
        ToolTipService.SetToolTip(Lead, Lead.Text);
        ListenLabel.Text = item != null ? "去收听" : "查看榜单";
        HeroPin.Visibility = Show(item != null);
        HeroPin.Tag = item;
        if (item != null) Mark(HeroPin, item);
        SlideButtons.Visibility = Show(songs.Count > 1);
    }

    private void ArrangeCards(object sender, SizeChangedEventArgs e)
    {
        double width = e.NewSize.Width;
        Hero.Height = Math.Clamp(width * .29, 205, 320);
        HeroContent.MaxWidth = Math.Max(165, width * .54);
        HeroContent.Margin = new Thickness(width < 550 ? 18 : 32, 10, 0, 10);
        Lead.FontSize = width < 550 ? 25 : 34;
        int count = Math.Clamp((int)((width + 8) / 158), 2, 7);
        if (count != columns) { columns = count; DisplayCards(); }
    }

    private void DisplayCards()
    {
        if (columns < 1 || section is not ("Home" or "Playlists")) return;
        Cards.Children.Clear();
        Cards.RowDefinitions.Clear();
        Cards.ColumnDefinitions.Clear();
        Cards.Visibility = Show(cards.Count > 0);
        for (int i = 0; i < columns; i++) Cards.ColumnDefinitions.Add(new ColumnDefinition());
        int n = 0;
        foreach (var item in cards.Take(section == "Home" ? columns : cards.Count))
        {
            if (n % columns == 0) Cards.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            var picture = new Image { Stretch = Stretch.UniformToFill };
            if (Uri.TryCreate(item.Cover, UriKind.Absolute, out var uri)) picture.Source = new BitmapImage(uri);
            var tile = new Grid
            {
                CornerRadius = new(8), Height = 130,
                Background = (Brush)Application.Current.Resources["ControlFillColorSecondaryBrush"],
                Children =
                {
                    new Image { Source = new BitmapImage(new Uri("ms-appx:///Assets/Moon.png")), Stretch = Stretch.UniformToFill },
                    picture
                }
            };
            tile.SizeChanged += (_, e) => { if (e.NewSize.Width > 1) tile.Height = e.NewSize.Width; };
            var title = new TextBlock { Text = item.Title, FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
                MaxLines = 2, TextWrapping = TextWrapping.Wrap, TextTrimming = TextTrimming.CharacterEllipsis };
            var layout = new StackPanel { Spacing = 7, Children = { tile, title } };
            if (!item.IsPlaylist)
                layout.Children.Add(new TextBlock { Text = item.Artist, Style = (Style)Application.Current.Resources["Caption"] });
            var button = new Button
            {
                HorizontalContentAlignment = HorizontalAlignment.Stretch, HorizontalAlignment = HorizontalAlignment.Stretch,
                VerticalAlignment = VerticalAlignment.Top, Style = (Style)Application.Current.Resources["SubtleButtonStyle"],
                Content = layout, Padding = new Thickness(0), BorderThickness = new Thickness(0)
            };
            button.Click += (_, _) => Open?.Invoke(item);
            AutomationProperties.SetName(button, item.Title);
            ToolTipService.SetToolTip(button, item.Title + " · " + item.Artist);
            Grid.SetColumn(button, n % columns);
            Grid.SetRow(button, n++ / columns);
            Cards.Children.Add(button);
        }
    }

    private void Mark(Button button, CatalogItem item)
    {
        bool selected = saved.Contains(item.Key);
        ((FontIcon)button.Content).Glyph = selected ? "\uE735" : "\uE734";
        string text = selected ? "取消本机收藏" : "收藏到本机";
        ToolTipService.SetToolTip(button, text);
        AutomationProperties.SetName(button, text);
    }

    private void BookmarkLoaded(FrameworkElement sender, DataContextChangedEventArgs args)
    {
        if (args.NewValue is CatalogItem item && sender is Button { Content: FontIcon } button) Mark(button, item);
    }

    private void BookmarkClick(object sender, RoutedEventArgs e)
    {
        var button = (Button)sender;
        if ((button.Tag ?? button.DataContext) is not CatalogItem item) return;
        Pin?.Invoke(item, !saved.Contains(item.Key));
        Mark(button, item);
        if (section == "Home")
        {
            UpdateHero();
            PreviewSongs.ItemsSource = Ranked(songs.Take(8));
        }
    }

    private void PreviousSlide(object sender, RoutedEventArgs e) => Shift(-1);
    private void NextSlide(object sender, RoutedEventArgs e) => Shift(1);
    private void Shift(int delta)
    {
        int n = Math.Min(10, songs.Count);
        if (n == 0) return;
        slide = (slide + delta + n) % n;
        UpdateHero();
    }

    private void ListenClick(object sender, RoutedEventArgs e)
    {
        if (songs.ElementAtOrDefault(slide) is { } item) Open?.Invoke(item);
        else AllSongs(sender, e);
    }

    private void VisitPlaylist(object sender, RoutedEventArgs e)
    {
        if (ListPin.Tag is CatalogItem list) Visit?.Invoke(list);
    }

    private void Retry(object sender, RoutedEventArgs e) => RefreshRequested?.Invoke();
    private void SongClick(object sender, ItemClickEventArgs e) => Open?.Invoke((CatalogItem)e.ClickedItem);
    private void OpenSong(object sender, RoutedEventArgs e) => Open?.Invoke((CatalogItem)((Button)sender).DataContext);
    private void AllSongs(object sender, RoutedEventArgs e) { Chart = 0; Navigate?.Invoke("Charts"); }
    private void AllCards(object sender, RoutedEventArgs e)
    {
        if (site == MusicSite.NetEase) Navigate?.Invoke("Playlists");
        else { Chart = 1; Navigate?.Invoke("Charts"); }
    }

    private void GenreChanged(object sender, SelectionChangedEventArgs e)
    {
        if (section == "Playlists") Navigate?.Invoke(section);
    }

    private void ChartChanged(SelectorBar sender, SelectorBarSelectionChangedEventArgs e)
    {
        if (sender.SelectedItem == null) return;
        chart = sender.Items.IndexOf(sender.SelectedItem);
        if (section == "Charts") Navigate?.Invoke(section);
    }
}
