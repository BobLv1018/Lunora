using Lunora.Core;
using Xunit;

namespace Lunora.Tests;

public class PlaybackTests
{
    [Fact]
    public void EmptyQueueCannotMoveOrSelect()
    {
        var q = new PlaybackQueue();
        Assert.False(q.Move(true));
        Assert.False(q.Select("x"));
        q.ToggleShuffle();
        Assert.Null(q.Current);
    }

    [Fact]
    public void QueueUsesWindowsFileIdentityAndSurvivesRemoval()
    {
        var q = new PlaybackQueue();
        q.Replace(["a", "A", "b", "c"], "B");
        Assert.Equal(3, q.Items.Count);
        Assert.False(q.Append("C"));
        q.Remove("a");
        Assert.Equal("b", q.Current);
        q.Remove("B");
        Assert.Equal("c", q.Current);
        q.Remove("c");
        Assert.Null(q.Current);
    }

    [Fact]
    public void ShuffleKeepsCurrentAndRestoresRelativeOrder()
    {
        var q = new PlaybackQueue();
        q.Replace(["a", "b", "c", "d"], "c");
        q.ToggleShuffle();
        Assert.Equal("c", q.Current);
        Assert.Equal(0, q.Index);
        q.Append("e");
        q.Remove("b");
        q.ToggleShuffle();
        Assert.Equal(["a", "c", "d", "e"], q.Items);
        Assert.Equal("c", q.Current);
    }

    [Fact]
    public void TrackEndAndManualSkipUseDifferentRepeatRules()
    {
        var q = new PlaybackQueue();
        q.Replace(["a", "b"], "b");
        Assert.False(q.Move(true, automatic: true));
        q.Repeat = RepeatMode.All;
        Assert.True(q.Move(true, automatic: true));
        Assert.Equal("a", q.Current);
        q.Repeat = RepeatMode.One;
        Assert.True(q.Move(true, automatic: true));
        Assert.Equal("a", q.Current);
        q.Move(false);
        Assert.Equal("b", q.Current);
    }

    [Fact]
    public void TimedTextSupportsRepeatedTagsOffsetAndSimultaneousLines()
    {
        var lines = Lyrics.Parse("[offset:-50]\n[01:02.345][00:01.2]A\n[00:01.20]B\n[00:00]C");
        Assert.Equal([0L, 1150L, 62295L], lines.Select(l => l.StartMs));
        Assert.Equal("A\nB", lines[1].Text);
        Assert.Equal(0, Lyrics.At(lines, 1149));
        Assert.Equal(1, Lyrics.At(lines, 1150));
        Assert.Equal(2, Lyrics.At(lines, 90000));
    }

    [Fact]
    public void NoArtificialTimingForPlainTextOrIntro()
    {
        var lines = Lyrics.Parse("[ti:Title]\nA\nB\n");
        Assert.Equal(2, lines.Count);
        Assert.Equal(-1, Lyrics.At(lines, 8000));
        Assert.Equal(-1, Lyrics.At(Lyrics.Parse("[00:06]A"), 5999));
        Assert.Empty(Lyrics.Parse("[ar:Artist]\n[00:05.00]"));
    }

    [Theory]
    [InlineData(9000, "0:09")]
    [InlineData(3661000, "1:01:01")]
    [InlineData(-1, "0:00")]
    public void FormatsPosition(long ms, string expected) => Assert.Equal(expected, Track.FormatTime(ms));

    [Theory]
    [InlineData("A", true)]
    [InlineData("歌手", true)]
    [InlineData("专辑", true)]
    [InlineData("unknown", false)]
    public void SearchesMetadata(string query, bool matches) =>
        Assert.Equal(matches, new Track("test", "a", "歌手", "专辑", 0).Matches(query));
}
