using Lunora.Core;
using Lunora.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Imaging;

namespace Lunora.Desktop;

public sealed partial class MainWindow
{
    private Track[] visible = [];
    private Track? Latest => tracks.Values.Where(t => t.LastPlayed > 0).MaxBy(t => t.LastPlayed);

    private void Refresh()
    {
        if (!ready || closed) return;
        if (section == "Home")
        {
            var latest = Latest;
            Home.Update(tracks.Count, tracks.Values.Count(t => t.Favorite), player.Queue.Items.Count, latest);
            HistoryHeader.Visibility = Show(tracks.Count > 0);
            HomeListTitle.Text = latest == null ? "最近添加" : "最近播放";
            RecentTracks.ItemsSource = (latest == null ? tracks.Values.AsEnumerable() :
                tracks.Values.Where(t => t.LastPlayed > 0).OrderByDescending(t => t.LastPlayed)).Take(6).ToList();
            return;
        }
        if (Collection.Visibility != Visibility.Visible) return;
        IEnumerable<Track> rows = section switch
        {
            "Favorites" => tracks.Values.Where(t => t.Favorite),
            "History" => tracks.Values.Where(t => t.LastPlayed > 0).OrderByDescending(t => t.LastPlayed),
            "Queue" => player.Queue.Items.Where(tracks.ContainsKey).Select(p => tracks[p]),
            "Search" => tracks.Values.Where(t => t.Matches(query)),
            _ => tracks.Values
        };
        if (Sort.Visibility == Visibility.Visible)
            rows = Sort.SelectedIndex switch
            {
                1 => rows.OrderBy(t => t.Title),
                2 => rows.OrderBy(t => t.Artist).ThenBy(t => t.Title),
                3 => rows.OrderBy(t => t.Album).ThenBy(t => t.Title),
                _ => rows
            };
        visible = rows.ToArray();
        Songs.SelectionMode = section == "Queue" ? ListViewSelectionMode.Single : ListViewSelectionMode.None;
        Songs.ItemsSource = visible;
        if (section == "Queue" && CurrentTrack is { } current)
        {
            Songs.SelectedItem = current;
            Songs.ScrollIntoView(current);
        }
        Count.Text = $"{visible.Length} 首歌曲";
        Empty.Visibility = Show(visible.Length == 0);
        PlayAllButton.IsEnabled = ClearQueue.IsEnabled = visible.Length > 0;
        if (visible.Length != 0) return;
        (EmptyIcon.Glyph, EmptyTitle.Text, EmptyHint.Text) = section switch
        {
            "Favorites" => ("\uEB51", "还没有喜欢的歌曲", "点击歌曲旁的心形按钮，就能在这里找到它。"),
            "History" => ("\uE81C", "还没有播放记录", "播放过的本地音乐会显示在这里。"),
            "Queue" => ("\uE90B", "播放队列为空", "在音乐库中选择歌曲，或从更多选项添加到队列。"),
            "Search" => ("\uE721", "没有匹配的音乐", "换个关键词试试，或添加更多本地音乐。"),
            _ => ("\uE8D6", "音乐库为空", "选择音乐文件夹，或将歌曲拖到窗口中。")
        };
        EmptyAction.Content = section == "Library" ? "添加文件夹" : "浏览音乐库";
    }

    private void ViewAll(object sender, RoutedEventArgs e) => Navigate(Latest == null ? "Library" : "History");
    private void ChangeSort(object sender, SelectionChangedEventArgs e) => Refresh();

    private void EmptyClick(object sender, RoutedEventArgs e)
    {
        if (section == "Library") Pick(true);
        else Navigate("Library");
    }

    private async void RowCoverChanged(FrameworkElement sender, DataContextChangedEventArgs args)
    {
        var image = (Image)sender;
        image.Source = null;
        if (args.NewValue is not Track track) return;
        var cover = await ReadCoverAsync(track, 96);
        if (!closed && ReferenceEquals(image.DataContext, track)) image.Source = cover;
    }

    private static async Task<BitmapImage?> ReadCoverAsync(Track track, uint size)
    {
        using var stream = await LocalMusic.CoverAsync(track.Path, size);
        if (stream == null) return null;
        try
        {
            var bitmap = new BitmapImage { DecodePixelWidth = (int)size };
            await bitmap.SetSourceAsync(stream);
            return bitmap;
        }
        catch (Exception) { return null; }
    }

    private void FavoriteRow(object sender, RoutedEventArgs e) => ToggleFavorite((Track)((Button)sender).DataContext);

    private void ToggleFavorite(Track? track)
    {
        if (track == null || !tracks.TryGetValue(track.Path, out var current)) return;
        if (!Write(() => store.Favorite(current.Path, !current.Favorite))) return;
        tracks[current.Path] = current with { Favorite = !current.Favorite };
        Dock.Update(CurrentTrack, Artwork.Source);
        Refresh();
    }

    private bool Write(Action change)
    {
        try { change(); return true; }
        catch (Microsoft.Data.Sqlite.SqliteException)
        {
            Notify("无法写入本机音乐库。请检查存储空间和文件权限。", InfoBarSeverity.Error);
            return false;
        }
    }

    private void MoreRow(object sender, RoutedEventArgs e)
    {
        var button = (Button)sender;
        var track = (Track)button.DataContext;
        var menu = new MenuFlyout();
        var play = new MenuFlyoutItem { Text = "播放", Icon = new SymbolIcon(Symbol.Play) };
        play.Click += (_, _) => PlayTracks(section == "Home" ? tracks.Values : visible, track);
        menu.Items.Add(play);
        var action = new MenuFlyoutItem { Text = section == "Queue" ? "从队列移除" : "添加到播放队列",
            Icon = new SymbolIcon(section == "Queue" ? Symbol.Remove : Symbol.Add) };
        action.Click += (_, _) =>
        {
            if (section == "Queue") RemoveFromQueue(track.Path);
            else
            {
                bool first = player.Queue.Current == null;
                bool added = player.Queue.Append(track.Path);
                if (first) UpdateCurrent();
                else Refresh();
                Notify(added ? "已添加到播放队列。" : "歌曲已在队列中。");
            }
        };
        menu.Items.Add(action);
        if (section != "Queue")
        {
            var remove = new MenuFlyoutItem { Text = "从音乐库移除", Icon = new SymbolIcon(Symbol.Delete) };
            remove.Click += async (_, _) =>
            {
                if (!await Confirm("从音乐库移除？", $"将移除《{track.Title}》的本机索引、收藏和播放记录。磁盘上的文件会保留。", "移除")) return;
                if (!Write(() => store.Remove(track.Path))) return;
                tracks.Remove(track.Path);
                RemoveFromQueue(track.Path);
            };
            menu.Items.Add(remove);
        }
        menu.ShowAt(button);
    }

    private async Task<bool> Confirm(string title, string message, string confirm)
    {
        var dialog = new ContentDialog
        {
            XamlRoot = Root.XamlRoot, RequestedTheme = Root.ActualTheme,
            Title = title, Content = message, PrimaryButtonText = confirm, CloseButtonText = "取消",
            DefaultButton = ContentDialogButton.Close
        };
        return await dialog.ShowAsync() == ContentDialogResult.Primary;
    }

    private void RemoveFromQueue(string path)
    {
        bool selected = player.Queue.Current == path;
        if (selected) player.Stop();
        player.Queue.Remove(path);
        if (selected) UpdateCurrent();
        else Refresh();
    }

    private async void ClearQueueClick(object sender, RoutedEventArgs e)
    {
        if (!await Confirm("清空播放队列？", "播放将停止。音乐库和收藏会保留。", "清空")) return;
        player.Stop();
        player.Queue.Replace(Array.Empty<string>());
        UpdateCurrent();
    }
}
