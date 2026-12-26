using Lunora.Core;
using Xunit;

namespace Lunora.Tests;

public sealed class CoverPaletteTests
{
    [Fact]
    public void NeutralTransparentOrIncompleteDataKeepsDefaultTint()
    {
        Assert.Null(CoverPalette.Accent([]));
        Assert.Null(CoverPalette.Accent([20, 128, 155, 0, 210, 210, 210, 255, 10, 10, 10, 255, 17]));
    }

    [Fact]
    public void KeepsDominantChromaticGroupSeparateFromTheBackground()
    {
        var accent = CoverPalette.Accent([70, 30, 208, 255, 70, 30, 208, 255, 205, 94, 36, 255, 250, 250, 250, 255]);
        Assert.Equal(((byte)208, (byte)30, (byte)70), accent);
    }
}
