# Lunora 0.10 系列 · 0.10.5

## 使用指南

- **手机和平板首次使用**　手机竖向引导，平板分区展示说明和操作。可选择外观、登录账号或使用本地音乐、按需授权并阅读协议。点击「开始使用」，首页会在引导下方准备，选中服务的首屏和少量封面会提前请求。网络慢时允许后台继续加载。开启减少动态效果后直接切换。
- **电视推荐**　左右移动焦点浏览封面，右侧双卡可以上下切换。按确认键从当前卡片在原列表中的位置开始播放。保留左侧折叠栏和独立的播放面板。
- **电视首次使用**　方向键上下选择，确认键查看使用条款、选择是否启用云控，选择外观和首个音乐服务。可以直接登录，也可选本地音乐，授权可跳过。需要滚动说明时可向左进入阅读区，右键返回选项。已完成初始化的设备升级后保留设置。
- **电视播放器设置**　从电视侧栏的「设置」进入「播放器设置」，左右切换唱片、歌词、背景和玻璃，下键进入选项。左右调整当前值，确认键切换或打开选择器，按返回回到原入口。右侧提供预览。Android 12 起可开启非当前歌词模糊，支持折射的电视可进一步调节玻璃折射及模糊。
- **手机转场**　共享外壳铺满当前窗口且动画完成后才暂停底页绘制。无媒体或等待服务重连期间可继续使用底页，关闭时若播放器退出组合，收尾动画仍由应用页面负责。

- **切换音乐服务**　在「设置 → 音乐服务」选定服务。应用会预取该服务的可用首屏和少量封面，保留正在播放的队列。账号切换、音源切换和本地曲库编辑会使相应缓存失效。需要登录、订阅或接口授权的功能依旧受服务本身限制。
- **收藏状态**　当前播放、刷歌页和曲目菜单共用服务状态。QQ 音乐和网易云音乐沿用独立的账号同步机制。Spotify 读取账号已保存的曲目，Jellyfin 读取服务器中的收藏，本地读取曲库。界面之间合并同一账号、同一首曲目的查询，30 秒内可复用在线结果。恢复到前台时重新检查当前在线曲目的过期记录。请求失败时沿用已确认的值，未查到不会当成已取消收藏。使用统一收藏时，优先显示 Lunora 曲库中的收藏。
- **账号存储**　升级时继续读取原来的账号文件。系统暂时无法打开密钥库时保留磁盘上的数据，当前进程可能暂时显示未登录。永久失效或校验损坏时仅为受影响的服务建立新的加密文件。不会重置其他服务共用的密钥。遇到临时故障请先在系统恢复后重开应用。使用临时存储期间的登录改动无法跨进程保存。
- **自建 Jellyfin**　「设置 → 音乐服务 → Jellyfin」中填写服务器根地址和账号，保留反向代理的路径前缀。建议使用 HTTPS。系统已信任的证书无需额外配置。如服务器采用自签名证书，可在 HTTPS 地址下选择自己确认过的公开证书（PEM 或 DER，最大 64 KB）。只在该服务器上使用，不修改系统信任。请勿选择私钥。主机名和有效期仍需匹配。旧版曾允许未验证的服务器，升级后这类连接需要重新选证书并登录。HTTP 传输需要单独确认。不要把令牌或密码填在 URL 中。
- **离线下载**　内置服务的整曲下载最多同时传输 3 项，插件保留自己的任务限制。整曲传输完成后检查响应和文件大小再登记。重启时跳过空文件、大小不符或已丢失的记录，清理这类下载的临时文件。个别接口不给长度或校验值时，只能校验实际收到的内容和传输结果。
- **编辑本地歌曲**　从歌曲菜单进入编辑页。可改标题、歌手、专辑、专辑艺术家、流派、年份和封面。歌词区支持导入、编辑时间标签、整体提前或延后 0.1 秒和 1 秒、导出 LRC。先听清楚偏差方向，改完后再保存。只想临时修正播放时间时，可用本曲歌词校准。
- **决定写到哪里**　默认只写 Lunora 曲库。要在其他播放器看到更改，选择「同时写入音频文件」。仅对可读写的标准 MP3 和 FLAC 开放，遇到当前播放文件、过期草稿、格式不受支持、授权不足或存储空间不够时会中止。备份和暂存需要足够的可用空间。异常退出后，核实文件未被替换，再用提示恢复。导出的普通 LRC 和文件中的 LRC 无法表达全部逐字和声，曲库另行保留能匹配的原始声部。
- **保留自己的编辑**　保存到曲库的修改会立即更新本地资料，重新扫描同一条目时会保留已编辑字段。此版本中主动选过的封面与歌词，稍后打开编辑页勾选写入音频文件时可以一并写入。旧版封面缺少编辑标识时请重新选择原图，避免将扫描所得封面误当成手动选择。仅按文件夹整理的列表是只读视图，不会改变硬盘上的路径或用户歌单。
- **大曲库**　从 0.10.1 开始，曲目达到 512 首或序列化后超过 262,144 个字符时，在下一次实际保存、扫描到变更或编辑时转为 SQLite 索引。读取旧曲库时逐条解析，直到新索引提交成功才切换读取位置。单首收藏和资料变更只写入对应记录。存储在应用私有目录的索引与歌曲文件相互独立。请勿降级，旧版本无法读取新版大曲库索引。
- **歌单分析**　同一批最多保留两个分析任务。进度通知至多每秒刷新一次，开始、结束和失败独立显示。画中画的播放和暂停按钮分别提交目标状态，重复点击旧按钮不会反向切换。
- **AutoSync**　需要已有行时间的歌词及对应的语言模型。日语还需要下载读音词典。模型缺失或歌词没有时间时，保留原歌词，不为生成逐字时间而下载整首歌。与自动混音同时分析相同音频时，共用临时文件，最后一个任务结束后释放。不同语言共用的时间轴在清除相关语言数据时重新生成。
- **澎湃系统**　锁屏、蓝牙和系统控制中心继续使用媒体会话。可在通知相关设置中单独开启超级岛歌词。只对系统公布并支持的焦点通知协议 3 启用模板。请允许应用和岛歌词频道发送通知，最终样式由系统决定。此版本移除旧版未使用的 Shizuku 组件，无需授予相关权限。
- **系统歌词**　ColorOS 等适配机型使用当前播放会话发送歌词和翻译按钮。仅在有译文、系统歌词已开启且系统允许时提供切换，和播放器里的翻译开关同步。系统最终展示哪些按钮由系统决定。
- **桌面歌词和画中画**　支持悬浮窗的设备可在歌词设置中启用桌面歌词。已开启悬浮窗时，离开首页不会再叠加一个自动画中画。画中画需系统支持和允许，缩小时优先显示当前行，放大后再显示翻译、音译或下一行。小窗和主播放器共用单曲校时。全局提前量是否作用于逐字歌词仍由设置控制。
- **分享歌词**　导出长歌词图片时自动折行和分页。单次最多 24 张，超出时请减少选择。分享使用临时只读权限。
- **天气和问候**　从 QQ 音乐首页或网易云音乐左侧栏的问候区选择城市，也可以在「设置 → 页面与标签栏 → 首页」管理。按本地时间显示问候。天气需要主动选择城市，无需定位权限。联网时通常每 30 分钟刷新，离线时最多展示 4 小时内的缓存，过期则保留问候和重试入口。清除城市后停止更新并清掉缓存。
- **播放器和背景**　「设置 → 外观」可选择播放器布局、原始封面、经典黑胶、镭射光碟或全幅彩胶。唱片可设置旋转开关和周期。暂停时缓停，切换歌词时收起唱片。减少动态效果或关闭封面动画会暂停旋转。主页、播放器各有浅色和深色背景，能分别选择图片和调整图片不透明度、遮罩、背景模糊及玻璃折射。重置只影响当前场景。
- **桌面图标**　应用内标志可选择形状，桌面使用 Android 自适应图标。支持固定快捷方式的桌面可以请求添加原色入口。图标包、系统着色、角标及第三方桌面的最后裁切由桌面决定。长按标准入口可使用听歌识曲快捷方式。

## 同一播放器如何切换布局

| 场景 | 布局和操作 |
| --- | --- |
| 竖屏及小窗 | 原有底栏、手势和单栏浏览。按系统手势、显示切口、圆角和窗口标题栏留安全距离。 |
| 手机横屏 | 播放器按实际宽高安排封面、歌词和控制区，窄窗保留单栏。 |
| 平板与折叠屏 | 宽窗可用侧栏及列表详情双栏。详情未打开时可查看队列和同步歌词。窗口缩小继续保留当前详情，展开后恢复分栏。分隔铰链作为间隔，不在其上绘制控件。空间不足或水平分隔时使用可容纳内容的一侧。 |
| 电视 | 方向键进入左栏时展开文字，向右回到原内容后收成图标。确认键打开功能，返回键逐层退出。音乐库可按歌曲、专辑、歌单、艺人浏览，索引筛选已加载的项目。全屏播放隐藏导航，普通模式左侧是唱片和曲目信息，右侧显示同步歌词。底部显示通栏进度和剩余时间，左边的胶囊可以切歌和暂停，右侧可进入沉浸模式、查看队列、收藏、随机和切换循环。焦点从播放键向下移动一格，按确认切换到沉浸歌词。封面铺满左侧，背景沿用专辑主色，歌词原文和译文保留在右侧。按确认或返回恢复普通模式。在进度条上用左右键预览每次 10 秒的调整，松开时提交。进入沉浸歌词后，没有时间轴的歌词可用上下方向键翻阅。按确认键重新显示控制条。 |

### 音乐服务的验证范围

| 服务 | 本次验证与使用限制 |
| --- | --- |
| QQ 音乐、网易云音乐 | 空会话查询公开目录和歌词。模拟收藏读写冲突、账号切换和过期搜索。没有在个人账号上改收藏或播放会员曲目。 |
| 本地曲库 | 使用合成记录、模拟媒体库及合成 MP3、FLAC 核对检索、编辑和收藏。不会向网络查询本地收藏。 |
| Spotify | 通过拦截器验证收藏查询地址、返回值、拒绝登录过期的响应及请求受限时的处理。需配置 OAuth 应用并由账号授权曲库读取。 |
| Jellyfin | 回环测试使用自建模拟服务和临时证书。实际功能取决于服务器版本、账号和证书设置。 |
| YouTube Music | 登录后可提交喜欢或取消喜欢。未登录真实账号测试，无法保证离开后重新打开还原云端所有曲目的标记。 |
| 酷狗、酷狗概念版、酷我、汽水音乐、哔哩哔哩及扩展音源 | 离线用例涵盖部分搜索、数据解析、插件匹配和请求处理。可用功能随服务、授权、插件和地区而异，不代表全平台实播通过。 |
| Apple Music | 本次分发包没有包含可选的官方 MusicKit AAR。官方授权登录与完整播放需要额外配置，见 [MusicKit 说明](../app/libs/README.md)。 |

### 维护入口

同一个应用模块提供所有布局。现有 `core`、`playback` 共用服务、播放引擎、账号、收藏、歌词解析、缓存和曲库。页面通过 `MeloXPlaybackUiState` 和播放命令访问同一媒体会话。电视和移动端没有各自的播放服务或数据库。

- `app/src/tv/AndroidManifest.xml` 只合并进通用包和电视包。它为原有的主 Activity 添加电视入口。通用包可选电视支持，电视包要求系统具备电视特性，移动包不声明这个入口。
- `ui/layout/LunoraViewport.kt` 处理当前可用窗口，`LunoraPresentation.kt` 识别设备，`MeloXAdaptiveLayout.kt` 负责分栏策略。触屏设备连接遥控器时不会切成电视。在没有标准电视标志的设备上，只有普通模式、无触屏、宽窗且支持方向键时才启用电视布局。
- `ui/tablet` 提供平板侧栏策略与右侧收听面板。`ui/player` 处理手机布局、唱片与歌词共用组件。`ui/tv` 提供独立的启动引导、内容列表、折叠导航、焦点恢复、全屏播放器和遥控器交互。账号认证和部分高级设置仍复用已有页面。
- `ui/discovery/ServicePreparation.kt` 合并重复的首屏请求，设置并发与时限。缓存按音乐服务、账号及有关配置隔离。歌词按曲目版本缓存时间索引，当前行、和声和译文复用播放时钟。动画和唱片旋转会参考设备档位及减少动态效果开关。
- `core/provider/local` 负责目录索引、可编辑字段的版本管理、标签、音频载荷校验和异常恢复。文件授权交给系统。授权窗口关闭后重新核对曲目版本和当前播放状态。选择写回文件时，等音频内容校验和曲库写入完成后再清理备份。校验或曲库保存抛出异常时尝试恢复原文件，自动恢复失败则保留备份。

## 构建与验收

`lunoraTarget` 只控制启动入口和界面选择。三个目标使用同一包名、版本、设置和播放服务。同证书安装会覆盖现有版本。需要保留多个产物时，在下一次构建前分别复制到不同目录。

```sh
./gradlew :app:assembleDebug -PlunoraTarget=auto -PlunoraUniversal=true
./gradlew :app:assembleDebug -PlunoraTarget=mobile
./gradlew :app:assembleDebug -PlunoraTarget=tv
```

默认通用包包含 arm64-v8a、armeabi-v7a、x86_64 三套运行库，同时生成每个 ABI 的小包。只构建一种架构可加 `-PlanyinSplits=arm64-v8a -PlunoraUniversal=false`。通用包位于 `app/build/outputs/apk/debug/app-universal-debug.apk`。系统最低版本为 Android 7.0。设备需要支持上述架构之一。

脚本使用 SDK Build Tools 36 或兼容版本。可用 `-CertificateSha256` 与已知证书比对。单一 ABI 的包要补 `-Architectures arm64-v8a` 等相应参数。

```powershell
pwsh -File tools/check-apk.ps1 -Apk app/build/outputs/apk/debug/app-universal-debug.apk -Target auto
```

以下是可重复使用的离线用例入口。首次获取依赖和 Robolectric 的系统包需要联网。使用 JDK 21 运行图形测试，`app/src/roboTest` 使用独立的 Application、可控帧时钟、合成曲目和未绑定播放服务的状态对象。UI 用例默认按 auto 目标、API 35 运行。

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:testDebugUnitTest -PlunoraUiChecks=true --tests lab.Checks
node tools/check-liquid.cjs /path/to/canvaskit-wasm/bin/canvaskit.js
```

Jellyfin 的本地协议测试使用 JDK 的 `keytool` 创建一次性测试证书，向回环地址的内存服务发送模拟请求。测试完成即删除测试密钥文件。无需安装系统证书或使用真实账号。

大曲库测试用 30,000 条合成歌曲在 Android 模拟环境写入并重新打开 SQLite。另有完整性检查覆盖旧版 JSON 兼容、长歌词分段、写入中断与事务回滚。数据不会写入用户曲库。

另有 3 个联网用例，默认跳过。显式设置环境变量 `LUNORA_LIVE_CATALOG=1` 后运行 `./gradlew :app:testDebugUnitTest --tests '*QQMusicRichLyricsIntegrationTest' --rerun-tasks`。仅使用空会话查询 QQ 音乐和网易云音乐的公开曲目及歌词，核对标题、版本时长、逐字与翻译数据。测试结果会受曲库、服务可用性和地区限制影响。

最后一项使用 CanvasKit 0.40.0，对实际着色器做离屏像素检查。报告应区分 JVM 单元测试、Android 资源及界面模拟、Skia 检查、安装验证和实机播放。模拟结果不能证明真机持续帧率、蓝牙、多媒体通知或音质。详见[发布检查](发布检查.md)。

## 设计参考与数据来源

- 首次进入播放器时的揭示动画和电视音乐浏览参考 [XTune](https://github.com/AaronHvang/XTune)。使用 Lunora 现有的导航、播放器、视觉资源和 Compose 组件独立实现。

- 标签和歌词工作流参考 [Lyrico](https://github.com/Replica0110/Lyrico)、[音乐标签 Android 重写版](https://github.com/JunRutey/musictag-android) 及 [Android 共享媒体存储](https://developer.android.com/training/data-storage/shared/media)。本项目的标签编解码与备份流程在本地独立实现。
- 问候卡参考 [Breezy Weather](https://github.com/breezy-weather/breezy-weather)。天气由 [Open-Meteo](https://open-meteo.com/en/docs) 提供，地名使用 [Open-Meteo Geocoding / GeoNames](https://open-meteo.com/en/docs/geocoding-api)。天气与地名数据按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 提供。Lunora 将天气代码转换成中文短语和图标。免费接口面向非商业用途，面向商业发布前请复核[服务条款](https://open-meteo.com/en/terms)和请求上限。
- 玻璃交互参考 [Qyin Liquid Glass](https://github.com/Qyin24/qyin-liquid-glass)，沿用仓库已有的 MIT 许可文件，调整见[液态玻璃](liquid-glass.md)。
- 电视端的音乐浏览和大字播放布局参考 [QQ 音乐 TV 版](https://bt.znds.com/apk/app/2014/0321/395.html) 和[网易云音乐电视端的使用场景](https://www.52audio.com/archives/143202.html)。
- 设备分流参考 Android 的[窗口尺寸类别](https://developer.android.com/develop/ui/compose/layouts/adaptive/use-window-size-classes)、[折叠屏姿态](https://developer.android.com/develop/ui/compose/layouts/adaptive/foldables/make-your-app-fold-aware)、[电视导航抽屉](https://developer.android.com/design/ui/tv/guides/components/navigation-drawer)和[遥控器导航](https://developer.android.com/training/tv/get-started/navigation)。打包检查依据 [APK 拆分](https://developer.android.com/build/configure-apk-splits)和 [16 KB 页大小](https://developer.android.com/guide/practices/page-sizes)。
- 画中画行为参照 [Android 画中画](https://developer.android.com/develop/ui/compose/system/pip-enter)。Jellyfin 账号使用 [Android 密钥库](https://developer.android.com/reference/android/security/keystore/KeyGenParameterSpec.Builder) 保存，服务器证书使用 [Android TLS 信任管理](https://developer.android.com/privacy-and-security/security-ssl)。
- Spotify 收藏使用[账号曲库查询接口](https://developer.spotify.com/documentation/web-api/reference/check-library-contains)和[授权范围](https://developer.spotify.com/documentation/web-api/concepts/scopes)。账号恢复区分 [Android 密钥库临时故障](https://developer.android.com/reference/android/security/KeyStoreException)与[永久失效](https://developer.android.com/reference/android/security/keystore/KeyPermanentlyInvalidatedException)。
- 焦点通知模板按照[小米开发指南](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2131)查询。额外的歌词卡片遵循 [Android 通知权限](https://developer.android.com/develop/ui/compose/notifications/notification-permission) 和[通知渠道](https://developer.android.com/develop/ui/views/notifications/channels)。
- 系统媒体入口复用 [Media3 后台播放](https://developer.android.com/media/media3/session/background-playback)。是否提供锁屏按键、通知栏扩展动作及厂商附加界面取决于系统和用户授权，不注入系统进程。
