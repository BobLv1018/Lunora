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
    private const int Slides = 5;
    private int slide, chart, columns, firstCard;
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
        set
        {
            chart = value;
            Grid[] surfaces = [Panel0, Panel1, Panel2, Panel3];
            TextBlock[] names = [Name0, Name1, Name2, Name3];
            Border[] lines = [Underline0, Underline1, Underline2, Underline3];
            for (int i = 0; i < names.Length; i++)
            {
                surfaces[i].Opacity = i == chart ? 1 : .13;
                lines[i].Visibility = Show(i == chart);
                if (i == chart) names[i].Foreground = new SolidColorBrush(Microsoft.UI.Colors.White);
                else names[i].ClearValue(ForegroundProperty);
                AutomationProperties.SetItemStatus((Button)ChartChoice.Children[i], i == chart ? "已选中" : "");
            }
        }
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
        Features.Visibility = Show(home);
        SpotTracks.Children.Clear();
        firstCard = 0;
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
                Backdrop.Source = new BitmapImage(new Uri(service == MusicSite.NetEase ? "ms-appx:///Assets/Vocal.png" : "ms-appx:///Assets/Guitar.png"));
                int quickChart = service == MusicSite.NetEase ? 1 : 2;
                var highlights = Fetch($"{service}:{quickChart}", () => catalog.ChartAsync(service, quickChart, token));
                var hot = Fetch($"{service}:0", () => catalog.ChartAsync(service, 0, token));
                var covers = service == MusicSite.NetEase
                    ? Fetch("lists:全部", () => catalog.PlaylistsAsync("全部", token))
                    : Fetch("QQ:1", () => catalog.ChartAsync(service, 1, token));
                await Task.WhenAll(hot, covers);
                if (token.IsCancellationRequested) return;
                songs = hot.Result;
                cards = covers.Result;
                ShowSpotlight([]);

                UpdateHero();
                PreviewSongs.ItemsSource = Ranked(songs.Take(8));
                SongsHeader.Visibility = Show(songs.Count > 0);
                ShelfHeader.Visibility = Show(cards.Count > 0);
                ShelfTitle.Text = site == MusicSite.NetEase ? "精选歌单" : "新歌首发";
                DisplayCards();
                var featured = await highlights;
                if (!token.IsCancellationRequested) ShowSpotlight(featured);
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
        CatalogItem? item = songs.ElementAtOrDefault(slide);
        Kicker.Text = item == null ? site.Name() : $"今日热播   /   {slide + 1:00}";
        Lead.Text = item?.Title ?? "发现音乐";
        Credit.Text = item?.Artist ?? "热门歌曲与精选榜单";
        ToolTipService.SetToolTip(Lead, Lead.Text);
        LeadCover.Source = Uri.TryCreate(item?.Cover, UriKind.Absolute, out var cover) ? new BitmapImage(cover) : null;
        var color = site == MusicSite.NetEase ? Windows.UI.Color.FromArgb(255, 96, 57, 129) : Windows.UI.Color.FromArgb(255, 17, 96, 107);
        MiddleGlow.Color = color;
        EdgeGlow.Color = site == MusicSite.NetEase ? Windows.UI.Color.FromArgb(255, 230, 130, 149) : Windows.UI.Color.FromArgb(255, 147, 192, 133);
        ListenLabel.Text = item != null ? "去收听" : "查看榜单";
        HeroPin.Visibility = Show(item != null);
        HeroPin.Tag = item;
        if (item != null) Mark(HeroPin, item);
        SlideButtons.Visibility = Show(songs.Count > 1);
        Dots.Children.Clear();
        for (int i = 0; i < Math.Min(songs.Count, Slides); i++)
            Dots.Children.Add(new Border { Background = new SolidColorBrush(Microsoft.UI.Colors.White),
                Opacity = i == slide ? 1 : .46, Width = i == slide ? 16 : 5, Height = 5, CornerRadius = new(3) });
    }

    private void ArrangeCards(object sender, SizeChangedEventArgs e)
    {
        ArrangeFeature(e.NewSize.Width);
    }

    private void ArrangeFeature(double width)
    {
        if (width <= 0) return;
        bool split = width >= 756;
        Spotlight.Visibility = Show(split && SpotTracks.Children.Count > 0);
        Spotlight.Width = Math.Clamp(width * .35, 274, 400);
        double feature = Spotlight.Visibility == Visibility.Visible ? width - Spotlight.Width - Features.ColumnSpacing : width;
        Features.Height = Hero.Height = Math.Clamp(192 + (width - 450) * .098, 204, 276);
        double sleeve = Math.Min(Hero.Height * 1.06, feature * .47);
        Sleeve.Width = sleeve;
        Sleeve.Margin = new Thickness(0, 0, feature < 470 ? 10 : 17, 24);
        HeroContent.MaxWidth = Math.Max(158, feature - sleeve - 55);
        HeroContent.Margin = new Thickness(feature < 490 ? 18 : 26, 8, 0, 8);
        Lead.FontSize = feature < 490 ? 25 : 33;
        Dots.Visibility = Show(feature > 407);
        int count = Math.Clamp((int)((width + 16) / 154), 2, 8);
        if (count != columns) { columns = count; firstCard = 0; DisplayCards(); }
    }

    private void ShowSpotlight(IReadOnlyList<CatalogItem> tracks)
    {
        SpotTracks.Children.Clear();
        SpotTitle.Text = site == MusicSite.NetEase ? "新歌速递" : "飙升榜";
        SpotGlyph.Glyph = site == MusicSite.NetEase ? "\uE8D6" : "\uE8E5";
        foreach (var track in tracks.Take(3))
        {
            var button = (Button)((DataTemplate)Resources["SpotTrack"]).LoadContent();
            button.DataContext = track;
            Grid.SetRow(button, SpotTracks.Children.Count);
            SpotTracks.Children.Add(button);
        }
        ArrangeFeature(ActualWidth);
    }

    private void OpenSpotlight(object sender, RoutedEventArgs e)
    {
        Chart = site == MusicSite.NetEase ? 1 : 2;
        Navigate?.Invoke("Charts");
    }

    private void PreviousCards(object sender, RoutedEventArgs e) => PageCards(-1);
    private void NextCardsClick(object sender, RoutedEventArgs e) => PageCards(1);
    private void PageCards(int delta)
    {
        firstCard = Math.Clamp(firstCard + columns * delta, 0, Math.Max(0, cards.Count - columns));
        DisplayCards();
    }

    private void DisplayCards()
    {
        if (columns < 1 || section is not ("Home" or "Playlists")) return;
        Cards.Children.Clear();
        Cards.RowDefinitions.Clear();
        Cards.ColumnDefinitions.Clear();
        Cards.Visibility = Show(cards.Count > 0);
        PrevCards.IsEnabled = firstCard > 0;
        NextCards.IsEnabled = firstCard + columns < cards.Count;
        for (int i = 0; i < columns; i++) Cards.ColumnDefinitions.Add(new ColumnDefinition());
        int n = 0;
        foreach (var item in cards.Skip(firstCard).Take(section == "Home" ? columns : cards.Count))
        {
            if (n % columns == 0) Cards.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            var button = (Button)((DataTemplate)Resources["AlbumTile"]).LoadContent();
            button.DataContext = item;
            var picture = (Grid)button.FindName("Jacket");
            picture.SizeChanged += (_, e) =>
            {
                if (e.NewSize.Width > 1 && Math.Abs(e.NewSize.Height - e.NewSize.Width) > .5) picture.Height = e.NewSize.Width;
            };
            ((TextBlock)button.FindName("Stamp")).Text = item.IsPlaylist ? item.Artist : item.Duration;
            ((TextBlock)button.FindName("Byline")).Visibility = Show(!item.IsPlaylist);
            if (item.IsPlaylist) ((FontIcon)button.FindName("CueIcon")).Glyph = "\uE76C";
            var cue = (Grid)button.FindName("Cue");
            button.PointerEntered += (_, _) => cue.Opacity = 1;
            button.PointerExited += (_, _) => cue.Opacity = 0;
            button.GotFocus += (_, _) => cue.Opacity = 1;
            button.LostFocus += (_, _) => cue.Opacity = 0;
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
        int n = Math.Min(Slides, songs.Count);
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

    private void ChartClicked(object sender, RoutedEventArgs e)
    {
        Chart = int.Parse((string)((Button)sender).Tag);
        Navigate?.Invoke("Charts");
    }

    private void RankChanged(FrameworkElement sender, DataContextChangedEventArgs args)
    {
        if (sender is not Grid frame || args.NewValue is not CatalogItem item || frame.Children.Count == 0) return;
        var number = (TextBlock)frame.Children[0];
        if ((section is "Charts" or "Home") && item.Rank is >= 1 and <= 3)
        {
            var color = item.Rank switch
            {
                1 => Windows.UI.Color.FromArgb(255, 201, 43, 83),
                2 => Windows.UI.Color.FromArgb(255, 174, 83, 14),
                _ => Windows.UI.Color.FromArgb(255, 140, 83, 108)
            };
            frame.Background = new SolidColorBrush(color);
            number.Foreground = new SolidColorBrush(Microsoft.UI.Colors.White);
        }
        else { frame.Background = null; number.ClearValue(ForegroundProperty); }
    }

    private void ArrangeSong(object sender, SizeChangedEventArgs e) => FormatSong((Grid)sender);
    private void SongDataChanged(FrameworkElement sender, DataContextChangedEventArgs args) => FormatSong((Grid)sender);

    private static void FormatSong(Grid row)
    {
        if (row.DataContext is not CatalogItem item || row.FindName("AlbumName") is not TextBlock album ||
            row.FindName("Subtitle") is not TextBlock subtitle) return;
        bool wide = row.ActualWidth >= 674;
        album.Visibility = Show(wide);
        subtitle.Text = wide && !item.IsPlaylist ? item.Artist : item.Description;
    }
}
