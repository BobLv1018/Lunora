using Lunora.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Lunora.Desktop;

public partial class App : Application
{
    private Window? window;

    public App() => InitializeComponent();

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
#if LUNORA_SMOKE
        window = MainWindow.CreateSmokeWindow();
#else
        string directory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "Lunora", "Windows");
        try
        {
            window = new MainWindow(new LibraryStore(Path.Combine(directory, "library.db")), directory);
        }
        catch (Exception error) when (error is Microsoft.Data.Sqlite.SqliteException or IOException or UnauthorizedAccessException)
        {
            window = new Window
            {
                Title = "Lunora",
                Content = new InfoBar
                {
                    IsOpen = true, IsClosable = false, Severity = InfoBarSeverity.Error, Title = "无法打开本机音乐库",
                    Message = "请检查磁盘空间和本机应用数据目录的访问权限，然后重新启动 Lunora。"
                }
            };
            window.AppWindow.ResizeClient(new(550, 190));
        }
#endif
        window.Activate();
    }
}
