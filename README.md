# Lunora

## 小米妙播多音箱

在播放器的设备面板展开「小米妙播」，逐台点选要加入的音箱。点选已连接的音箱可单独移出。两台及以上时，「全部音箱」把各台设置到相同的音量百分比，单台滑块只调对应设备。各设备的实际响度可能不同，建议先从低音量开始。组合播放需要系统互联服务及音箱支持，不能与 Lunora、DLNA 混编。


## 使用局域网秒播

在接收端的「设置 → 局域网秒播」打开允许连接，查看本机配对码。发送端从播放器的输出设备面板，或「设置 → 局域网秒播 → 搜索与投放」选择一台或多台附近的 Lunora。可按局域网 IP 查找。首次配对勾选记住设备后，后续选择同一设备即可免输重连。旧版本、密钥不可用或取消绑定后仍需配对。仅在可信网络使用，控制信息和音频不加密。

- **投送**由一台设备接手网易云歌曲与进度，使用接收端自己的播放权限，本机暂停。
- **投放**由发送端解码和控制，选中的接收端出声。
- **一起听**让本机也出声，接收端可暂停和切歌。音量区的总滑块只控制接收组，各设备滑块保留相对比例，不会修改系统音量。更改选中设备后再点模式应用，也可单独移出。网易云队列同步保留在「更多」中，各端自行调音量。

分组功能适用于 Lunora 设备，不合并小米妙播和 DLNA。设备、网络和蓝牙缓冲会造成时差。优先使用稳定的同一 Wi-Fi。


## 独立包名 0.10.35

指定 `-PlunoraPackage=com.kugou.android` 构建独立版。该包名与酷狗音乐冲突，默认仍用 `com.luna.music`。仅在包名与签名均一致时覆盖安装。公开下载见 [独立版发布页](https://github.com/BobLv1018/Lunora-Android/releases/tag/kugou-v0.10.35)，个人签名产物仅供本机使用。


### Android 公开发行版

[公开源码与安装说明](https://github.com/BobLv1018/Lunora-Android)单独维护。[0.10.34 正式版](https://github.com/BobLv1018/Lunora-Android/releases/tag/v0.10.34)仅提供 com.luna.music 的双 ARM 通用包。私有开发仓库继续走原同步流程。不要把私有分支、历史、工作目录或日常安装包推到公开仓库。公开版以独立目录、独立构建和公开版说明为准，使用 Google Material Icons Round，排除私有服务参数、受限 PV 及原字体。

GitHub 正式版沿用公开预览版证书。日常开发包也可使用同一包名，但签名可能不同。签名前核对来源、包名、版本和证书，升级失败时保留用户数据。发布附件只选公开仓库以分发参数构建且经过校验的 Release APK 和对应 SHA-256 文件。不要上传日常交付文件。


Lunora 包含 Android 音乐播放器和 [Windows 桌面版](windows/README.md)。两端分别构建，各自保留本地曲库。

## Windows 桌面版 0.3.1

在 Windows x64 上安装 .NET 10 SDK 或兼容的更新版 SDK。Windows 项目单独还原 WinUI、Windows App SDK 和 SQLite，无需安装 Android 工具链。在仓库根目录运行以下命令。

```powershell
dotnet build windows/Lunora.slnx -c Release
dotnet test windows/Lunora.Tests -c Release
dotnet run --project windows/Lunora.Windows -c Release
```

在「发现音乐」切换网易云音乐和 QQ 音乐，搜索歌曲、浏览排行榜并添加本机星标。「账号与服务」提供官方网页登录和个人 Jellyfin 服务器连接。官方网页使用 Microsoft Edge WebView2 运行时。本地文件和个人服务器音乐使用原生播放栏。查看[使用方法、环境、验证和打包说明](windows/README.md)。

## 开发接续 · 0.10.30

先阅读 [开发约定](AGENTS.md)、[架构](PROJECT_CONTEXT.md)、[进度](DEVELOPMENT_STATUS.md)、[任务](TODO.md) 和 [变更](CHANGELOG.md)。以项目根目录为工作目录。源码同步不包含用户手机上的数据、音乐或签名。

新电脑安装 Git、Node.js 22+、GitHub CLI 和 Gitleaks 8.30.1，将命令加入 PATH。先用有权限的账号登录，确认 Git 提交身份使用 GitHub 提供的 noreply 邮箱。私库首次同步成功后执行以下命令。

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

换机前确认推送成功、工作区干净且两端提交相同。脚本不在后台监视文件。尚未推送的提交可在检查后用 `node tools/sync.mjs push` 重试。已暂存但未提交时，检查 `git diff --cached`，执行 `node tools/sync.mjs audit`，确认后单独提交再 push。分叉时在原电脑保留全部改动，比较 `git log --left-right --oneline HEAD...origin/main` 后人工合并。不要强推。首次建仓仅在原始电脑执行 `node tools/sync.mjs setup`，只创建私库并按普通快进规则推送。

### 新设备配置

按下方「本地构建」安装工具。若需要对应的在线服务，按 `service-fields.properties` 的字段在根目录创建被忽略的 `secrets.properties`，通过受信任的私密渠道单独配置授权值。不要把值写进模板。缺少这些值时部分在线服务请求和依赖它们的测试可能失败。签名、可选 SDK、设备连接和本地 SDK 路径另行配置。不要从旧机器复制构建目录。

启动调试可在 Android Studio 打开根目录并运行 app。通用包、分端参数、签名和发布方式见下方说明。已安装应用请先核对包名和签名，调试签名与正式签名不可混用。

## 0.10.13

手机和平板在「设置 → 通用 → 导出配置」保存 JSON 文件。在另一个版本的欢迎页选择「导入配置」，核对来源和设置数量，确认后继续连接账号。已完成初始化也能从「设置 → 通用」导入。电视机可在外观选择步骤导入，或在设置中导入和导出，需要系统文件选择器。

配置包含已保存的外观、标签排列、玻璃参数、歌词、混音和音质等偏好。导入只替换文件包含的项目，保留其他本机设置。账号、登录凭据、权限、隐私选择、音源脚本、背景图片和曲库数据不随配置迁移。

默认构建使用 `com.kugou.android`。为原版生成同签名升级包时，向同一构建命令添加 `-PlunoraPackage=com.luna.music`，校验时传入 `-PackageId com.luna.music`。两次构建的输出路径相同，请在切换包名前另存产物。

一款使用 Kotlin、Jetpack Compose 和 AndroidX Media3 构建的 Android 音乐播放器。可浏览本地曲库、连接在线音乐服务、查看逐字和分声部歌词，并在播放器内查看部分蓝牙耳机的状态。在线内容、音质和收藏等能力取决于服务与账号权限。

## 0.10.1

- 修复大曲库中单首收藏或编辑引发的全量 JSON 重写。大曲库在第一次实际变更时切换到 SQLite，以后按变更保存。只打开旧版曲库不会触发数据转换。
- 本地标签写回在文件校验和曲库保存都完成后才清理备份。退出编辑页不再重复替换当前播放项。
- 播放器打开时在后台读取本地资料。保留歌词自动对齐所用的模型标识和识别来源标记。

## 0.10.0

[使用说明、多端架构与测试入口](docs/lunora-0.10.0.md)

- 共享播放队列、歌词和数据服务。通用包按窗口与设备选择手机、宽屏或电视界面，电视提供左侧折叠导航和全屏歌词。
- 切换音乐服务预取首屏数据，隔离不同账号的搜索、推荐与收藏状态。天气须手动选择城市。
- 可编辑曲库信息、封面及歌词，选择将支持的标签写回 MP3 或 FLAC 文件。
- 增加唱片样式、独立的深浅色背景和图标设置。改进底栏折射、手势中断处理及歌词时间同步。

## 0.9.100

本地文件没有同步歌词时，Lunora 会优先查找本机的同曲文件，核对歌名、歌手、专辑、版本标记和时长。两份录音时长相差超过 0.2 秒就不会互用歌词。匹配结果只用于播放，原文件、收藏和单曲校准保持独立。曲库尚未刷新时，播放器也会在已有读取权限范围内按歌名和时长查询系统媒体库。

歌词高亮、间奏倒计时和进度条共用播放时间。前奏中的作词、作曲等署名保留在原始歌词里，播放时从第一句演唱开始高亮。暂停、缓冲、变速、拖动和切歌时会重新核对进度。

## 0.9.99

本地歌曲优先沿用已导入的同步歌词或 MP3、FLAC 文件里的时间标签。在线逐字歌词只补充文字和时间均匹配的部分，保留本地换句和分唱位置。自动匹配会排除时长相差较大的同名版本。编辑歌曲资料时保留毫秒时间标签。

在「设置 → 歌词 → 本曲歌词」展开当前歌曲，可以单独指定词源，或将歌词提前、延后。每次调整 0.1 秒，范围为前后 5 秒。选择「归零」恢复时间，选择「跟随全局」恢复默认词源。电视端在「播放器设置 → 歌词」中调整。

## 0.9.98

在「设置 → 听歌识曲」可以训练本机识曲模型。模型读取已导入的本地曲库，对每首歌的前 10 分钟学习频谱特征，按已完成的歌曲保存进度。暂停后可续训，文件发生变化时需重新训练。模型仅保存在应用的私有目录，随时可以清除。识别优先匹配本机，再用在线指纹服务核对未命中的片段。开启「仅本机识别」可关闭识曲面板的在线回退。录音与系统音频采集均需用户操作和授权。

小窗和分屏按照可用窗口尺寸调整页面分栏、播放器封面、控制区和导航。窗口标题栏单独留出空间，较窄的音乐库和歌单详情采用单栏。

## 0.9.97

「设置 → 关于 Lunora」新增可搜索的功能指南。按主题展开查看使用方法，或点右上角搜索具体功能。部分主题末尾可直接打开相关设置，返回后继续阅读。账号权益、硬件支持和实验功能的使用条件会在对应条目中说明。

## 0.9.96

播放器的评论按钮选中时显示与歌词、队列一致的圆形高光。开启逐字歌词后，和声与译文跟随各自的时间高亮。只有整句时间的和声会按句内时长估算，原歌词和缓存保持不变。

## 0.9.95

点击妙播音箱后会先核实设备仍在线。对小米互联服务 18 使用带资源协商的连接接口。收到未连接状态时会等待后续回调，复查同一设备后最多重试一次。连接中可取消，只有系统确认连接成功后才显示已连接。

## 0.9.94

播放器的设备面板会同时搜索妙播和 DLNA，并列出系统提供的可选音箱。妙播报告设备丢失时，应用会在 12 秒内复查，刷新期间保留原有列表。支持 DLNA 的音箱在收到有效响应后即可显示，不用等待其他设备。搜索本身不会自动切换音频输出。

## 0.9.93

妙播搜索会读取系统已有的设备列表，并监听后续发现事件。首次未发现时自动重新搜索一次。支持 DLNA 的小爱音箱也可单独选择 DLNA 投放。

## 0.9.92

耳机控制页首次读取失败时会等待蓝牙通道释放并自动重试。重试期间上次读取的状态仅供查看，不重复发送设置指令。

## 0.9.91

- 逐字歌词按实际字形范围高亮，保留换行处的字母下伸笔画、重音和左右外伸部分。
- 液态玻璃在透明背景下按采样点的透明度混合颜色。限制长按拖动时玻璃与图标的形变幅度。

## 0.9.90

- 打开应用或从其他页面返回时，最近任务卡片会重新使用 Lunora 的名称和图标。
- 已授权附近设备时，开屏阶段会在后台读取受支持的已连接耳机。进入「设置 → 播放 → 产品信息」或播放器的设备面板可查看结果。首次读取会合并连续回报，重新连接期间已有数据只读。
- 断开连接、切换设备和读取超时时停用控制。重新确认设备状态后才允许修改设置。

## 使用说明

- [音乐服务与首页布局](docs/音乐服务主页.md)
- [耳机识别、兼容范围与验证步骤](docs/耳机控制.md)
- [液态玻璃和交互设置](docs/liquid-glass.md)
- [隐私政策](app/src/main/assets/legal/privacy-policy-zh-CN.md)

## 本地构建

构建需 JDK 17 或 21、Android SDK 37、NDK 29.0.14206865 和 CMake 3.22.1。项目提供 Gradle 9.6.1 Wrapper。运行含玻璃组件的 Robolectric 界面回归时使用 JDK 21 测试运行时，避免 JDK 17 加载高版本字节码失败。通过 Android Studio 配置 SDK 或设置 `ANDROID_HOME`。首次构建需要下载依赖和 ONNX Runtime。Apple Music 的可选组件见 [MusicKit 配置](app/libs/README.md)。

在项目根目录运行以下命令。Windows PowerShell 下将 `./gradlew` 换成 `.\gradlew.bat`。

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug -PlunoraTarget=auto
```

通用调试包输出至 `app/build/outputs/apk/debug/app-universal-debug.apk`。默认同时生成 arm64-v8a、armeabi-v7a、x86_64 三种架构的独立包。可按需选择 `-PlunoraTarget=mobile` 或 `-PlunoraTarget=tv`，用 `-PlunoraUniversal=false` 关闭通用包。最低系统版本为 Android 7.0。单元测试使用本仓库 [plugin-sdk](plugin-sdk) 目录内的协议样例，无需克隆上游项目。在线服务实测需单独运行。

### 真机性能验证

在 `:app:assembleDebug` 后加 `-PlanyinOptimizedInstall=true`，沿用本机调试签名，生成关闭 debuggable 的安装包。此选项不启用 R8。对照测试时保持 ABI、版本和签名相同，覆盖安装前核对设备型号、包名和旧包证书。

需要测试 ART 全量编译时，在已确认的目标设备安装完成后执行以下命令。将占位符替换成实际值，仅操作该应用。

```sh
adb -s <serial> shell cmd package compile -f -m speed <package>
adb -s <serial> shell pm art dump <package>
```

在提供 ART 状态查询的设备上核对主 ABI 的 `status`。命令返回 Success 仍可能只得到 `verify`。重新安装后需要重新核验。帧耗时和启动速度需用相同操作单独测量。

## 签名与发布

从 0.10.12 起，默认安装包名为 `com.kugou.android`，应用名称仍为 Lunora。旧包 `com.luna.music` 无法直接升级到这个包名，两个应用的数据独立。若设备已有其他签名的 `com.kugou.android`，请保留原应用，避免卸载导致数据丢失。后续原位升级需沿用相同包名和签名，并递增版本号。

在本机的 `~/.gradle/gradle.properties` 或项目根目录的私有 `keystore.properties` 中配置 `meloxReleaseStoreFile`、`meloxReleaseStorePassword`、`meloxReleaseKeyAlias` 和 `meloxReleaseKeyPassword`。发布构建使用 `./gradlew :app:assembleRelease -PlanyinSplits=arm64-v8a`。密钥、密码、设备日志和构建产物均不应提交。详见[发布检查](docs/发布检查.md)。

## 来源与许可

Lunora 基于 [MeloX Android](https://github.com/MeloX-Third/MeloX-Android) 修改，保留上游包命名空间和部分配置键以兼容升级。项目沿用 [GNU GPLv3](LICENSE)。第三方材料的来源与许可见[随包声明](app/src/main/assets/licenses)、[其他声明](app/src/main/assets/legal)及对应源文件。插件协议测试所用的两份样例和清单规则来自上游 `plugin-sdk`。
