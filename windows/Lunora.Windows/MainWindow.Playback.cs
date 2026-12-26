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
            case "Queue" or "Now":
                if (section == action) Back();
                else Navigate(action);
                break;
        }
        Dock.Update(CurrentTrack, Artwork.Source);
    }

    private void PlayRow(object sender, ItemClickEventArgs e)
    {
        var track = (Track)e.ClickedItem;
        if (ReferenceEquals(sender, RecentTracks))
            PlayTracks((IEnumerable<Track>)RecentTracks.ItemsSource, track);
        else PlayTracks(visible, track);
    }

    private void PlayAll(object sender, RoutedEventArgs e) => PlayTracks(visible, visible.FirstOrDefault());

    private void PlayTracks(IEnumerable<Track> list, Track? chosen)
    {
        if (chosen == null) return;
        if (section == "Queue") player.Queue.Select(chosen.Path);
        else player.Queue.Replace(list.Select(t => t.Path), chosen.Path);
        player.Load();
    }

    private void RecordPlay(string path)
    {
        if (!tracks.TryGetValue(path, out var track)) return;
        long timestamp = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        if (!Write(() => store.RecordPlay(path, timestamp))) return;
        tracks[path] = track with { LastPlayed = timestamp };
        if (section is "Home" or "History") Refresh();
    }

    private async void UpdateCurrent()
    {
        int version = ++revision;
        Track? track = CurrentTrack;
        Artwork.Source = null;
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

        var text = Task.Run(() => LocalMusic.LyricsAsync(track.Path));
        var image = ReadCoverAsync(track, 640);
        await Task.WhenAll(text, image);
        if (version != revision || closed) return;
        Artwork.Source = image.Result;
        Dock.Update(CurrentTrack, Artwork.Source);
        lyrics = text.Result;
        Lines.ItemsSource = lyrics;
        Lines.Visibility = Show(lyrics.Count > 0);
        NoLyrics.Visibility = Show(lyrics.Count == 0);
        LyricsHint.Text = "未找到歌词。可在歌曲旁放置同名 .lrc 文件。";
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
