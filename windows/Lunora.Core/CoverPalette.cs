namespace Lunora.Core;

public static class CoverPalette
{
    // Tiny BGRA sample from the current cover. A coarse histogram keeps a colorful
    // subject from turning gray when a cover has complementary colors or letterboxing.
    public static (byte Red, byte Green, byte Blue)? Accent(ReadOnlySpan<byte> pixels)
    {
        var bins = new (long Weight, long R, long G, long B)[64];
        for (int i = 0; i + 3 < pixels.Length; i += 4)
        {
            int b = pixels[i], g = pixels[i + 1], r = pixels[i + 2];
            int max = Math.Max(r, Math.Max(g, b)), min = Math.Min(r, Math.Min(g, b));
            if (pixels[i + 3] < 128 || max < 40 || min > 225 || max - min < 12) continue;
            int index = (r >> 6) * 16 + (g >> 6) * 4 + (b >> 6);
            int weight = max - min;
            ref var bin = ref bins[index];
            bin.Weight += weight;
            bin.R += r * weight;
            bin.G += g * weight;
            bin.B += b * weight;
        }
        var best = bins.MaxBy(bin => bin.Weight);
        return best.Weight == 0 ? null :
            ((byte)(best.R / best.Weight), (byte)(best.G / best.Weight), (byte)(best.B / best.Weight));
    }
}
