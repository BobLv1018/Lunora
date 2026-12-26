using Lunora.Core;
using Lunora.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Media;

namespace Lunora.Desktop;

public sealed partial class PlayerBar : UserControl
{
    private PlaybackService? transport;
    private bool updating;
    private double beforeMute = 1;
    private bool? lastPlaying;
    private bool empty;
    private long length;

    public event Action<string>? ActionRequested;

    public PlayerBar() => InitializeComponent();

    internal void Connect(PlaybackService service)
    {
        transport = service;
        SetVolume(service.Volume);
    }

    internal void Update(Track? current, ImageSource? cover)
    {
        if (transport == null) return;
        empty = current == null;
        EmptyCover.Visibility = empty ? Visibility.Visible : Visibility.Collapsed;
        Details.Tag = empty ? "Library" : "Now";
        Label(Details, empty ? "从音乐库选择歌曲" : "正在播放");
        Favorite.IsEnabled = Expand.IsEnabled = CompactOptions.IsEnabled = !empty;
        foreach (var control in Controls.Children.OfType<Button>()) control.IsEnabled = !empty || control == Play;
        lastPlaying = null;
        TrackName.Text = current?.Title ?? "未在播放";
        ArtistName.Text = current?.Artist ?? "从音乐库选择歌曲";
        Cover.Source = cover;
        FavoriteIcon.Glyph = current?.Heart ?? "\uEB51";
        Label(Favorite, CompactFavorite.Text = current?.FavoriteAction ?? "喜欢");
        Highlight(Favorite, current?.Favorite == true);
        length = current?.DurationMs ?? 0;
        RefreshMode();
        Tick();
    }

    public void Tick()
    {
        if (transport == null) return;
        bool playing = transport.Playing;
        if (playing != lastPlaying)
        {
            lastPlaying = playing;
            PlayIcon.Visibility = playing ? Visibility.Visible : Visibility.Collapsed;
            PlayShape.Visibility = playing ? Visibility.Collapsed : Visibility.Visible;
            Label(Play, empty ? "从音乐库选择歌曲" : playing ? "暂停" : "播放");
        }
        long duration = transport.DurationMs > 0 ? transport.DurationMs : length;
        long position = transport.PositionMs;
        updating = true;
        Seek.IsEnabled = duration > 0;
        Seek.Maximum = Math.Max(1, duration);
        if (Seek.PointerCaptures is not { Count: > 0 })
            Seek.Value = Math.Min(position, duration);
        CurrentTime.Text = Track.FormatTime(position);
        EndTime.Text = Track.FormatTime(duration);
        updating = false;
    }

    internal void SetTint(Windows.UI.Color color) => ArtworkTint.Color = color;

    private void RefreshMode()
    {
        var queue = transport!.Queue;
        Highlight(Shuffle, queue.Shuffled);
        Label(Shuffle, CompactShuffle.Text = queue.Shuffled ? "关闭随机播放" : "随机播放");
        Highlight(Repeat, queue.Repeat != RepeatMode.Off);
        RepeatIcon.Glyph = queue.Repeat == RepeatMode.One ? "\uE8ED" : "\uE8EE";
        Label(Repeat, CompactRepeat.Text = queue.Repeat switch
        {
            RepeatMode.All => "列表循环，切换为单曲循环",
            RepeatMode.One => "单曲循环，切换为顺序播放",
            _ => "顺序播放，切换为列表循环"
        });
    }

    private static void Label(Button button, string text)
    {
        ToolTipService.SetToolTip(button, text);
        AutomationProperties.SetName(button, text);
    }

    private static void Highlight(Button button, bool active)
    {
        if (active) button.Foreground = (Brush)Application.Current.Resources["AccentTextFillColorPrimaryBrush"];
        else button.ClearValue(ForegroundProperty);
    }

    private void SeekChanged(object sender, RangeBaseValueChangedEventArgs e)
    {
        if (!updating && transport != null) transport.PositionMs = (long)e.NewValue;
    }

    private void VolumeChanged(object sender, RangeBaseValueChangedEventArgs e)
    {
        if (!updating && transport != null) SetVolume(e.NewValue / 100);
    }

    private void SetVolume(double volume)
    {
        updating = true;
        VolumeSlider.Value = FlyoutVolume.Value = volume * 100;
        VolumeIcon.Glyph = volume <= 0 ? "\uE74F" : "\uE767";
        Label(Mute, volume <= 0 ? "取消静音" : "静音");
        transport!.Volume = volume;
        updating = false;
    }

    private void HandleClick(object sender, RoutedEventArgs e)
    {
        string action = (string)((FrameworkElement)sender).Tag;
        if (empty && action == "Play") action = "Library";
        if (action == "Mute")
        {
            if (transport!.Volume > 0) { beforeMute = transport.Volume; SetVolume(0); }
            else SetVolume(beforeMute);
        }
        else ActionRequested?.Invoke(action);
    }
}
