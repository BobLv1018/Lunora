using System.Net;
using Lunora.Core;
using Lunora.Desktop.Services;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace Lunora.Desktop;

public sealed partial class MainWindow
{
    private readonly string profileDir;
    private readonly AccountVault vault;
    private JellyfinClient? jellyfin;
    private Dictionary<string, Track> remote = new(StringComparer.OrdinalIgnoreCase);
    private CancellationTokenSource? serverOps;
    private bool hasSavedSession;
    private readonly HashSet<MusicSite> online = [];

    private void UpdateWebsite(MusicSite site, bool connected)
    {
        if (closed || !(connected ? online.Add(site) : online.Remove(site))) return;
        var button = site == MusicSite.NetEase ? CloudLogin : QQLogin;
        button.Content = connected ? "已登录 · 我的音乐" : "登录 / 我的音乐";
        ShowServer();
        if (connected) Notify($"{site.Name()}已登录，可在官方页面访问我的音乐。", InfoBarSeverity.Success);
    }

    private void AccountsClick(object sender, RoutedEventArgs e) => Navigate("Accounts");

    private void SignInOfficial(object sender, RoutedEventArgs e)
    {
        var provider = Enum.Parse<MusicSite>((string)((Button)sender).Tag);
        OpenOfficial(provider, provider.Profile());
    }

    private async void ClearOfficial(object sender, RoutedEventArgs e)
    {
        var button = (Button)sender;
        var provider = Enum.Parse<MusicSite>((string)button.Tag);
        if (!await Confirm($"清除{provider.Name()}登录数据？",
            "仅清除此设备上 Lunora 内置浏览器的该平台登录状态、网站数据与缓存。", "清除")) return;
        button.IsEnabled = false;
        try
        {
            if (officialSite == provider) CloseSite();
            await Web.ClearAsync(provider, profileDir);
            UpdateWebsite(provider, false);
            Notify($"已清除{provider.Name()}在此应用中的登录数据。", InfoBarSeverity.Success);
        }
        catch (Exception) { Notify("清除失败，请关闭该平台的页面后重试。", InfoBarSeverity.Error); }
        finally { button.IsEnabled = true; }
    }

    private void ShowServer()
    {
        bool busy = serverOps != null;
        var session = jellyfin?.Session;
        ConnectButton.IsEnabled = Disconnect.IsEnabled = Reload.IsEnabled = !busy;
        ServerLoading.Visibility = Show(busy);
        ConnectButton.Content = session != null ? "浏览音乐库" : "连接服务器";
        Disconnect.Visibility = Show(session != null || hasSavedSession);
        Disconnect.Content = session != null ? "退出登录" : "移除登录记录";
        AccountName.Text = session?.Name ?? "我的音乐账号";
        AccountHint.Text = session == null ? "登录音乐平台，或连接个人媒体服务器。" :
            $"已连接 Jellyfin  ·  {new Uri(session.Server).Host}";
        ServerCard.Description = session != null ? $"{session.Name}  ·  {remote.Count} 首歌曲" :
            "连接自己的服务器，使用本机播放栏收听";
        HeaderAvatar.DisplayName = AccountAvatar.DisplayName = session?.Name ?? "";
        HeaderAccount.Text = session?.Name ?? (online.Count > 0 ? "已登录" : "登录");
        if (online.Count > 0)
        {
            string services = string.Join("、", online.Select(s => s.Name()));
            AccountHint.Text = session == null ? $"已登录 {services}" : $"{AccountHint.Text}  ·  {services}";
        }
    }

    private async Task RestoreAccount()
    {
        hasSavedSession = true;
        await RunServer(async token =>
        {
            var previous = await vault.LoadAsync();
            hasSavedSession = previous != null;
            if (previous == null || token.IsCancellationRequested) return;
            await SignIn(new JellyfinClient(previous.Server, previous), null, null, true, token);
        });
    }

    private async void ConnectClick(object sender, RoutedEventArgs args)
    {
        if (jellyfin != null) { Navigate("Server"); return; }
        var server = new TextBox { Header = "服务器地址", PlaceholderText = "https://music.example.com", MaxLength = 512 };
        var user = new TextBox { Header = "用户名", MaxLength = 128 };
        var password = new PasswordBox { Header = "密码", MaxLength = 512 };
        var remember = new CheckBox { Content = "在这台电脑上保持登录" };
        var dialog = new ContentDialog
        {
            XamlRoot = Root.XamlRoot, RequestedTheme = Root.ActualTheme, Title = "连接 Jellyfin",
            PrimaryButtonText = "登录", CloseButtonText = "取消", IsPrimaryButtonEnabled = false,
            Content = new StackPanel
            {
                Spacing = 12, Children = { server, user, password, remember, new TextBlock
                {
                    Text = "只连接你信任的服务器。保持登录时，Windows 会为当前用户保护会话令牌，Lunora 不保存密码。",
                    TextWrapping = TextWrapping.Wrap, Style = (Style)Application.Current.Resources["CaptionTextBlockStyle"]
                }}
            }
        };
        void Validate(object s, TextChangedEventArgs e) => dialog.IsPrimaryButtonEnabled =
            !string.IsNullOrWhiteSpace(server.Text) && !string.IsNullOrWhiteSpace(user.Text);
        user.TextChanged += Validate;
        server.TextChanged += Validate;
        if (await dialog.ShowAsync() != ContentDialogResult.Primary) { password.Password = ""; return; }
        try
        {
            await RunServer(async token =>
            {
                await SignIn(new JellyfinClient(server.Text), user.Text, password.Password, remember.IsChecked == true, token);
                if (!closed && section == "Accounts") Navigate("Server");
            });
        }
        finally { password.Password = ""; }
    }

    private async Task SignIn(JellyfinClient client, string? name, string? password, bool remember, CancellationToken token)
    {
        try
        {
            if (name != null) await client.LoginAsync(name, password ?? "", token);
            var data = await client.LibraryAsync(token);
            token.ThrowIfCancellationRequested();
            if (name != null)
            {
                if (remember) await vault.SaveAsync(client.Session);
                else vault.Clear();
            }
            token.ThrowIfCancellationRequested();
            jellyfin = client;
            ServerFilter.SelectedIndex = 0;
            hasSavedSession = remember;
            remote = data.ToDictionary(t => t.Path, StringComparer.OrdinalIgnoreCase);
        }
        catch { client.Dispose(); throw; }
    }

    private async Task RunServer(Func<CancellationToken, Task> work)
    {
        if (serverOps != null || closed) return;
        using var cancel = new CancellationTokenSource();
        serverOps = cancel;
        ShowServer();
        try { await work(cancel.Token); }
        catch (OperationCanceledException) when (cancel.IsCancellationRequested) { }
        catch (HttpRequestException e) when (e.StatusCode is HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden)
        {
            if (!closed && e.StatusCode == HttpStatusCode.Unauthorized && jellyfin != null)
            {
                jellyfin.Dispose();
                jellyfin = null;
                remote.Clear();
                PruneQueue();
                if (section is "Server" or "ServerSearch") Navigate("Accounts", false);
                Refresh();
            }
            Notify("Jellyfin 登录失败或已过期。请在账号与服务中检查登录信息和账号权限。", InfoBarSeverity.Warning);
        }
        catch (ArgumentException) { Notify("请填写完整的 HTTPS 服务器地址，不要包含密码或查询参数。", InfoBarSeverity.Warning); }
        catch (Exception) { Notify("无法连接 Jellyfin，请检查服务器地址、网络、证书及访问权限。", InfoBarSeverity.Error); }
        finally
        {
            serverOps = null;
            if (!closed) ShowServer();
        }
    }

    private async void ReloadServer()
    {
        if (jellyfin == null) return;
        await RunServer(async token =>
        {
            var result = await jellyfin.LibraryAsync(token);
            if (closed) return;
            remote = result.ToDictionary(t => t.Path, StringComparer.OrdinalIgnoreCase);
            PruneQueue();
            Refresh();
        });
    }

    private void PruneQueue()
    {
        var previous = player.Queue.Current;
        foreach (var path in player.Queue.Items.Where(p => Lookup(p) == null).ToArray())
            player.Queue.Remove(path);
        if (previous != player.Queue.Current) { player.Stop(); UpdateCurrent(); }
    }

    private async void DisconnectClick(object sender, RoutedEventArgs e)
    {
        if (!await Confirm("退出 Jellyfin？", "将移除本机登录状态和队列中的服务器歌曲。服务器上的音乐和收藏会保留。", "退出")) return;
        await RunServer(async token =>
        {
            vault.Clear();
            hasSavedSession = false;
            using var client = jellyfin;
            jellyfin = null;
            remote.Clear();
            PruneQueue();
            history.Clear();
            CaptionBar.IsBackButtonEnabled = false;
            ShowServer();
            if (client == null) return;
            try { await client.LogoutAsync(token); }
            catch (Exception) { Notify("已移除本机登录状态，但服务器未确认注销。", InfoBarSeverity.Warning); }
        });
    }

    private async void FavoriteRemote(Track track)
    {
        var client = jellyfin;
        if (client == null || !remote.TryGetValue(track.Path, out var item)) return;
        if (!await Confirm(item.Favorite ? "从 Jellyfin 喜欢中移除？" : "添加到 Jellyfin 喜欢？",
            $"此操作会更新服务器上《{item.Title}》的收藏状态。", "确认")) return;
        if (client != jellyfin || closed) return;
        try
        {
            await client.SetFavoriteAsync(track.Path, !item.Favorite, CancellationToken.None);
            if (closed || client != jellyfin || !remote.ContainsKey(track.Path)) return;
            remote[track.Path] = remote[track.Path] with { Favorite = !item.Favorite };
            Dock.Update(CurrentTrack, Artwork.Source);
            Refresh();
        }
        catch (Exception) { Notify("Jellyfin 未确认更新，请刷新音乐库后查看。", InfoBarSeverity.Warning); }
    }
}
