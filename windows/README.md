# Lunora for Windows

Windows 桌面版 0.3.1 使用 C#、.NET 10 和 WinUI 3，支持网易云音乐、QQ 音乐的在线发现、个人 Jellyfin 音乐库和本机音乐。程序沿用项目的 [GNU GPLv3 许可](../LICENSE)。图标沿用 Android 端的 `brand_mark` 和 `brand_radiance`。[插图与生成提示词](ARTWORK.md)另列。

## 使用

完整解压 x64 发布包，在解压目录双击 `Lunora.exe`。保留同目录的运行库、界面资源和 Assets 文件夹。此版本未签名，包含 .NET 和 Windows App SDK 运行库。打开官方网页需安装 [Microsoft Edge WebView2 运行时](https://developer.microsoft.com/microsoft-edge/webview2/)。

### 发现音乐和账号

在内置网页扫码并在手机上确认。应用每 1.5 秒检查一次官方页头，识别到已登录后会自动更新账号页和标题栏。连续三次看到登录入口后才标记退出。关闭网页时保留本次运行中最后识别的状态，重启后打开对应平台会重新检查。系统浏览器独立登录，应用无法同步其状态。

- 首页唱片封套右下角可切换前五首热歌。宽窗口下，右侧显示网易云新歌或 QQ 飙升榜前三首，点击标题旁的箭头进入相应榜单。封面区的箭头可翻页。

- 在「发现音乐」或「排行榜」右上角选择网易云音乐或 QQ 音乐。应用启动后加载所选平台的公开曲目资料和封面。在标题栏输入关键词并提交可在线搜索。切换平台时可按已提交的关键词查找另一平台的结果。本地和个人服务器搜索直接筛选已加载的音乐。
- 网易云提供分类歌单和详情预览，数量以平台公开返回的内容为准。可从详情页前往官方歌单。QQ 首页可浏览新歌首发。点击星标会把歌曲或歌单的资料保存在本机「在线收藏」，不会写入平台收藏或下载音频。
- 点击右上角头像或左下角「账号与服务」，在网易云音乐或 QQ 音乐的官方网页登录和访问个人歌单。点击「去收听」打开对应官方页，实际可用曲目、播放和会员权限由平台决定。官方网页有独立的播放器，未接入原生播放队列。离开网页时底栏可以返回或关闭它。开始播放本机或 Jellyfin 歌曲会关闭内置网页。
- 两个平台的 WebView2 网站数据分别保存在应用数据目录的 `Web` 子目录中。可在账号页分别清除。应用不提取登录 Cookie，不把网页身份传给目录请求。外部登录跳转受限时，可选择「在浏览器中打开」，系统浏览器与应用各自保留会话。当前不提供 Android 账号及收藏同步。

### Jellyfin 个人音乐库

- 选择「连接服务器」，输入自己有权访问的服务器地址、用户名和密码。使用 HTTPS，仅本机回环地址可使用 HTTP。若采用反向代理，请填写包含子路径的最终地址。应用不会跟随身份验证请求的重定向。
- 登录成功后可按全部歌曲、我喜欢的或最近播放筛选，搜索歌曲并加入原生队列。最近播放来自服务器和本次会话，不向服务器上报播放记录。更新服务器收藏需要确认。直接播放需要服务器支持按字节范围读取，且本机能够解码源文件。
- 默认只在当前会话登录。勾选「在这台电脑上保持登录」后，`session.dat` 使用 Windows 当前用户保护会话信息，密码不写入文件。退出时清理登录记录和队列里的服务器歌曲。服务器歌曲不写入本机曲库。

### 本地音乐

- 点击排序菜单旁的方格按钮可切换歌曲列表与封面视图，本地库与 Jellyfin 共用此切换。点击底栏队列图标可原地查看、选择歌曲或前往完整队列，Esc 关闭预览。没有曲目时点击底栏播放按钮可进入本地曲库。
- 播放栏和歌词页从当前曲目封面取色。封面缺失或色彩接近黑白时使用默认主题，无需联网补图。

- 从「本地音乐」选择文件或文件夹，也可拖入窗口。文件夹递归扫描会跳过隐藏项、系统项与重解析点。重新选择同一位置可更新音乐信息。文件名或位置改变后需要重新导入。
- 支持选择 MP3、FLAC、M4A、AAC、WAV、WMA、OGG、Opus、ALAC。具体解码能力取决于系统和已安装的编解码器。导入和启动都不会主动播放。
- 点击歌曲播放当前列表。使用心形按钮添加到「我喜欢的」。通过更多选项追加到队列，或仅移除音乐库索引。移除前会确认，磁盘文件保留。
- 在歌曲旁放置同名 UTF-8 编码的 `.lrc` 文件，打开「正在播放」查看歌词。点击有时间戳的行可跳转，纯文本不生成时间轴。当前版本读取不超过 2 MiB 的歌词文件。
- Ctrl+O 选文件，Ctrl+F 搜索，Alt+左方向键返回。缩小窗口后搜索框移到标题栏下方，底栏的更多选项提供收藏、随机与循环操作。
- 应用数据目录为 `%LOCALAPPDATA%\Lunora\Windows`。`library.db` 存储本机路径、曲目信息、收藏、历史、在线星标和平台偏好。正常关闭时保存本机队列顺序、位置、循环模式、应用音量和主题。重新启动后点击播放继续。

## 开发

已验证 Windows 11 x64、.NET SDK 11.0.101、.NET 10 运行时及 Windows SDK 10.0.26100。项目目标为 `net10.0-windows10.0.26100.0`，最低目标版本为 10.0.19041.0。Windows App SDK 2.7.0 和 SDK BuildTools 由 NuGet 还原。使用 Windows PowerShell 或 PowerShell 在仓库根目录执行。

```powershell
dotnet restore windows/Lunora.slnx
dotnet build windows/Lunora.slnx -c Release --no-restore
dotnet test windows/Lunora.Tests -c Release --no-build
dotnet run --project windows/Lunora.Windows -c Release
```

### 隔离界面检查

在具备交互式桌面和 WebView2 的 Windows 环境执行。测试会联网读取两家平台的公开目录和封面，用固定关键词 Lunora 搜索。账号与曲库使用独立测试目录、模拟 Jellyfin 响应、示例元数据和零采样 WAV 容器。测试创建并清除两个隔离的 WebView2 配置，以本机模拟页头验证登录和退出，不打开真实登录或播放页。测试会自动关闭。检查输出中的 `PASS`、目录条数和预览图，离线时目录条数可能为零。再次运行普通 Debug 版前，先去掉测试属性重新构建。

```powershell
dotnet build windows/Lunora.Windows -c Debug -p:LunoraSmoke=true
$exe = Resolve-Path windows/Lunora.Windows/bin/Debug/net10.0-windows10.0.26100.0/win-x64/Lunora.exe
Start-Process -FilePath $exe -WorkingDirectory (Resolve-Path windows) -Wait -WindowStyle Hidden
Get-Content windows/artifacts/smoke/result.txt
```

预览来自应用的 XAML 内容，不包含系统绘制的最小化、最大化与关闭按钮。真实音频、外部输入设备、文件选择器及辅助技术应单独验证。

### 本地发布

```powershell
dotnet publish windows/Lunora.Windows -c Release -r win-x64 --self-contained true -p:DebugType=None -p:DebugSymbols=false -o windows/artifacts/Lunora-0.3.1-win-x64
```

发布后从输出目录验证 `Lunora.exe`，并检查 `Lunora.pri`、各页面的 `.xbf`、Assets、SQLite、Windows App SDK、.NET 运行库与 `LICENSE.txt`。不要提交二进制发布包、本机数据库或界面截图。

### 界面参考

桌面版参考了 [Nagi](https://github.com/Anthonyy232/Nagi) 的队列预览和封面取色思路，以及 [Rhythm](https://github.com/FallenDeity/Rhythm) 的横向歌曲卡和独立播放栏。Lunora 使用自己的 XAML、图标和插图。

布局与交互参考微软 [WinUI Gallery](https://github.com/microsoft/WinUI-Gallery)、[NavigationView](https://learn.microsoft.com/windows/apps/develop/ui/controls/navigationview)、[Windows 标题栏](https://learn.microsoft.com/windows/apps/design/basics/titlebar-design)和[系统媒体控件](https://learn.microsoft.com/windows/apps/develop/media-playback/integrate-with-systemmediatransportcontrols)。

浏览器和账号实现参考微软 [WebView2 安全建议](https://learn.microsoft.com/microsoft-edge/webview2/concepts/security)与 [Windows 数据保护](https://learn.microsoft.com/windows/uwp/security/data-protection)。
