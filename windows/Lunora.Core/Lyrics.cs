using System.Text.RegularExpressions;

namespace Lunora.Core;

public sealed record LyricLine(long StartMs, string Text);

public static partial class Lyrics
{
    [GeneratedRegex(@"\[([0-9]{1,5}):([0-5]?[0-9])(?:[.:]([0-9]{1,3}))?\]")]
    private static partial Regex Stamp();

    [GeneratedRegex(@"\[offset:\s*([+-]?[0-9]{1,8})\]", RegexOptions.IgnoreCase)]
    private static partial Regex Offset();

    public static IReadOnlyList<LyricLine> Parse(string text)
    {
        var timed = new List<LyricLine>();
        var plain = new List<LyricLine>();
        long.TryParse(Offset().Match(text).Groups[1].Value, out long offset);
        foreach (var raw in text.Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries))
        {
            var stamps = Stamp().Matches(raw);
            if (stamps.Count == 0)
            {
                if (!raw.StartsWith('[') && !raw.StartsWith('<')) plain.Add(new(-1, raw));
                continue;
            }
            string line = Stamp().Replace(raw, "").Trim();
            if (line.Length == 0) continue;
            foreach (Match stamp in stamps)
            {
                var g = stamp.Groups;
                long ms = long.Parse(g[1].Value) * 60000 + int.Parse(g[2].Value) * 1000
                    + int.Parse(g[3].Value.PadRight(3, '0'));
                timed.Add(new(Math.Max(0, ms + offset), line));
            }
        }

        // Keep matching translations together. Plain text has no synthesized timeline.
        return timed.Count == 0 ? plain : timed.GroupBy(l => l.StartMs).OrderBy(g => g.Key)
            .Select(g => new LyricLine(g.Key, string.Join("\n", g.Select(l => l.Text).Distinct()))).ToArray();
    }

    public static int At(IReadOnlyList<LyricLine> lines, long positionMs)
    {
        if (lines.Count == 0 || lines[0].StartMs < 0) return -1;
        int low = 0, high = lines.Count;
        while (low < high)
        {
            int mid = low + (high - low) / 2;
            if (lines[mid].StartMs <= positionMs) low = mid + 1;
            else high = mid;
        }
        return low - 1;
    }
}
