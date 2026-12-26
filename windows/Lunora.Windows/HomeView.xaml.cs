using Lunora.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Lunora.Desktop;

public sealed partial class HomeView : UserControl
{
    public event Action<string>? ActionRequested;
    private bool hasTracks;

    public HomeView() => InitializeComponent();

    public void Update(int total, int favorites, int queued, Track? latest)
    {
        hasTracks = total > 0;
        LibraryCount.Text = $"{total} 首歌曲";
        LikedCount.Text = $"{favorites} 首歌曲";
        QueueCount.Text = $"{queued} 首歌曲";
        Greeting.Text = latest?.Title ?? (hasTracks ? "你的音乐已就绪" : "将音乐添加到 Lunora");
        Hint.Text = latest?.Details ?? (hasTracks ? $"音乐库中有 {total} 首歌曲。" : "选择本地音乐，或将文件拖到此窗口。");
        PrimaryIcon.Glyph = hasTracks ? "\uE768" : "\uE8F4";
        PrimaryLabel.Text = latest != null ? "播放此曲" : hasTracks ? "播放全部" : "添加文件夹";
    }

    private void PrimaryClick(object sender, RoutedEventArgs e) => ActionRequested?.Invoke(hasTracks ? "Play" : "Folder");
    private void ChooseFiles(object sender, RoutedEventArgs e) => ActionRequested?.Invoke("Files");
    private void OpenSection(object sender, RoutedEventArgs e) => ActionRequested?.Invoke((string)((Button)sender).Tag);
}
