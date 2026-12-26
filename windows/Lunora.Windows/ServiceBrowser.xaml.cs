using Lunora.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.Web.WebView2.Core;

namespace Lunora.Desktop;

public sealed partial class ServiceBrowser : UserControl
{
    private WebView2? view;
    private Uri? target;

    public ServiceBrowser() => InitializeComponent();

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
            web.NewWindowRequested += (_, args) =>
            {
                args.Handled = true;
                if (view == control && args.IsUserInitiated && Uri.TryCreate(args.Uri, UriKind.Absolute, out var next)
                    && site.Allows(next)) web.Navigate(next.AbsoluteUri);
            };
            web.HistoryChanged += (_, _) => { if (view == control) BackButton.IsEnabled = web.CanGoBack; };
            web.NavigationCompleted += (_, args) =>
            {
                if (view != control) return;
                Busy.Visibility = Visibility.Collapsed;
                if (!args.IsSuccess && args.WebErrorStatus != CoreWebView2WebErrorStatus.OperationCanceled)
                    Error("官方页面暂时无法打开。可以刷新或改用系统浏览器。");
            };
#if LUNORA_SMOKE
            // Exercise real browser creation and page lifetime without opening a media website.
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
        if (view?.CanGoBack == true) view.GoBack();
    }

    private async void OpenExternal(object sender, RoutedEventArgs e)
    {
        if (target != null && !await Windows.System.Launcher.LaunchUriAsync(target))
            Error("系统未能打开浏览器。");
    }
}
