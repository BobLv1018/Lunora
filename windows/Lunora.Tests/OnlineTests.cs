using System.Net;
using System.Net.Http.Headers;
using System.Text;
using Lunora.Core;
using Xunit;

namespace Lunora.Tests;

public sealed class OnlineTests
{
    private sealed class Handler(Func<HttpRequestMessage, HttpResponseMessage> invoke) : HttpMessageHandler
    {
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken token)
        {
            token.ThrowIfCancellationRequested();
            return Task.FromResult(invoke(request));
        }
    }

    private static HttpResponseMessage Json(string value) => new(HttpStatusCode.OK)
        { Content = new StringContent(value, Encoding.UTF8, "application/json") };

    [Theory]
    [InlineData("http://music.163.com/song?id=2", false)]
    [InlineData("https://music.163.com.evil.invalid/", false)]
    [InlineData("https://music.163.com/#/my", true)]
    [InlineData("https://music.163.com:8800/", false)]
    [InlineData("https://music.163.com@evil.invalid/", false)]
    [InlineData("https://y.qq.com/", false)]
    [InlineData("file:///example/", false)]
    public void WebsiteNavigationStaysWithinProvider(string url, bool allowed) =>
        Assert.Equal(allowed, MusicSite.NetEase.Allows(new Uri(url)));

    [Fact]
    public async Task ParsesMetadataAndNeverPassesArbitraryArtworkHosts()
    {
        using var http = new HttpClient(new Handler(r =>
        {
            Assert.Equal("music.163.com", r.RequestUri!.Host);
            return Json("""
                {"code":200,"playlist":{"tracks":[
                  {"id":321,"name":"A","al":{"name":"B","picUrl":"http://p1.music.126.net/a.jpg"},"ar":[{"name":"C"}],"dt":65000},
                  {"id":456,"name":"D","al":{"picUrl":"https://invalid.example/cover"},"ar":[]},
                  {"id":"#!/bad","name":"malformed"}]}}
                """);
        }));
        var songs = await new MusicCatalog(http).ChartAsync(MusicSite.NetEase, 0, default);
        Assert.Equal(2, songs.Count);
        Assert.Equal("C", songs[0].Artist);
        Assert.Equal("1:05", songs[0].Duration);
        Assert.StartsWith("https://p1.music.126.net/", songs[0].Cover);
        Assert.Equal("", songs[1].Cover);
        Assert.True(songs.All(s => s.Site.Allows(s.OfficialPage)));
    }

    [Fact]
    public async Task PlaylistsValidateIdsAndKeepTheOfficialLinkDistinctFromSongs()
    {
        using var http = new HttpClient(new Handler(r =>
        {
            Assert.Contains("cat=a%26b", r.RequestUri!.Query);
            return Json("""
                {"code":200,"playlists":[{"id":123,"name":"Test","trackCount":32},
                    {"id":"letters","name":"Rejected"}]}
                """);
        }));
        var list = Assert.Single(await new MusicCatalog(http).PlaylistsAsync("a&b", default));
        Assert.True(list.IsPlaylist);
        Assert.Equal("#/playlist?id=123", list.OfficialPage.Fragment);
        Assert.NotEqual(list.Key, (list with { IsPlaylist = false }).Key);
    }

    [Fact]
    public async Task SearchEscapesTermsAndUsesDifferentIdsForDifferentSites()
    {
        using var http = new HttpClient(new Handler(r =>
        {
            Assert.Contains("a%26b", r.RequestUri!.Query);
            Assert.Null(r.Headers.Authorization);
            return r.RequestUri.Host == "c.y.qq.com"
                ? Json("""{"code":0,"data":{"song":{"list":[{"songmid":"123","songname":"A","interval":7,"singer":[{"name":"B"}]}]}}}""")
                : Json("""{"code":200,"result":{"songs":[{"id":123,"name":"A","artists":[{"name":"B"}],"duration":7000}]}}""");
        }));
        var catalog = new MusicCatalog(http);
        var qq = Assert.Single(await catalog.SearchAsync(MusicSite.QQ, "a&b", default));
        var cloud = Assert.Single(await catalog.SearchAsync(MusicSite.NetEase, "a&b", default));
        Assert.NotEqual(qq.Key, cloud.Key);
        Assert.Equal(qq.Duration, cloud.Duration);
        Assert.Equal(qq.Artist, cloud.Artist);
        Assert.True(MusicSite.QQ.Allows(qq.OfficialPage));
    }

    [Fact]
    public async Task HandlesEmptyAndRejectedRequestsWithoutInventingMusic()
    {
        using var http = new HttpClient(new Handler(r => r.RequestUri!.Host == "music.163.com" ?
            Json("""{"code":200,"result":{"songCount":0}}""") : Json("""{"code":403}""")));
        var catalog = new MusicCatalog(http);
        Assert.Empty(await catalog.SearchAsync(MusicSite.NetEase, "test", default));
        await Assert.ThrowsAsync<InvalidDataException>(() => catalog.SearchAsync(MusicSite.QQ, "test", default));
    }

    [Theory]
    [InlineData("http://music.example")]
    [InlineData("https://music.example/#private")]
    [InlineData("https://user@music.example/")]
    [InlineData("https://example.test/?query=1")]
    [InlineData("file:///tmp")]
    public void RejectsUnsafeServerAddress(string address) =>
        Assert.Throws<ArgumentException>(() => new JellyfinClient(address));

    [Fact]
    public async Task AuthenticatesAndLoadsEveryPageWithHeaderOnlyToken()
    {
        string key = Guid.NewGuid().ToString("N");
        var calls = new List<string>();
        using var service = new JellyfinClient("https://music.example/collection/", handler: new Handler(request =>
        {
            var url = request.RequestUri!;
            Assert.StartsWith("/collection/", url.AbsolutePath);
            Assert.DoesNotContain(key, url.ToString());
            calls.Add(request.Method.Method);
            if (url.AbsolutePath.EndsWith("AuthenticateByName"))
            {
                Assert.False(request.Headers.Contains("X-Emby-Token"));
                return Json($$"""{"User":{"Id":"aa","Name":"Test"},"AccessToken":"{{key}}"}""");
            }
            Assert.Equal(key, request.Headers.GetValues("X-Emby-Token").Single());
            if (url.AbsolutePath.EndsWith("Items"))
            {
                if (url.Query.Contains("StartIndex=0"))
                    return Json("""{"TotalRecordCount":2,"Items":[{"Id":"1","Name":"One","Artists":["a","b"],"RunTimeTicks":30000000,"UserData":{"IsFavorite":true}}]}""");
                return Json("""{"TotalRecordCount":2,"Items":[{"Id":"2","Name":"Two"}]}""");
            }
            return new(HttpStatusCode.NoContent);
        }));
        await service.LoginAsync("test", "", default);
        var items = await service.LibraryAsync(default);
        Assert.Equal(2, items.Length);
        Assert.True(items[0].Remote && items[0].Favorite);
        Assert.Equal(3000, items[0].DurationMs);
        Assert.Equal("a / b", items[0].Artist);
        await service.SetFavoriteAsync(items[0].Path, false, default);
        await service.LogoutAsync(default);
        Assert.Equal(["POST", "GET", "GET", "DELETE", "POST"], calls);
    }

    private static JellyfinSession Session() => new()
    {
        Name = "test", Server = "https://media.example/", UserId = "one",
        AccessToken = Guid.NewGuid().ToString("N"), DeviceId = Guid.NewGuid().ToString("N")
    };

    [Fact]
    public async Task RejectsExpiredOrCrossServerSession()
    {
        var session = Session();
        Assert.Throws<InvalidDataException>(() => new JellyfinClient("https://other.example/", session));
        using var client = new JellyfinClient(session.Server, session, new Handler(_ => new(HttpStatusCode.Unauthorized)));
        var error = await Assert.ThrowsAsync<HttpRequestException>(() => client.LibraryAsync(default));
        Assert.Equal(HttpStatusCode.Unauthorized, error.StatusCode);
    }

    [Fact]
    public async Task UsesByteRangesForAuthorizedLibraryWithoutNetwork()
    {
        byte[] data = [1, 2, 3, 4, 5, 6];
        var session = Session();
        var requests = new List<int>();
        using var client = new JellyfinClient(session.Server, session, new Handler(r =>
        {
            Assert.Equal(session.AccessToken, r.Headers.GetValues("X-Emby-Token").Single());
            Assert.DoesNotContain(session.AccessToken, r.RequestUri!.Query);
            int start = (int)r.Headers.Range!.Ranges.Single().From!.Value;
            requests.Add(start);
            var body = new ByteArrayContent(data[start..]);
            body.Headers.ContentRange = new ContentRangeHeaderValue(start, data.Length - 1, data.Length);
            body.Headers.ContentType = new MediaTypeHeaderValue("audio/flac");
            return new(HttpStatusCode.PartialContent) { Content = body };
        }));
        var media = await client.AudioAsync("jellyfin:item", default);
        using var stream = media.Data;
        Assert.Equal("audio/flac", media.ContentType);
        Assert.Equal(1, stream.ReadByte());
        stream.Seek(-2, SeekOrigin.End);
        Assert.Equal(5, stream.ReadByte());
        Assert.Equal(6, stream.ReadByte());
        Assert.Equal(-1, stream.ReadByte());
        Assert.Equal([0, 4], requests);
    }
}
