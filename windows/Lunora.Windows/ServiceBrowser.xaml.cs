using Lunora.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.Web.WebView2.Core;

namespace Lunora.Desktop;

public sealed partial class ServiceBrowser : UserControl
{
    private WebView2? view;
    private Uri? target;
    private WebView2? popup;
    private readonly DispatcherTimer watcher = new() { Interval = TimeSpan.FromMilliseconds(1500) };
    private bool reading;
    private int signedOutSamples;
    internal event Action<MusicSite, bool>? SessionChanged;

    public ServiceBrowser()
    {
        InitializeComponent();
        watcher.Tick += async (_, _) =>
        {
            if (view?.CoreWebView2 is { } core) await CheckSession(core);
        };
    }

    // Observe only the sign-in controls in the top-level music site. Nothing
    // from the login iframe, cookies, page storage or account profile crosses over.
    private const string CheckHeader = """
        (() => {
          const cloud = location.origin === 'https://music.163.com';
          if (!cloud && location.origin !== 'https://y.qq.com') return 0;
          const root = document.querySelector(cloud ? '#g-topbar .m-tophead' : '.mod_top_login');
          if (!root) return 0;
          const visible = e => e && e.getClientRects().length && getComputedStyle(e).visibility !== 'hidden';
          const link = root.querySelector(cloud ? 'a.link, a[data-action="login"], .login' : '.top_login__link');
          if (visible(link) && /^登录$/.test(link.innerText.trim())) return -1;
          const pic = root.querySelector(cloud ? '.head img, a[href*="/user/home"] img, img.j-uflag' :
            '.top_login__cover, .top_login__user img, .top_login__link img, .top_login__avatar');
          if (visible(pic) || root.querySelector('[data-action="logout"], .top_login__logout')) return 1;
          return 0;
        })()
        """;

    private async Task CheckSession(CoreWebView2 core)
    {
        var source = core.Source;
        if (reading || !Uri.TryCreate(source, UriKind.Absolute, out var page)) return;
        var site = page.Host == "music.163.com" ? MusicSite.NetEase : MusicSite.QQ;
        if (page.GetLeftPart(UriPartial.Authority) != site.Profile().GetLeftPart(UriPartial.Authority)) return;
        reading = true;
        try
        {
            var state = await core.ExecuteScriptAsync(CheckHeader);
            if (view?.CoreWebView2 != core || core.Source != source) return;
            signedOutSamples = state == "-1" ? signedOutSamples + 1 : 0;
            if (state == "1" || signedOutSamples == 3) SessionChanged?.Invoke(site, state == "1");
        }
        catch (Exception) { /* Navigation can dispose the script context. */ }
        finally { reading = false; }
    }

    private void ClosePopup()
    {
        if (popup is not { } child) return;
        popup = null;
        Surface.Children.Remove(child);
        child.Close();
        CloseLogin.Visibility = Visibility.Collapsed;
    }

    private void DismissLogin(object sender, RoutedEventArgs e) => ClosePopup();

    internal Uri? Address => target;
    internal event Action? CloseRequested;
    private void CloseClick(object sender, RoutedEventArgs e) => CloseRequested?.Invoke();

    private static async Task Initialize(WebView2 control, MusicSite site, string directory)
    {
        var options = new CoreWebView2EnvironmentOptions { AdditionalBrowserArguments = "--autoplay-policy=user-gesture-required" };
        var environment = await CoreWebView2Environment.CreateWithOptionsAsync(null,
            Path.Combine(directory, "Web", site.ToString()), options);
        await control.EnsureCoreWebView2Async(environment);
        var core = control.CoreWebView2;
        Restrict(core);
    }

    private static void Restrict(CoreWebView2 core)
    {
        core.Settings.AreHostObjectsAllowed = false;
        core.Settings.IsWebMessageEnabled = false;
        core.Settings.IsPasswordAutosaveEnabled = false;
        core.Settings.IsGeneralAutofillEnabled = false;
        core.PermissionRequested += (_, e) => e.State = CoreWebView2PermissionState.Deny;
        core.DownloadStarting += (_, e) => e.Cancel = true;
        core.LaunchingExternalUriScheme += (_, e) => e.Cancel = true;
    }

    internal async Task OpenAsync(MusicSite site, Uri url, string directory)
    {
        ClosePage();
        if (!site.Allows(url)) return;
        target = url;
        Origin.Text = url.IdnHost;
        Busy.Visibility = Visibility.Visible;
        Warning.IsOpen = false;
        var control = new WebView2();
        view = control;
        Surface.Children.Add(control);
        try
        {
            await Initialize(control, site, directory);
            if (view != control) return;
            var web = control.CoreWebView2;
            web.NavigationStarting += (_, args) =>
            {
                if (view != control || !Uri.TryCreate(args.Uri, UriKind.Absolute, out var next) || !site.Allows(next))
                {
                    args.Cancel = true;
                    if (view == control) Error("已拦截非该平台的跳转。需要其他登录方式时可在浏览器中打开。");
                    return;
                }
                Origin.Text = next.IdnHost;
                Busy.Visibility = Visibility.Visible;
            };
            web.NewWindowRequested += async (_, args) =>
            {
                args.Handled = true;
                if (view != control || !args.IsUserInitiated || popup != null ||
                    !Uri.TryCreate(args.Uri, UriKind.Absolute, out var next) ||
                    (!site.Allows(next) && args.Uri != "about:blank")) return;
                var deferral = args.GetDeferral();
                var child = popup = new WebView2();
                Surface.Children.Add(child);
                CloseLogin.Visibility = Visibility.Visible;
                try
                {
                    await child.EnsureCoreWebView2Async(web.Environment);
                    if (popup != child || view != control) return;
                    var login = child.CoreWebView2;
                    Restrict(login);
                    login.NavigationStarting += (_, nav) => nav.Cancel = nav.Uri != "about:blank" &&
                        (!Uri.TryCreate(nav.Uri, UriKind.Absolute, out var uri) || !site.Allows(uri));
                    login.NewWindowRequested += (_, request) => request.Handled = true;
                    login.WindowCloseRequested += (_, _) => { if (popup == child) ClosePopup(); };
                    args.NewWindow = login;
                }
                catch (Exception)
                {
                    if (popup == child) { ClosePopup(); Error("登录窗口打开失败，请重试。"); }
                }
                finally { deferral.Complete(); }
            };
            web.HistoryChanged += (_, _) => { if (view == control) BackButton.IsEnabled = web.CanGoBack; };
            web.NavigationCompleted += (_, args) =>
            {
                if (view != control) return;
                if (args.IsSuccess) watcher.Start();
                Busy.Visibility = Visibility.Collapsed;
                if (!args.IsSuccess && args.WebErrorStatus != CoreWebView2WebErrorStatus.OperationCanceled)
                    Error("官方页面暂时无法打开。可以刷新或改用系统浏览器。");
            };
#if LUNORA_SMOKE
            web.AddWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All);
            web.WebResourceRequested += (_, request) =>
            {
                var html = site == MusicSite.NetEase
                    ? "<div id=g-topbar><div class=m-tophead></div></div>"
                    : "<span class=mod_top_login></span>";
                var data = new MemoryStream(System.Text.Encoding.UTF8.GetBytes(html));
                request.Response = web.Environment.CreateWebResourceResponse(data.AsRandomAccessStream(), 200, "OK", "Content-Type: text/html");
            };
            var ready = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
            web.NavigationCompleted += (_, nav) => ready.TrySetResult(nav.IsSuccess);
            web.Navigate(url.AbsoluteUri);
            if (!await ready.Task.WaitAsync(TimeSpan.FromSeconds(8))) throw new InvalidOperationException("Test page unavailable.");
            Busy.Visibility = Visibility.Collapsed;
#else
            web.Navigate(url.AbsoluteUri);
#endif
        }
        catch (Exception)
        {
            if (view == control) Error("无法启动内置浏览器。请检查 Microsoft Edge WebView2 运行时。");
#if LUNORA_SMOKE
            throw;
#endif
        }
    }

#if LUNORA_SMOKE
    internal async Task SimulateHeader(bool connected)
    {
        var core = view!.CoreWebView2;
        await core.ExecuteScriptAsync(connected
            ? "document.querySelector('.m-tophead,.mod_top_login').innerHTML='<div class=head><img class=top_login__cover width=32 height=32></div>'"
            : "document.querySelector('.m-tophead,.mod_top_login').innerHTML='<a class=\"link top_login__link\">登录</a>'");
    }
#endif

    internal async Task ClearAsync(MusicSite site, string directory)
    {
        var control = new WebView2();
        Surface.Children.Add(control);
        try
        {
            await Initialize(control, site, directory);
            await control.CoreWebView2.Profile.ClearBrowsingDataAsync();
        }
        finally { Surface.Children.Remove(control); control.Close(); }
    }

    internal void ClosePage()
    {
        watcher.Stop();
        signedOutSamples = 0;
        ClosePopup();
        var old = view;
        view = null;
        target = null;
        if (old != null) { Surface.Children.Remove(old); old.Close(); }
        BackButton.IsEnabled = false;
    }

    private void Error(string text)
    {
        Warning.Message = text;
        Warning.IsOpen = true;
        Busy.Visibility = Visibility.Collapsed;
    }

    private void RefreshClick(object sender, RoutedEventArgs e)
    {
        Warning.IsOpen = false;
        view?.CoreWebView2?.Reload();
    }

    private void BackClick(object sender, RoutedEventArgs e)
    {
        if (popup != null) { ClosePopup(); return; }
        if (view?.CanGoBack == true) view.GoBack();
    }

    private async void OpenExternal(object sender, RoutedEventArgs e)
    {
        if (target != null && !await Windows.System.Launcher.LaunchUriAsync(target))
            Error("系统未能打开浏览器。");
    }
}
