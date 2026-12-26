using Lunora.Core;
using Xunit;

namespace Lunora.Tests;

public sealed class LibraryTests : IDisposable
{
    private readonly string root = Path.Combine(Path.GetTempPath(), "Lunora.Tests", Guid.NewGuid().ToString("N"));
    private LibraryStore Open() => new(Path.Combine(root, "music.db"));
    private static readonly Track TestTrack = new("a.flac", "A", "B", "", 3000);

    [Fact]
    public void BookmarksAreSeparateByProviderAndSurviveRestartWithoutChangingLocalTracks()
    {
        var store = Open();
        var song = new CatalogItem(MusicSite.QQ, "123", "It's a test", "A", "B", "", 45000);
        var other = song with { Site = MusicSite.NetEase };
        store.SelectedSite = MusicSite.QQ;
        store.Bookmark(song, true);
        store.Bookmark(other, true);
        store.Bookmark(song, true);
        Assert.Equal(MusicSite.QQ, Open().SelectedSite);
        Assert.Equal([song, other], Open().Bookmarks());
        store.Bookmark(song, false);
        Assert.Equal(other, Assert.Single(Open().Bookmarks()));
        Assert.Empty(store.LoadTracks());
    }

    [Fact]
    public void ReimportPreservesUserChangesAndHandlesQuotes()
    {
        var store = Open();
        store.Import([TestTrack]);
        store.Favorite("a.flac", true);
        store.RecordPlay("a.flac", 123);
        store.Import([TestTrack with { Path = "A.FLAC", Title = "'New'" }]);
        Assert.Equal(TestTrack with { Title = "'New'", Favorite = true, LastPlayed = 123 },
            Assert.Single(Open().LoadTracks()));
    }

    [Fact]
    public void RestoreSkipsMissingRowsAndDiscardsStalePosition()
    {
        var store = Open();
        store.Import([TestTrack, TestTrack with { Path = "b.wav" }]);
        store.SaveSession(new(["b.wav", "a.flac"], "b.wav", 1500, "Dark", .5, RepeatMode.All));
        var state = Open().LoadSession();
        Assert.Equal(["b.wav", "a.flac"], state.Paths);
        Assert.Equal(1500, state.PositionMs);
        Assert.Equal("Dark", state.Theme);
        Assert.Equal(.5, state.Volume);
        Assert.Equal(RepeatMode.All, state.Repeat);
        store.Remove("b.wav");
        state = Open().LoadSession();
        Assert.Equal(["a.flac"], state.Paths);
        Assert.Null(state.Current);
        Assert.Equal(0, state.PositionMs);
    }

    [Fact]
    public void RemovingIndexEntryNeverDeletesSource()
    {
        var store = Open();
        string path = Path.Combine(root, "source");
        File.WriteAllText(path, "data");
        store.Import([TestTrack with { Path = path }]);
        store.Remove(path);
        Assert.Empty(store.LoadTracks());
        Assert.Equal("data", File.ReadAllText(path));
    }

    [Fact]
    public void FailedBatchRollsBackCompletely()
    {
        static IEnumerable<Track> Fail()
        {
            yield return TestTrack;
            throw new IOException();
        }
        var store = Open();
        Assert.Throws<IOException>(() => store.Import(Fail()));
        Assert.Empty(store.LoadTracks());
    }

    public void Dispose()
    {
        if (Directory.Exists(root)) Directory.Delete(root, true);
    }
}
