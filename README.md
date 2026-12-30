# Lunora

Lunora 是一款面向手机、平板、电视和 Android 手表的音乐播放器。你可以在手机上听本地音乐，在电视上查看分声部歌词，也可以把同一首歌送到家里多台设备播放。各端共享播放和歌词逻辑，分别为触摸、遥控器和小屏操作设计界面。

**Android 开发版本 0.10.46 · 版本号 160 · 最低 Android 7.0**

[下载公开发行版](https://github.com/BobLv1018/Lunora-Android/releases) · [查看公开源码](https://github.com/BobLv1018/Lunora-Android) · [许可协议](LICENSE)

> 本文介绍开发分支。公开安装包有独立的版本和签名，请以下载页的更新说明为准。部分功能需要账号授权、兼容硬件或额外配置。

[安装](#选择安装包) · [歌词](#歌词与多声部) · [局域网秒播](#局域网秒播) · [Android 构建](#从源码构建-android-版) · [Windows 桌面版](windows/README.md) · [更新记录](CHANGELOG.md)

## 选择安装包

| 版本 | Android 包名 | 适用情况 |
| --- | --- | --- |
| [标准版 0.10.34](https://github.com/BobLv1018/Lunora-Android/releases/tag/v0.10.34) | `com.luna.music` | 首次安装优先选择。此发行包面向 ARM 和 ARM64 设备 |
| [独立版 0.10.35](https://github.com/BobLv1018/Lunora-Android/releases/tag/kugou-v0.10.35) | `com.kugou.android` | 适合已使用同签名独立版的设备。与酷狗音乐存在包名冲突 |

Lunora 与酷狗音乐没有官方关联。两个包名分别保存数据。升级前请核对包名、签名和版本号。如果系统提示签名冲突，请保留原应用和数据，查找签名一致的更新包。

## 第一次使用

1. 在初始化界面选择音乐服务。使用本地曲库时，按需允许读取音频并扫描设备音乐。使用在线服务时，通过对应平台登录。
2. 打开歌曲，点底部迷你播放器进入全屏。进入歌词页后，可在 **设置 → 歌词** 调整逐字显示、译文和分唱布局。
3. 在 **设置 → 外观** 调整主题与玻璃效果。设备发热或滑动不流畅时，可先降低背景和玻璃效果强度。
4. 需要切换输出时，打开播放器的设备面板。连接其他 Lunora 设备前，先在接收端开启局域网秒播。

| 设备 | 交互重点 |
| --- | --- |
| 手机 | 底部导航、迷你播放器、全屏封面与沉浸歌词 |
| 平板与折叠屏 | 随窗口宽度调整布局，宽屏下并排显示封面和歌词 |
| Android TV | 使用方向键移动焦点、确认键选择、返回键退出当前层级 |
| Wear OS 与 Android 手表 | 小屏歌曲列表、播放控制和歌词。可用功能受系统和屏幕形状影响 |

更多说明见[音乐服务与首页布局](docs/音乐服务主页.md)、[液态玻璃设置](docs/liquid-glass.md)和[耳机控制与兼容范围](docs/耳机控制.md)。

## 封面与专辑

手机上进入 **设置 → 外观 → 播放器布局**，点击预览即可切换。标准布局会在方形封面下显示当前歌词，开启翻译并有译文时显示双语。沉浸封面让图片延伸到屏幕顶部，底色跟随封面。黑胶唱片沿用旋转及减少动态效果设置。切回「经典」或「沉浸式」可恢复原唱片偏好。平板宽屏、电视和手表沿用各自的布局。

从曲库或搜索打开专辑，点按或长按封面查看大图。双击切换缩放，双指可调整至四倍。曲目齐全并有时长时显示总时长。本地专辑只在标签一致时汇总文件格式。

## 歌词与多声部

Lunora 会根据歌词文件中的时间和声部信息选择显示方式。若同一句内两人轮唱，可按演唱者分列。背景和声可以早于主唱开始，也可以延续到下一句。

| 文件包含的信息 | 显示效果 |
| --- | --- |
| TTML 演唱者标记 | 区分不同演唱者，支持同一段内的角色变化 |
| 内嵌或独立的 `x-bg` 和声及逐字时间 | 主唱与和声分别计算高亮，多条声部可同时亮起 |
| 和声只有起止时间 | 按文本估算段内进度，精度取决于原始时间标记 |
| 增强 LRC 行内时间码，如 `<00:02.350>` | 按标记逐字或逐词高亮，支持偏移、重复段和句尾时间 |
| 只有普通行时间 | 按行跟随播放。缺少演唱者和和声标记时无法可靠还原分工 |

如果整首歌词都提前或滞后，先核对歌曲版本、时长与歌词来源，尤其注意现场版、剪辑版和重制版的差异。如果只有背景声部不亮，再检查文件是否保留了和声角色和时间标记。

## 局域网秒播

在接收端打开 **设置 → 局域网秒播 → 允许连接**。发送端进入 **搜索与投放**，选中设备并输入接收端显示的配对码。可以选择记住设备。取消绑定、密钥失效或使用不兼容的旧版本时，需要重新配对。

| 需要的效果 | 选择 | 谁负责播放 |
| --- | --- | --- |
| 离开手机，让另一台设备接着播 | 投送 | 一台接收设备接手网易云歌曲和进度，使用自己的账号权限，本机暂停 |
| 只让房间里的其他设备出声 | 投放 | 本机解码和控制，一台或多台接收设备出声 |
| 本机与其他设备一起出声 | 一起听 | 本机也播放，接收端可暂停和切歌 |

接收组总音量用于整体调整，各台滑块用于微调相对响度。组音量不会修改系统音量。搜不到设备时，检查双方是否处于可互通的同一网络，也可以输入局域网 IP 查找。网络拥塞、蓝牙和设备缓冲可能造成时差。

> **仅在可信局域网开启。** 秒播传输的控制信息与音频未加密。配对码用于确认设备，不能提供传输加密。

### 小米妙播与 DLNA

在设备面板的「小米妙播」中逐台选择兼容音箱，再点一次可移出。总滑块把已连接音箱设为相同百分比，单台滑块只调整对应音箱。等待音量回报时可点「刷新音箱和音量」。建议从低音量开始。

刷新期间会隐藏与新结果重复的过期记录。仍同时在线的同名音箱会附加房间和序号。组合播放取决于系统互联服务与音箱支持。

**让 Lunora 和小米音箱一起播放同一首歌**

1. 在播放器的设备面板中选中已配对的 Lunora 接收端，再点小米音箱旁的「一起听」。也可以先连接一台或多台小米音箱，再在 Lunora 设备下方点「一起听」。
2. 看到「一起听 · N 台」时，数字表示两组已连接的远端设备总数。两组音量分开调节。可单独移出设备，或点「全部结束并切回本机」。
3. 发送端只需有一份正在播放的音频。小米系统负责音箱镜像，手机扬声器是否同时出声由系统决定。两组设备的缓冲不同，可能有时差。切换到普通投放、投送、网易云队列同步、USB 独占或 DLNA 会退出混合播放。

## 账号、权限与故障排查

- **在线歌曲无法播放**　先确认登录状态、网络、所在地区和账号播放权限。平台搜索可见的曲目仍可能只有试听权限。
- **QQ 音乐收藏结果未知**　先刷新「我喜欢」核对结果，避免重复提交。提示登录过期时再重新授权。
- **耳机信息缺失**　确认连接状态和附近设备权限。系统或其他应用占用控制通道时，等待设备重新就绪。不同型号的可用选项不同。
- **无法覆盖安装**　先核对两个安装包的应用 ID 与证书。相同应用名并不代表数据可以直接迁移。

有关数据处理和第三方平台的说明，请阅读[隐私政策](app/src/main/assets/legal/privacy-policy-zh-CN.md)和[使用声明](app/src/main/assets/legal/disclaimer-zh-CN.md)。

## 从源码构建 Android 版

先克隆仓库并进入项目根目录。

```sh
git clone https://github.com/BobLv1018/Lunora.git
cd Lunora
```

若需要对应的在线服务，按 `service-fields.properties` 的字段在根目录创建被忽略的 `secrets.properties`，通过受信任的私密渠道单独配置授权值。不要把值写进模板。缺少这些值时部分在线服务请求和依赖它们的测试可能失败。签名、可选 SDK、设备连接和本地 SDK 路径另行配置。不要从旧机器复制构建目录。

建议使用 JDK 21，尤其是运行包含玻璃组件的 Robolectric 测试时。准备 Android SDK 37、NDK 29.0.14206865 和 CMake 3.22.1。使用 Android Studio 设置 SDK 路径，或配置 `ANDROID_HOME`。仓库包含 Gradle 9.6.1 Wrapper，首次构建需联网获取依赖和 ONNX Runtime。Apple Music 可选组件见 [MusicKit 配置](app/libs/README.md)。

开发分支的 Gradle 脚本在没有配置覆盖时默认使用 `com.kugou.android`。下面的命令显式选择标准包名，避免本地配置差异。

**Windows PowerShell**

```powershell
.\gradlew.bat :app:testDebugUnitTest "-PlunoraPackage=com.luna.music"
.\gradlew.bat :app:assembleDebug "-PlunoraPackage=com.luna.music" "-PlunoraTarget=auto"
```

**macOS / Linux**

```sh
./gradlew :app:testDebugUnitTest -PlunoraPackage=com.luna.music
./gradlew :app:assembleDebug -PlunoraPackage=com.luna.music -PlunoraTarget=auto
```

默认通用调试包位于 `app/build/outputs/apk/debug/app-universal-debug.apk`。调试签名通常无法覆盖正式发行包。

| 构建参数 | 用途 |
| --- | --- |
| `-PlunoraTarget=auto` | 自动选择设备界面，也可指定 `mobile` 或 `tv` |
| `-PlunoraUniversal=false` | 不生成通用包，按 ABI 分包 |
| `-PlanyinSplits=arm64-v8a` | 限定构建架构。默认还包括 armeabi-v7a 与 x86_64 |
| `-PlanyinOptimizedInstall=true` | 用调试签名构建不可调试的性能对照包，不开启 R8 |

### 测试与发布

0.10.46 开发版通过 15 组共 76 项定向单元测试，覆盖增强 LRC 与旧缓存、歌词时钟、本地选曲、专辑统计、竖屏几何布局及设置兼容。尚未实测原歌曲、封面转场观感与多指缩放。

0.10.45 开发版通过了 11 组共 60 项定向测试，包含混合播放协调、妙播握手和音量控制逻辑。尚未实测小米音箱与 Lunora 接收端同时输出时的延迟和设备兼容性。

0.10.44 开发版通过了 13 组共 67 项定向测试，覆盖本地文件选曲、曲库、队列、歌词、卡片布局和部分转场逻辑。实际音频与点选是否一致、动画是否流畅仍需真机验证。

0.10.43 开发版通过了 15 组共 91 项定向测试，覆盖歌词加载、平板侧栏、电视遥控器、设备布局、缓冲策略、混音连续性、妙播和播放器转场逻辑。0.10.41 开发版通过了 10 组共 74 项歌词回归，覆盖同段分唱、嵌套和声、跨句延音和多声部时序。这个结果仅覆盖相应测试范围。在线账号、实际音箱同步、耳机控制与各端视觉效果需要分别验证。

发布前按[发布检查](docs/发布检查.md)核对版本、架构、包名、证书、第三方资源授权及产物内容。签名参数放在本机 Gradle 用户配置或未跟踪的 `keystore.properties`，请勿提交密钥、令牌、账号信息、设备日志和构建产物。

## Windows 桌面版 0.3.1

在 Windows x64 上安装 .NET 10 SDK 或兼容的更新版 SDK。Windows 项目单独还原 WinUI、Windows App SDK 和 SQLite，无需安装 Android 工具链。在仓库根目录运行以下命令。

```powershell
dotnet build windows/Lunora.slnx -c Release
dotnet test windows/Lunora.Tests -c Release
dotnet run --project windows/Lunora.Windows -c Release
```

在「发现音乐」切换网易云音乐和 QQ 音乐，搜索歌曲、浏览排行榜并添加本机星标。「账号与服务」提供官方网页登录和个人 Jellyfin 服务器连接。官方网页使用 Microsoft Edge WebView2 运行时。本地文件和个人服务器音乐使用原生播放栏。查看[使用方法、环境、验证和打包说明](windows/README.md)。

## 参与开发

Android 应用位于 [app](app)，协议测试样例位于 [plugin-sdk](plugin-sdk)。排查歌词问题时，可从 `TtmlLyricsParser` 的角色解析、`LyricClockIndex` 的活跃行筛选和 `voiceWindow` 的独立声部高亮依次检查。

提交问题时请注明版本、设备类型、系统版本、复现步骤、预期表现和实际结果。歌词问题请提供格式和出错时间，可用自写短句复现。截图与日志请遮挡账号、配对码和网络地址。

先阅读 [开发约定](AGENTS.md)、[架构](PROJECT_CONTEXT.md)、[进度](DEVELOPMENT_STATUS.md)、[任务](TODO.md) 和 [变更](CHANGELOG.md)。以项目根目录为工作目录。源码同步不包含用户手机上的数据、音乐或签名。

新电脑安装 Git、Node.js 22+、GitHub CLI 和 Gitleaks 8.30.1，将命令加入 PATH。先用有权限的账号登录，确认 Git 提交身份使用 GitHub 提供的 noreply 邮箱。有写入权限的维护者可在新电脑执行以下命令。普通贡献者请通过分支和拉取请求提交改动。

```sh
gh auth login --hostname github.com --git-protocol https --web
gh repo clone BobLv1018/Lunora
cd Lunora
node tools/sync.mjs start
```

在 Codex 打开这个目录。每次开始前执行 start，阶段结束后由 Codex 主动执行以下命令，将示例说明和文件名替换为经审查的实际改动。

```sh
node tools/sync.mjs finish "记录本轮验证" -- DEVELOPMENT_STATUS.md CHANGELOG.md
git status -sb
```

换机前确认推送成功、工作区干净且两端提交相同。脚本不在后台监视文件。尚未推送的提交可在检查后用 `node tools/sync.mjs push` 重试。已暂存但未提交时，检查 `git diff --cached`，执行 `node tools/sync.mjs audit`，确认后单独提交再 push。分叉时在原电脑保留全部改动，比较 `git log --left-right --oneline HEAD...origin/main` 后人工合并。不要强推。

## 来源与许可

Lunora 基于 [MeloX Android](https://github.com/MeloX-Third/MeloX-Android) 修改，保留部分上游命名空间和配置键以兼容升级。项目沿用 [GNU GPLv3](LICENSE)。本仓库中的 SF Pro 字体不随项目代码授予 GPL 许可。分发前请核实授权，或替换为有相应授权的字体。第三方字体、SDK 和其他资源各有独立的许可条件，详见[随包声明](app/src/main/assets/licenses)和[其他声明](app/src/main/assets/legal)。插件协议测试使用的两份样例与清单规则来自上游 plugin-sdk。
