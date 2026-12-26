# Lunora for Windows

Windows 桌面版使用 C#、.NET 10 和 WinUI 3。支持本机音乐，暂未接入 Android 端的账号、网络服务或跨端收藏。程序沿用项目的 [GNU GPLv3 许可](../LICENSE)。图标沿用 Android 端的 `brand_mark` 和 `brand_radiance`。

## 使用

完整解压 x64 发布包，在解压目录双击 `Lunora.exe`。保留同目录的运行库、界面资源和 Assets 文件夹。这个版本是未签名的自包含程序。

- 从首页选择文件或文件夹，也可拖入窗口。文件夹递归扫描会跳过隐藏项、系统项与重解析点。重新选择同一位置可更新音乐信息。文件名或位置改变后需要重新导入。
- 支持选择 MP3、FLAC、M4A、AAC、WAV、WMA、OGG、Opus、ALAC。具体解码能力取决于系统和已安装的编解码器。导入和启动都不会主动播放。
- 点击歌曲播放当前列表。使用心形按钮添加到「我喜欢的」。通过更多选项追加到队列，或仅移除音乐库索引。移除前会确认，磁盘文件保留。
- 在歌曲旁放置同名 UTF-8 编码的 `.lrc` 文件，打开「正在播放」查看歌词。点击有时间戳的行可跳转，纯文本不生成时间轴。当前版本读取不超过 2 MiB 的歌词文件。
- Ctrl+O 选文件，Ctrl+F 搜索，Alt+左方向键返回。缩小窗口后搜索框移到标题栏下方，底栏的更多选项提供收藏、随机与循环操作。
- SQLite 数据库位于 `%LOCALAPPDATA%\Lunora\Windows\library.db`，存储本机路径、曲目信息、收藏和历史。正常关闭时保存当前队列顺序、位置、循环模式、应用音量和主题。重新启动后点击播放继续。

## 开发

已验证 Windows 11 x64、.NET SDK 11.0.101、.NET 10 运行时及 Windows SDK 10.0.26100。项目目标为 `net10.0-windows10.0.26100.0`，最低目标版本为 10.0.19041.0。Windows App SDK 2.7.0 和 SDK BuildTools 由 NuGet 还原。使用 Windows PowerShell 或 PowerShell 在仓库根目录执行。

```powershell
dotnet restore windows/Lunora.slnx
dotnet build windows/Lunora.slnx -c Release --no-restore
dotnet test windows/Lunora.Tests -c Release --no-build
dotnet run --project windows/Lunora.Windows -c Release
```

### 隔离界面检查

在具备交互式桌面的 Windows 环境执行。测试入口通过构建属性启用，在独立数据库里使用示例元数据和零采样 WAV 容器。测试会自动关闭，检查输出中的 `PASS`。测试编译后再次运行普通 Debug 版前，先去掉该属性重新构建。

```powershell
dotnet build windows/Lunora.Windows -c Debug -p:LunoraSmoke=true
$exe = Resolve-Path windows/Lunora.Windows/bin/Debug/net10.0-windows10.0.26100.0/win-x64/Lunora.exe
Start-Process -FilePath $exe -WorkingDirectory (Resolve-Path windows) -Wait -WindowStyle Hidden
Get-Content windows/artifacts/smoke/result.txt
```

预览来自应用的 XAML 内容，不包含系统绘制的最小化、最大化与关闭按钮。真实音频、外部输入设备、文件选择器及辅助技术应单独验证。

### 本地发布

```powershell
dotnet publish windows/Lunora.Windows -c Release -r win-x64 --self-contained true -p:DebugType=None -p:DebugSymbols=false -o windows/artifacts/Lunora-win-x64
```

发布后从输出目录验证 `Lunora.exe`，并检查 `Lunora.pri`、各页面的 `.xbf`、Assets、SQLite、Windows App SDK、.NET 运行库与 `LICENSE.txt`。不要提交二进制发布包、本机数据库或界面截图。

### 界面参考

布局与交互参考微软 [WinUI Gallery](https://github.com/microsoft/WinUI-Gallery)、[NavigationView](https://learn.microsoft.com/windows/apps/develop/ui/controls/navigationview)、[Windows 标题栏](https://learn.microsoft.com/windows/apps/design/basics/titlebar-design)和[系统媒体控件](https://learn.microsoft.com/windows/apps/develop/media-playback/integrate-with-systemmediatransportcontrols)。
