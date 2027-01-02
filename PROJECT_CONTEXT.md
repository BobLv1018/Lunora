# Lunora 项目地图

## 手机横屏播放器

`MeloXIOSNowPlayingSharedHost` 保留页面和播放会话，横屏手机经 `MeloXClassicNowPlayingScene` 进入 `PhoneLandscapePlayer`，天际歌词仍交给原有场景。屏幕安全区内用 `playerColumns` 分栏，`landscapeDeck` 按可用高度、字体缩放及音量偏好分配空间。一个 RecordArtwork 和一组原生播控在封面与内容之间连续变位，进度条和歌词共用拖动预览值。平板导航、电视、手表和手机竖屏保留原路径。

## AudioRelay 发送端

`lan/AudioRelayHost.kt` 管理 Android Wi-Fi / 以太网绑定与一次性会话。`AudioRelayServer` 在所选私网 IPv4 上监听 TCP 59100，向子网 UDP 59200 公告，向已连接的对端 UDP 59100 发送 StreamData。`AudioRelayWire` 负责有界的 protobuf 报文读写。`AudioRelayPcm` 消费主播放器已解码的 PCM，按 5 ms 生成 48 kHz、16 位立体声音频包。只有用户批准的会话会接入 `MeloXCastAudioTap`，重连须重新确认。服务销毁、权限失效或网络改变时结束共享。不要把此入口接到麦克风或全系统录音。

## 0.10.49 · 2026-12-31

`playback/karaoke` 维护卡拉 OK 设置、设备检测与音频处理。每个 Media3 播放器在投放处理器之前持有独立的 `KaraokeAudioProcessor`。启用时关闭压缩音频直通。频谱分析、重叠相加和混音在本地执行。合成公式为伴奏增益乘原音，加上人声与伴奏的增益差乘估算人声。关闭时直接复制 PCM，等增益跳过神经网络。

`node tools/train-vocal-mask.mjs` 使用固定种子的合成频谱重新生成 `VocalWeights.kt`。CPU 和原生 `vocal_npu.c` 共用同一组参数。Android 10 起通过 NNAPI 对单个 ACCELERATOR 做全图算子检查、编译和数值自检。后台线程只处理频谱掩码。播放线程只接受序号一致的结果，缺帧时立即用 CPU 推理。流结束排空有效样本，跳转丢弃旧窗口。原生库由 CMake 的 `lunora_vocal_npu` 目标生成。

## 0.10.48 · 2026-12-31

手机竖屏的四种封面继续由 MeloXClassicNowPlayingScene 管理封面、标题和共享元素。它们共用 MeloXNowPlayingCoreControls，并在封面、歌词、评论与队列之外只挂载一次。原有经典版单独保留波形和控制区。PhoneCoverLayout 的正常高度沿用 MeloXNowPlayingControlsHeight，紧凑高度包括四行控件和间距，系统安全区由场景扣除一次。

进度与歌词面板共用按曲目重建的 MeloXScrubPreviewState。LyricsIdleTimeout 结合长按、弹层、界面焦点和拖动状态判断是否允许隐藏控制栏。SceneProgressControl 先测量两端时钟，再用两侧较宽的一项对称预留音质标签空间。

## 0.10.47 · 2026-12-31

Android 的标准与独立安装使用同一套样式入口，但版本、签名和应用数据分别管理。构建明确传入 lunoraPackage，验证包括目标应用身份和对应界面。手机只有两个旧布局时，先区分旧版与宽屏布局分流。

MeloXPlayerShell.coverLayouts 为四款封面布局的共同来源。外观设置和 PhonePlayerStyleSheet 复用 PhoneCoverChoices，selectPhonePlayerShell 在写入样式前把封面布局的上次页面切回 Artwork。全屏宿主在更多菜单退出后显示选择面板，避免同时挂载两个菜单。布局切换保留现有播放会话与共享封面目标。

AlbumCover 通过 PhoneCoverLayout 在安全区内安排顶部按钮、大封面、下方歌曲信息与播控。专辑页面和播放器共用 rememberAlbumColors 及 AlbumPreview。播放器只读取封面取色缓存，不为切换样式查询曲库。

## 0.10.46 · 2026-12-30

EnhancedLrc 解析增强 LRC 的绝对逐字时间。NeteaseLyricParser.parseLrc 负责行偏移和重复段，LrcLib 保留空行。LyricTimelineProcessor 在建立时钟前兼容仍带时间码的旧缓存，不改用户原文件。

MeloXPlayerShell 在手机上复用经典播放器的单个唱片节点和队列、歌词等详情页。PhoneCoverLayout 在安全区内计算竖屏布局，沉浸封面允许图片向上延伸到状态栏。专辑详情由 MeloXCollectionHero 分流到 AlbumHero，取色共用 ArtworkDynamicPaletteProvider，歌单继续使用原背景。

## 0.10.45 · 2026-12-30

MeloXLanSession 统一安排一起听。LanCastGroup 从播放器分发解码音频，MiPlaySession 由小米服务镜像同一播放器输出。只在妙播连接确认后解除当前局域网投放的静音，混合播放时保持两个会话。普通投放在接收组激活后才断开妙播。MeloXLanTogetherCoordinator 的网易云队列同步仍然独立。

设备数量按已连接的远端输出统计，不含手机。两条链路没有共用的接收端时钟，不能承诺精确同步。分组音量分别作用于 Lunora 接收端和小米妙播音箱。

## 0.10.44 · 2026-12-29

本地音频的 MusicResourceId 由 local 和扫描得到的文件键组成。ProviderSearchSongResults 在点按时以完整资源标识校验最新结果，重复条目优先保留原位置。localPlaybackContentUri 校验内容地址与文件键的一致性。搜索结果不能按曲名合并多个本地文件。

MeloXPlayerOriginState 在卡片自动居中前记录容器和封面位置。返回时取当前布局坐标，恢复窗口只保存来源和资源标识。等待选曲期间要区分播放器临时空状态与真正清空队列。

## 0.10.43 · 2026-12-29

手机歌词面板与大屏等共用 LyricLoadOwner。每次请求用独立标记区分同曲换源和重新进入，面板销毁后忽略迟到的异步结果。自动升级的逐字或声部版本优先于同一次请求的普通结果，本地人工编辑保留优先级。

平板导航根据当前服务可用的内容页补齐入口，搜索与设置单列。电视进度条只在当前焦点收到对应首次按下后处理方向键连发。

## 0.10.42 · 播放与设备面板

播放服务中的自动混音、智能队列和后台整曲分析共享一个网络读取许可，启动需要 40 秒缓冲或接近整曲加载完成。续读时检查播放缓冲，回填期间让主音轨优先。播放器从后台恢复时按绘制代次核对来源图层。妙播列表仅处理展示别名，连接和音量操作保留原始系统 ID。

## 2026-12-28 · 公开开发仓库

BobLv1018/Lunora 为公开开发库。Lunora-Android 单独维护发行包。同步脚本核对公开状态和固定远端，继续审计敏感路径和密钥。

## TTML 声部与渲染

TtmlLyricsParser 解析带演唱者标记的段落与子段，提取嵌套和独立的 x-bg。独立和声只关联时间重叠的主句，优先选择相同演唱者、起点接近的句子。无重叠的段落单独保留。LyricClockIndex 决定需要同时显示的活跃行，voiceWindow 控制每个声部的独立亮度。手机与大屏、手表共用声部时间判断。


## 小米妙播组播与 QQ 音乐收藏

MiPlaySession 按系统返回的设备 ID 管理输出和音量，MiPlayTransport 通过 MiLink 播放接口提交多个设备 ID。这条路径独立于 Lunora 的 PCM 分组。

MiPlayVolumeQueue 只在主线程维护设备级目标值。首次调节直接发送，连续拖动按 100 毫秒合并相同百分比的目标。移出音箱清除对应的排队项。MiLink 的回报没有请求编号，短时间内以最新目标为准。500 毫秒内未确认则回读一次，再过 1.5 秒仍无回报就清除估算值。系统决定各台设备的实际音量和播放同步。

QQMusicFavoriteClient 使用目录 201 和歌单歌曲类型 13。收藏写入同时核对发起操作的账号及登录版本。QQMusicSessionStore 仅允许同一账号、原会话仍有效的自动续期保持版本不变，显式登录和退出照常使旧操作失效。写入客户端禁用 HTTP 缓存、连接失败自动重试和重定向。业务层检查整条响应及单曲状态，区分明确拒绝、登录失效和结果未知。

## 局域网分组收听与绑定

MeloXLanSession 分别管理已连接、待应用选择和实际音频输出。LanCastGroup 是局域网投放唯一的 PCM 订阅者。首次并行协商后统一接入音频管线，按采样率拆帧。每个写入器有有界队列、独立的音量渐变和工作缓冲，主音量乘以该设备的相对音量。旧会话的停止包带自己的标识，断开最后一路才释放本机静音。一起听启用本机输出，允许参与端发回播放控制。网易云队列校准保留在高级操作。

Android 端首次配对可选用 Android Keystore 中的设备签名密钥，记住的是对方公钥。重连时双方验证带随机挑战的签名，旧常用设备记录和发现包均不能直接授权。控制消息和 PCM 仍走未加密的局域网连接。只有当前投放方可以写入接收详情，cast_info_v1 不携带播放地址、封面地址或曲目标识。接收状态单独展示，不替换本地播放队列。


## 个人中心与会员展示 · 0.10.37

QQ 音乐和哔哩哔哩共用 ProviderAccountHomeScreen，使用当前主账号的身份与会话版本作为页面边界，独立播放账号不参与个人资料展示。收藏夹与最近播放分别来自 UserLibraryCapability 和按来源区分的 PlaybackHistory。会员状态仅用于展示，优先读取按服务和会话隔离的状态，资料中的已确认标志用于补充。不得从登录态、会员歌曲、历史等级或年费标志推断当前会员权益。


## 登录与媒体卡片 · 0.10.36

BilibiliLoginScreen 通过 Activity Result 启动非导出的 BilibiliLoginActivity。WebView 不进入主窗口共享转场和玻璃图层，登录结果只传递状态。系统媒体控制的布局和按钮偏好共用同一份列表。兼容命令保留在会话回调中，不重复发布。迷你播放器由 DockMotion 匹配控件，共享容器的进度驱动正反向交接。


## 0.10.35 · B 站与签名分流

BilibiliProvider 接入 HomeFeedCapability，以音乐区榜单元数据构建首页。仅对用户实际选播的作品解析音轨。30251 需要已登录、选择 Hi-Res 或 Master、服务明确返回音轨及解码支持。安卓播放器优先用可用的 FFmpeg 处理封装 FLAC，普通 AAC 30280 标为 High。徽章依据接口数据，不能作为播放授权。

公开仓库独立版使用 kugou-v 标签、update-kugou.json 与专用 APK 文件名。标准版 update.json 与 Latest 单独维护。个人版与公开版签名不同，个人版不接受不兼容的上游安装包。


## 0.10.34 · 导航降级与公开分发

- NavigationRailLens 和 DockedChrome 在没有折射时复用 navigationSlotDrag，点击仍由各标签处理。电视播放器和播放器设置需等待窗口获得焦点、控件完成布局后再请求初始焦点。电视独立用例需模拟实际入口的方向键输入模式。
- MeloXLanPreferences 只在没有接收偏好时默认关闭。电视与手机端通过 MeloXLanRuntime 共用接收开关。配对码的界面隐藏不等于失效，控制连接未启用 TLS，只在可信局域网中开启。
- 公开 Android 仓库单独维护分发参数、版本清单和正式更新筛选。公开预览版与正式版共用公开发行签名，开发日常包可能为不同证书。构建后比较原始安装包证书和 APK 摘要，禁止混用。公开版不提供私有服务参数及受限 PV、字体和 MusicKit SDK。


## 电视扫码、历史与歌词（0.10.33）

电视初始化及网易云账户入口共用 TvNeteaseLogin。每次扫码使用独立临时 CookieJar，复用现有账户校验。二维码、扫码键和用户凭据不得写入开发日志或仓库。TvRequest 以 HistoryScope 区分账号，本机及云端走 PlaybackHistory。TvLyricMotion 使用手机歌词的逐行时序与弹簧曲线，同屏行共享一条动画时钟。


## 局域网秒播

设置首页的 SettingsRoute.Lan 负责本机名称、接收开关、地址、控制端口、配对码和常用设备。搜索与投放复用播放器的输出面板和进程级会话。小米妙播、DLNA 和 Lunora 互连使用各自的发现协议，按 IP 查找只用于 Lunora。
接收端由播放服务持有。发送端按接口广播地址搜索，定向查找仅接受私有 IPv4，取应答报文的实际来源。界面只在前台搜索，短暂丢包保留上次回应，刷新时按设备 ID 替换地址。配对码不写日志或历史。


## 会员标识

账号徽章由 ServiceMembership 按平台、当前会话和账号变更序号共享。QQ 音乐读取登录账号的会员身份，网易云读取有效期与当前权益，数据缺失再查资料。明确失效的结果优先于资料缓存。个人中心查看其他用户时只展示该用户的公开资料。账号标志不参与播放鉴权。

曲库的 MusicTrack 与 SearchSong 各自保留 vipOnly，用于搜索、推荐、专辑架、歌单及缓存恢复后的展示。下载收费、数字专辑单购和整个账号的 VIP 状态都不等于一首歌需要会员。


贴底导航的 DOCK_TAB_LIMIT 仅统计标签。「我的」按可见状态计入，「更多」不计入。隐藏「我的」时仍保存其原始位置，配置可包含六个页面和一个隐藏的位置。搜索入口、设置预览与实际底栏使用相同派生规则。

音乐服务列表通过 ServiceMembership 读取已登录平台的账号摘要，网易云使用其账号资料接口。按服务串行读取，缓存按会话和账号变更版本隔离，有效期两分钟。不能从登录状态、普通账号等级或单曲付费标识推断会员。电视端焦点使用稳定的服务标识，不能用包含异步信息的标签当作焦点键。

固定导航由 TabOrder.dockButtonSlots 派生，不改写原排序。DockedChrome 在导航层承载嵌入式个人中心。配色控件参考 [Mochi 颜色选择](https://github.com/feice11/mochi-compose/blob/main/docs/zh_CN/components/color-picker.md) 的交互，以项目已有 Compose、Material Color Utilities 和 AndroidX 实现，未替换清音玻璃。

洛雪脚本的目录操作经 LxCatalogAdapter 识别声明及规范化返回值。ServicePreparation 选择曲库，首页、搜索与刷歌复用同一歌曲映射。无推荐能力的脚本保留同平台曲库后备，不应将后备结果标记为脚本直出。

PlaybackRouting 为共享 OkHttp 和隔离媒体客户端提供动态系统代理选择，RestrictedHttpClient 继续负责明文别名和重定向头过滤。跨服务回退由 CrossProviderPlaybackFallbackResolver 发出尝试事件，仅播放服务订阅并核对当前曲目。

Android 默认播放器的手机和平板共用 LyricsIdleActivity 和 LyricsIdleTimeout。平板在封面与歌词的共同父节点观察手势。电视的 TvSeekPreview 只记录遥控器预览，实际跳转由 TvProgress 在匹配的按键释放时提交。

## Windows 桌面端

官方网页登录由 WebView2 自行管理。登录弹窗使用原页面的浏览器环境和 NewWindow 回调。ServiceBrowser 定时检查两个指定官方来源的页头，仅向窗口报告已登录或已退出。未识别时保留上次状态，关闭网页后停止检查。下次启动在重新打开该平台时重新检测。

独立入口 [windows/Lunora.slnx](windows/Lunora.slnx) 使用 .NET 10、WinUI 3、Windows App SDK 和 SQLite。与 Android 项目共用仓库、品牌与单页播放器交互约定。Android 的 Content URI、Media3 和系统权限不能直接迁移到桌面，两个平台各自保存本地数据。Windows 工程不加入 Gradle 构建。

- `Lunora.Core` 负责曲目、SQLite 索引、队列和行级歌词时间轴。按路径去重，重新导入更新标签并保留收藏及历史。
- Windows 界面沿用 WinUI 3 原生窗口。主题画刷在 `App.xaml`，首页封套、短榜和可翻页封面在 `HomeView`。曲库的列表与网格共享一组筛选结果，队列预览和完整队列共用一个 `PlaybackQueue`。仅当前曲目的封面读取 20 × 20 像素样本交给 `CoverPalette`，切歌后丢弃过期颜色。
- `MusicCatalog` 读取网易云音乐和 QQ 音乐的公开目录。WinUI 的 `HomeView` 展示结果并按页面取消过期请求。SQLite 的 `bookmarks` 按平台、内容类型和 ID 存储本机星标，`preferences` 记录发现页平台。登录与平台收听走 `ServiceBrowser` 的独立 WebView2 配置，未向网页暴露本机对象。网页离开前台时可从底栏返回。
- `MainWindow.Accounts` 管理个人 Jellyfin 登录。用户自选保持登录时 `AccountVault` 以 Windows 当前用户保护会话，密码不落盘。`JellyfinClient` 使用请求头授权并禁用重定向，`JellyfinStream` 按字节范围读取个人库。`jellyfin:` 条目仅驻留内存，退出账号时从队列清理。
- `Lunora.Windows` 的主窗口管理导航，`LocalMusic` 读取用户选择的文件，`PlaybackService` 持有唯一的 Windows MediaPlayer。底栏、队列、歌词和系统媒体键使用同一会话。切歌时用请求序号丢弃过期的文件读取和媒体回调。
- `Lunora.Tests` 对核心层执行离线测试。构建、隔离界面验证及发布见 [Windows 说明](windows/README.md)。

## Android

平板横屏播放布局由 MeloXIOSNowPlayingScene 组织，持久封面和氛围背景由 MeloXIOSNowPlayingSharedHost 绘制。开屏过渡和主页账户入口共享 WelcomeAvatarState 中的画面与窗口坐标。

平板导航与播放器分开布局。左侧导航复用竖向玻璃组件，底部使用 DockedChrome 的 playerOnly 模式。调整高度时同步检查 MeloXListDetailLayout 的内容留白。

平板默认整窗单页，左侧导航由 `tabletRail` 独立控制，详情页与播放器遵循 `LunoraViewport.singlePageTablet`。布局基于实际窗口与设备最小宽度，区分 Android 多窗口和物理铰链，不按具体机型硬编码。详见 [多端说明](docs/multi-device.md)。

Lunora 是基于 MeloX 演进的 Android 播放器。业务代码保留 `com.lladlam.melox` 命名空间，应用 ID 由构建参数指定。发行、归属和许可证见 README 与 LICENSE。

## 构建与目录

- Kotlin、Jetpack Compose、AndroidX Media3、Gradle Kotlin DSL、NDK/CMake。版本以根 build.gradle.kts、gradle/libs.versions.toml、gradle/wrapper 和 app/build.gradle.kts 为准。
- `settings.gradle.kts` 连接 app、innertube、baselineprofile。innertube 提供独立服务客户端，baselineprofile 管理启动优化。plugin-sdk 维护协议和测试样例。rear-companion 是独立保留的旧工程，不纳入主应用构建。
- 主代码在 `app/src/main/kotlin/com/lladlam/melox`。core 下的 provider、network 管理服务，播放状态、队列与收藏应由业务层统一维护。设备和 UI 变化不得重建播放会话。原生代码见 app/src/main/cpp，资源位于 app/src/main/res 和 assets。
- `ui` 下的 onboarding、layout、sonify、player、settings、glass 分管引导、布局、导航、播放、设置和材质。tablet、tv、watch 各有专用 UI，复用同一业务层。电视支持方向键焦点，手表关注圆屏可用区，手机和平板保留触摸与共享元素过渡。
- 参考 [多端布局](docs/multi-device.md)、[玻璃效果](docs/liquid-glass.md)、[收藏与天气](docs/favorites-weather.md)。改歌词时兼顾逐字、翻译、和声和时间轴。3D 卡片进入播放器仅封面参与共享过渡，返回要匹配来源。
- 本机私有配置与服务字段分离。仅 service-fields.properties 的空值模板入库。APK 中 BuildConfig 可被读取，不可将用户令牌、私钥或后端特权凭据放入客户端。
