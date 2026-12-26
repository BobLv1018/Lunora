using Lunora.Core;
using Lunora.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Lunora.Desktop;

public sealed partial class MainWindow
{
    private int revision;
    private IReadOnlyList<LyricLine> lyrics = [];

    private void TransportAction(string action)
    {
        switch (action)
        {
            case "Play": player.Toggle(); break;
            case "Previous": player.Move(false); break;
            case "Next": player.Move(true); break;
            case "Favorite": ToggleFavorite(CurrentTrack); break;
            case "Shuffle": player.Queue.ToggleShuffle(); Refresh(); break;
            case "Repeat": player.Queue.Repeat = (RepeatMode)(((int)player.Queue.Repeat + 1) % 3); break;
            case "Queue": ShowQueuePeek(QueuePeek.Visibility != Visibility.Visible); break;
            case "Library": Navigate("Library"); break;
            case "Now":
                if (section == action) Back();
                else Navigate(action);
                break;
        }
        Dock.Update(CurrentTrack, Artwork.Source);
    }

    private void ShowQueuePeek(bool show)
    {
        QueuePeek.Visibility = Show(show);
        if (!show) return;
        SyncPeek();
        CloseQueue.Focus(FocusState.Programmatic);
    }

    private void SyncPeek()
    {
        if (QueuePeek.Visibility != Visibility.Visible) return;
        var rows = player.Queue.Items.Select(Lookup).OfType<Track>().ToArray();
        PeekTracks.ItemsSource = rows;
        PeekTracks.SelectedItem = CurrentTrack;
        if (CurrentTrack != null) PeekTracks.ScrollIntoView(CurrentTrack);
        NoQueue.Visibility = Show(rows.Length == 0);
        PeekTracks.Visibility = Show(rows.Length > 0);
        QueueTotal.Text = $"{rows.Length} 首";
        OpenFullQueue.Content = rows.Length == 0 ? "浏览本地音乐" : "查看完整队列";
    }

    private void EscapePressed(Microsoft.UI.Xaml.Input.KeyboardAccelerator sender, Microsoft.UI.Xaml.Input.KeyboardAcceleratorInvokedEventArgs e)
    {
        if (QueuePeek.Visibility != Visibility.Visible) return;
        ShowQueuePeek(false);
        e.Handled = true;
    }

    private void DismissQueue(object sender, RoutedEventArgs e) => ShowQueuePeek(false);

    private void BrowseQueue(object sender, RoutedEventArgs e) =>
        Navigate(player.Queue.Items.Count > 0 ? "Queue" : "Library");

    private void ChooseFromQueue(object sender, ItemClickEventArgs e)
    {
        if (player.Queue.Select(((Track)e.ClickedItem).Path)) player.Load();
    }

    private void PlayRow(object sender, ItemClickEventArgs e)
    {
        var track = (Track)e.ClickedItem;
        PlayTracks(visible, track);
    }

    private void PlayAll(object sender, RoutedEventArgs e) => PlayTracks(visible, visible.FirstOrDefault());

    private void PlayTracks(IEnumerable<Track> list, Track? chosen)
    {
        if (chosen == null) return;
        CloseSite();
        if (section == "Queue") player.Queue.Select(chosen.Path);
        else player.Queue.Replace(list.Select(t => t.Path), chosen.Path);
        player.Load();
    }

    private void RecordPlay(string path)
    {
        long timestamp = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        if (remote.TryGetValue(path, out var item))
        {
            remote[path] = item with { LastPlayed = timestamp };
            if (section == "Server" && ServerFilter.SelectedIndex == 2) Refresh();
            return;
        }
        if (!tracks.TryGetValue(path, out var track)) return;
        if (!Write(() => store.RecordPlay(path, timestamp))) return;
        tracks[path] = track with { LastPlayed = timestamp };
        if (section is "Home" or "History") Refresh();
    }

    private async void UpdateCurrent()
    {
        int version = ++revision;
        Track? track = CurrentTrack;
        Artwork.Source = null;
        AlbumGlow.Color = Windows.UI.Color.FromArgb(91, 101, 74, 193);
        Dock.SetTint(Microsoft.UI.Colors.Transparent);
        NowTitle.Text = track?.Title ?? "未在播放";
        NowDetails.Text = track?.Details ?? "";
        Dock.Update(track, null);
        lyrics = [];
        Lines.ItemsSource = null;
        Lines.Visibility = Visibility.Collapsed;
        Follow.Visibility = Visibility.Collapsed;
        NowLibrary.Visibility = Show(track == null);
        NoLyrics.Visibility = Visibility.Visible;
        LyricsHint.Text = track == null ? "从音乐库选择一首歌曲" : "正在读取歌词…";
        Refresh();
        if (track == null) return;

        var text = track.Remote ? Task.FromResult<IReadOnlyList<LyricLine>>(Array.Empty<LyricLine>()) : Task.Run(() => LocalMusic.LyricsAsync(track.Path));
        var image = ReadCoverAsync(track, 640, color =>
        {
            if (version != revision || closed) return;
            Dock.SetTint(Windows.UI.Color.FromArgb(255, color.R, color.G, color.B));
            AlbumGlow.Color = Windows.UI.Color.FromArgb(180, color.R, color.G, color.B);
        });
        await Task.WhenAll(text, image);
        if (version != revision || closed) return;
        Artwork.Source = image.Result;
        Dock.Update(CurrentTrack, Artwork.Source);
        lyrics = text.Result;
        Lines.ItemsSource = lyrics;
        Lines.Visibility = Show(lyrics.Count > 0);
        NoLyrics.Visibility = Show(lyrics.Count == 0);
        LyricsHint.Text = track.Remote ? "此服务器歌曲暂无本地歌词。" : "未找到歌词。可在歌曲旁放置同名 .lrc 文件。";
        Follow.Visibility = Show(lyrics.Count > 0 && lyrics[0].StartMs >= 0);
        UpdateLine(true);
    }

    private void LyricClick(object sender, ItemClickEventArgs e)
    {
        var line = (LyricLine)e.ClickedItem;
        if (line.StartMs >= 0) player.PositionMs = line.StartMs;
    }

    private void ToggleFollow(object sender, RoutedEventArgs e) => UpdateLine(true);

    private void UpdateLine(bool force = false)
    {
        if (section != "Now" || lyrics.Count == 0) return;
        int current = Lyrics.At(lyrics, player.PositionMs);
        if (!force && current == Lines.SelectedIndex) return;
        Lines.SelectedIndex = current;
        if (current >= 0 && Follow.IsChecked == true) Lines.ScrollIntoView(lyrics[current]);
    }
}
