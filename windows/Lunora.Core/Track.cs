namespace Lunora.Core;

public sealed record Track(string Path, string Title, string Artist, string Album, long DurationMs,
    bool Favorite = false, long LastPlayed = 0)
{
    public bool Remote => Path.StartsWith(JellyfinClient.Prefix, StringComparison.Ordinal);
    public string Duration => DurationMs > 0 ? FormatTime(DurationMs) : "–:––";
    public string Details => string.IsNullOrWhiteSpace(Album) ? Artist : $"{Artist} · {Album}";
    public string Heart => Favorite ? "\uEB52" : "\uEB51";
    public string FavoriteAction => Favorite ? "取消喜欢" : "添加到我喜欢的";

    public bool Matches(string query) =>
        Title.Contains(query, StringComparison.CurrentCultureIgnoreCase) ||
        Artist.Contains(query, StringComparison.CurrentCultureIgnoreCase) ||
        Album.Contains(query, StringComparison.CurrentCultureIgnoreCase);

    public static string FormatTime(long milliseconds)
    {
        var t = TimeSpan.FromMilliseconds(Math.Max(0, milliseconds));
        return t.TotalHours >= 1 ? $"{(int)t.TotalHours}:{t.Minutes:00}:{t.Seconds:00}" :
            $"{t.Minutes}:{t.Seconds:00}";
    }
}
