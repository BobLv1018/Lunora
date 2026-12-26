using System.Net;
using System.Net.Http.Json;
using System.Text.Json;

namespace Lunora.Core;

public sealed class JellyfinSession
{
    public required string Server { get; init; }
    public required string UserId { get; init; }
    public required string Name { get; init; }
    public required string AccessToken { get; init; }
    public required string DeviceId { get; init; }
}

// Use a dedicated, cookie-free client. Never include the account token in a URL or a Track.
public sealed class JellyfinClient : IDisposable
{
    public const string Prefix = "jellyfin:";
    private readonly HttpClient http;
    private readonly Uri server;
    private readonly string deviceId;
    private JellyfinSession? session;
    public JellyfinSession Session => session ?? throw new InvalidOperationException("Sign in first.");

    public JellyfinClient(string address, JellyfinSession? saved = null, HttpMessageHandler? handler = null)
    {
        if (!Uri.TryCreate(address.Trim(), UriKind.Absolute, out var uri) ||
            !(uri.Scheme == "https" || (uri.Scheme == "http" && uri.IsLoopback)) ||
            uri.UserInfo != "" || uri.Fragment != "" || uri.Query != "")
            throw new ArgumentException("请填写完整的 HTTPS 服务器地址。本机回环地址可使用 HTTP。");
        server = new Uri(uri.AbsoluteUri.TrimEnd('/') + "/");
        if (saved != null && (saved.Server != server.AbsoluteUri || !IsId(saved.UserId) ||
            !IsId(saved.DeviceId) || !IsId(saved.AccessToken))) throw new InvalidDataException();
        session = saved;
        deviceId = saved?.DeviceId ?? Guid.NewGuid().ToString("N");
        http = new HttpClient(handler ?? new HttpClientHandler { AllowAutoRedirect = false, UseCookies = false })
        {
            BaseAddress = server, Timeout = TimeSpan.FromSeconds(25), MaxResponseContentBufferSize = 8 * 1024 * 1024
        };
        http.DefaultRequestHeaders.Add("X-Emby-Authorization",
            $"MediaBrowser Client=\"Lunora\", Device=\"Windows\", DeviceId=\"{deviceId}\", Version=\"0.3.0\"");
        if (saved != null) http.DefaultRequestHeaders.Add("X-Emby-Token", saved.AccessToken);
    }

    private static bool IsId(string value) => value is { Length: > 0 and < 512 } &&
        value.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_' or '.');

    private static string Id(string path)
    {
        if (!path.StartsWith(Prefix, StringComparison.Ordinal) || !IsId(path[Prefix.Length..]))
            throw new ArgumentException("Invalid item.");
        return path[Prefix.Length..];
    }

    public async Task LoginAsync(string user, string password, CancellationToken token)
    {
        if (session != null) throw new InvalidOperationException();
        using var response = await http.PostAsJsonAsync("Users/AuthenticateByName",
            new { Username = user.Trim(), Pw = password }, token);
        response.EnsureSuccessStatusCode();
        using var doc = JsonDocument.Parse(await response.Content.ReadAsByteArrayAsync(token));
        var userInfo = doc.RootElement.Child("User");
        var key = doc.RootElement.Field("AccessToken");
        string id = userInfo.Field("Id");
        if (!IsId(id) || !IsId(key)) throw new InvalidDataException();
        session = new() { Server = server.AbsoluteUri, UserId = id, Name = userInfo.Field("Name"),
            AccessToken = key, DeviceId = deviceId };
        http.DefaultRequestHeaders.Add("X-Emby-Token", key);
    }

    public async Task<Track[]> LibraryAsync(CancellationToken token)
    {
        const int pageSize = 300;
        var rows = new Dictionary<string, Track>(StringComparer.OrdinalIgnoreCase);
        int offset = 0;
        while (true)
        {
            string url = $"Users/{Session.UserId}/Items?Recursive=true&IncludeItemTypes=Audio&EnableUserData=true" +
                $"&SortBy=DateCreated,SortName&SortOrder=Descending&StartIndex={offset}&Limit={pageSize}";
            using var response = await http.GetAsync(url, token);
            response.EnsureSuccessStatusCode();
            using var doc = JsonDocument.Parse(await response.Content.ReadAsByteArrayAsync(token));
            var items = doc.RootElement.Child("Items");
            if (items.ValueKind != JsonValueKind.Array) throw new InvalidDataException();
            int previous = rows.Count;
            foreach (var item in items.EnumerateArray())
            {
                var id = item.Field("Id");
                if (!IsId(id)) continue;
                var artists = item.Child("Artists");
                var artist = artists.ValueKind == JsonValueKind.Array
                    ? string.Join(" / ", artists.EnumerateArray().Select(a => a.ToString())) : item.Field("AlbumArtist");
                var data = item.Child("UserData");
                var played = DateTimeOffset.TryParse(data.Field("LastPlayedDate"), out var time)
                    ? time.ToUnixTimeMilliseconds() : 0;
                rows[id] = new(Prefix + id, item.Field("Name"), artist, item.Field("Album"),
                    item.Number("RunTimeTicks") / TimeSpan.TicksPerMillisecond,
                    data.Child("IsFavorite").ValueKind == JsonValueKind.True, played);
            }
            offset += items.GetArrayLength();
            if (items.GetArrayLength() == 0 || offset >= doc.RootElement.Number("TotalRecordCount")) break;
            if (rows.Count == previous) throw new InvalidDataException("Server did not advance the page.");
        }
        return rows.Values.ToArray();
    }

    public async Task SetFavoriteAsync(string path, bool value, CancellationToken token)
    {
        string route = $"Users/{Session.UserId}/FavoriteItems/{Id(path)}";
        using var response = value ? await http.PostAsync(route, null, token) : await http.DeleteAsync(route, token);
        response.EnsureSuccessStatusCode();
    }

    public async Task<byte[]> CoverAsync(string path, int size, CancellationToken token)
    {
        _ = Session;
        return await http.GetByteArrayAsync($"Items/{Id(path)}/Images/Primary?maxWidth={size}&quality=90", token);
    }

    public async Task<(Stream Data, string ContentType)> AudioAsync(string path, CancellationToken token)
    {
        _ = Session;
        var data = await JellyfinStream.OpenAsync(http, $"Audio/{Id(path)}/stream?Static=true", token);
        return (data, data.ContentType);
    }

    public async Task LogoutAsync(CancellationToken token)
    {
        using var response = await http.PostAsync("Sessions/Logout", null, token);
        response.EnsureSuccessStatusCode();
    }

    public void Dispose() => http.Dispose();
}
