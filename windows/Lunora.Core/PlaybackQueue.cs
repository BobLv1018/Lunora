namespace Lunora.Core;

public enum RepeatMode { Off, All, One }

public sealed class PlaybackQueue
{
    private readonly List<string> items = [];
    private readonly List<string> original = [];
    public IReadOnlyList<string> Items => items;
    public int Index { get; private set; } = -1;
    public string? Current => Index < 0 ? null : items[Index];
    public RepeatMode Repeat { get; set; }
    public bool Shuffled { get; private set; }

    public void Replace(IEnumerable<string> paths, string? selected = null)
    {
        var next = paths.Distinct(StringComparer.OrdinalIgnoreCase).ToArray();
        items.Clear();
        items.AddRange(next);
        original.Clear();
        original.AddRange(next);
        Index = items.Count == 0 ? -1 : Math.Max(0, Find(selected));
        if (Shuffled) Shuffle();
    }

    public bool Select(string path)
    {
        int index = Find(path);
        if (index < 0) return false;
        Index = index;
        return true;
    }

    public bool Append(string path)
    {
        if (Find(path) >= 0) return false;
        items.Add(path);
        original.Add(path);
        if (Index < 0) Index = 0;
        return true;
    }

    public void Remove(string path)
    {
        int index = Find(path);
        if (index < 0) return;
        original.Remove(items[index]);
        items.RemoveAt(index);
        if (index < Index || Index == items.Count) Index--;
    }

    public bool Move(bool forward, bool automatic = false)
    {
        if (Index < 0) return false;
        if (automatic && Repeat == RepeatMode.One) return true;
        int next = Index + (forward ? 1 : -1);
        if (automatic && Repeat == RepeatMode.Off && next >= items.Count) return false;
        Index = (next + items.Count) % items.Count;
        return true;
    }

    public void ToggleShuffle()
    {
        Shuffled = !Shuffled;
        if (Shuffled) Shuffle();
        else
        {
            string? selected = Current;
            items.Clear();
            items.AddRange(original);
            Index = Find(selected);
        }
    }

    private void Shuffle()
    {
        if (Index < 0) return;
        (items[Index], items[0]) = (items[0], items[Index]);
        Index = 0;
        for (int i = items.Count - 1; i > 1; i--)
        {
            int j = Random.Shared.Next(1, i + 1);
            (items[i], items[j]) = (items[j], items[i]);
        }
    }

    private int Find(string? path) => items.FindIndex(p => StringComparer.OrdinalIgnoreCase.Equals(p, path));
}
