using System.Net;
using System.Text.Json;

namespace Lunora.Core;

public enum MusicSite { NetEase, QQ }

public static class MusicSites
{
    public static string Name(this MusicSite site) => site == MusicSite.NetEase ? "网易云音乐" : "QQ 音乐";
    public static Uri Profile(this MusicSite site) => new(site == MusicSite.NetEase
        ? "https://music.163.com/#/my" : "https://y.qq.com/n/ryqq/profile");

    public static bool Allows(this MusicSite site, Uri url) =>
        url.IsAbsoluteUri && url.Scheme == Uri.UriSchemeHttps && url.IsDefaultPort && url.UserInfo.Length == 0 &&
        (site == MusicSite.NetEase
            ? Domain(url, "music.163.com") || Domain(url, "reg.163.com") || Domain(url, "dl.reg.163.com") ||
              Domain(url, "passport.163.com") || Domain(url, "login.163.com") || Domain(url, "open.weixin.qq.com")
            : Domain(url, "y.qq.com") || Domain(url, "ptlogin2.qq.com") || Domain(url, "graph.qq.com") ||
              Domain(url, "open.weixin.qq.com") || Domain(url, "open.qq.com") || Domain(url, "xui.ptlogin2.qq.com"));

    internal static bool Domain(Uri url, string host) => url.IdnHost == host ||
        url.IdnHost.EndsWith("." + host, StringComparison.OrdinalIgnoreCase);
}

public sealed record CatalogItem(MusicSite Site, string Id, string Title, string Artist, string Album,
    string Cover, long DurationMs, bool IsPlaylist = false)
{
    public string Key => $"{Site}/{(IsPlaylist ? "list" : "song")}/{Id}";
    public string SourceName => Site.Name();
    public int Rank { get; init; }
    public string Duration => DurationMs > 0 ? Track.FormatTime(DurationMs) : "";
    public string Description => IsPlaylist ? $"{SourceName}  ·  歌单  ·  {Artist}" :
        string.IsNullOrWhiteSpace(Album) ? Artist : $"{Artist}  ·  {Album}";

    public Uri OfficialPage => new(Site == MusicSite.NetEase
        ? $"https://music.163.com/#/{(IsPlaylist ? "playlist" : "song")}?id={Uri.EscapeDataString(Id)}"
        : $"https://y.qq.com/n/ryqq/songDetail/{Uri.EscapeDataString(Id)}");
}

// Only public catalogue metadata is requested here. Website sessions never enter this client.
public sealed class MusicCatalog(HttpClient client)
{
    public static readonly string[] ChartNames = ["热歌榜", "新歌榜", "飙升榜", "原创榜"];
    private static readonly int[] NetEaseCharts = [3778678, 3779629, 19723756, 2884035];
    private static readonly int[] QQCharts = [26, 27, 62, 52];

    public Task<IReadOnlyList<CatalogItem>> ChartAsync(MusicSite site, int index, CancellationToken token)
    {
        if (index < 0 || index >= NetEaseCharts.Length) throw new ArgumentOutOfRangeException(nameof(index));
        return site == MusicSite.NetEase
            ? PlaylistAsync(NetEaseCharts[index].ToString(), token)
            : Read($"https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg?topid={QQCharts[index]}&format=json",
                site, false, token);
    }

    public Task<IReadOnlyList<CatalogItem>> PlaylistAsync(string id, CancellationToken token)
    {
        if (id.Length is < 1 or > 20 || !id.All(char.IsAsciiDigit)) throw new ArgumentException(nameof(id));
        return Read($"https://music.163.com/api/v6/playlist/detail?id={id}&n=100&s=0", MusicSite.NetEase, false, token);
    }

    public Task<IReadOnlyList<CatalogItem>> PlaylistsAsync(string category, CancellationToken token) =>
        Read($"https://music.163.com/api/playlist/list?cat={Uri.EscapeDataString(category)}&order=hot&offset=0&limit=30",
            MusicSite.NetEase, true, token);

    public Task<IReadOnlyList<CatalogItem>> SearchAsync(MusicSite site, string text, CancellationToken token)
    {
        var query = Uri.EscapeDataString(text.Trim());
        return Read(site == MusicSite.NetEase
            ? $"https://music.163.com/api/search/get?s={query}&type=1&limit=50&offset=0"
            : $"https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=50&w={query}&format=json",
            site, false, token);
    }

    private async Task<IReadOnlyList<CatalogItem>> Read(string url, MusicSite site, bool playlists, CancellationToken token)
    {
        using var response = await client.GetAsync(url, token);
        response.EnsureSuccessStatusCode();
        using var doc = JsonDocument.Parse(await response.Content.ReadAsByteArrayAsync(token));
        var root = doc.RootElement;
        if (root.Field("code") != (site == MusicSite.NetEase ? "200" : "0"))
            throw new InvalidDataException("Catalog unavailable.");

        var list = playlists ? root.Child("playlists") : site == MusicSite.NetEase
            ? root.Child("playlist").Child("tracks").Or(root.Child("result").Child("songs"))
            : root.Child("songlist").Or(root.Child("data").Child("song").Child("list"));

        if (list.ValueKind != JsonValueKind.Array)
        {
            if (root.Child("result").Field("songCount") == "0") return [];
            throw new InvalidDataException("Missing catalog items.");
        }
        var records = new List<CatalogItem>();
        foreach (var row in list.EnumerateArray().Take(100))
        {
            var song = row.Child("data").Or(row);
            var id = song.Field(site == MusicSite.QQ ? "songmid" : "id");
            string title = song.Field(site == MusicSite.QQ ? "songname" : "name");
            if (id.Length is < 1 or > 48 || !id.All(char.IsAsciiLetterOrDigit) || title.Length == 0) continue;
            if (playlists)
            {
                if (id.Length > 20 || !id.All(char.IsAsciiDigit)) continue;
                records.Add(new(site, id, title, $"{song.Number("trackCount")} 首歌曲", "",
                    Artwork(song.Field("coverImgUrl")), 0, true));
                continue;
            }
            var album = song.Child("al").Or(song.Child("album"));
            var performers = song.Child("ar").Or(song.Child("artists")).Or(song.Child("singer"));
            string artist = performers.ValueKind == JsonValueKind.Array
                ? string.Join(" / ", performers.EnumerateArray().Select(a => a.Field("name"))) : "";
            string mid = song.Field("albummid");
            bool qq = site == MusicSite.QQ;
            var picture = qq && mid.Length is > 0 and < 48 && mid.All(char.IsAsciiLetterOrDigit)
                ? $"https://y.gtimg.cn/music/photo_new/T002R300x300M000{mid}.jpg" : Artwork(album.Field("picUrl"));
            long duration = qq ? song.Number("interval") * 1000 : song.Child("dt").Or(song.Child("duration")).Number();
            records.Add(new(site, id, WebUtility.HtmlDecode(title), WebUtility.HtmlDecode(artist),
                qq ? WebUtility.HtmlDecode(song.Field("albumname")) : album.Field("name"), picture,
                Math.Clamp(duration, 0, 86400000)));
        }
        return records.DistinctBy(x => x.Key).ToArray();
    }

    private static string Artwork(string value)
    {
        if (!Uri.TryCreate(value, UriKind.Absolute, out var url) || url.Scheme is not ("http" or "https") ||
            !url.IsDefaultPort || url.UserInfo.Length > 0 || !MusicSites.Domain(url, "music.126.net")) return "";
        return new UriBuilder(url) { Scheme = Uri.UriSchemeHttps, Port = -1, Query = "param=400y400" }.Uri.AbsoluteUri;
    }
}

internal static class JsonFields
{
    internal static JsonElement Child(this JsonElement node, string name) =>
        node.ValueKind == JsonValueKind.Object && node.TryGetProperty(name, out var value) ? value : default;
    internal static JsonElement Or(this JsonElement node, JsonElement fallback) =>
        node.ValueKind is JsonValueKind.Undefined or JsonValueKind.Null ? fallback : node;
    internal static string Field(this JsonElement node, string name) => node.Child(name).ToString().Trim();
    internal static long Number(this JsonElement node, string name) => node.Child(name).Number();
    internal static long Number(this JsonElement node) => node.ValueKind == JsonValueKind.Number &&
        node.TryGetInt64(out long value) ? value : 0;
}
