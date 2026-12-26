using Lunora.Core;
using Windows.Storage;
using Windows.Storage.FileProperties;
using Windows.Storage.Pickers;
using FileAttributes = System.IO.FileAttributes;

namespace Lunora.Desktop.Services;

internal static class LocalMusic
{
    private static readonly string[] Extensions =
        [".mp3", ".flac", ".m4a", ".aac", ".wav", ".wma", ".ogg", ".opus", ".alac"];

    public static async Task<string[]> PickAsync(IntPtr window, bool folder)
    {
        if (folder)
        {
            var picker = new FolderPicker { SuggestedStartLocation = PickerLocationId.MusicLibrary };
            WinRT.Interop.InitializeWithWindow.Initialize(picker, window);
            picker.FileTypeFilter.Add("*");
            var result = await picker.PickSingleFolderAsync();
            return result is null ? [] : [result.Path];
        }

        var files = new FileOpenPicker { SuggestedStartLocation = PickerLocationId.MusicLibrary };
        WinRT.Interop.InitializeWithWindow.Initialize(files, window);
        foreach (string ext in Extensions) files.FileTypeFilter.Add(ext);
        return (await files.PickMultipleFilesAsync()).Select(f => f.Path).ToArray();
    }

    public static async Task<(int Count, int Skipped)> ImportAsync(LibraryStore store, string[] sources,
        IProgress<int> progress, CancellationToken token)
    {
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var tracks = new List<Track>();
        int skipped = 0;
        var options = new EnumerationOptions
        {
            IgnoreInaccessible = true, RecurseSubdirectories = true,
            AttributesToSkip = FileAttributes.ReparsePoint | FileAttributes.Hidden | FileAttributes.System
        };
        foreach (string source in sources)
        {
            token.ThrowIfCancellationRequested();
            if (string.IsNullOrEmpty(source)) { skipped++; continue; }
            try
            {
                var files = Directory.Exists(source) ? Directory.EnumerateFiles(source, "*", options) : new[] { source };
                foreach (var path in files)
                {
                    token.ThrowIfCancellationRequested();
                    if (!Extensions.Contains(Path.GetExtension(path), StringComparer.OrdinalIgnoreCase) ||
                        !seen.Add(path)) continue;
                    try
                    {
                        var file = await StorageFile.GetFileFromPathAsync(path);
                        var meta = await file.Properties.GetMusicPropertiesAsync();
                        string title = string.IsNullOrWhiteSpace(meta.Title) ? Path.GetFileNameWithoutExtension(path) : meta.Title;
                        string artist = string.IsNullOrWhiteSpace(meta.Artist) ? "未知艺术家" : meta.Artist;
                        tracks.Add(new(path, title, artist, meta.Album, (long)meta.Duration.TotalMilliseconds));
                        if (tracks.Count % 20 == 0) progress.Report(tracks.Count);
                    }
                    catch (Exception e) when (IsFileError(e)) { skipped++; }
                }
            }
            catch (Exception e) when (IsFileError(e)) { skipped++; }
        }
        token.ThrowIfCancellationRequested();
        if (tracks.Count > 0) store.Import(tracks);
        return (tracks.Count, skipped);
    }

    public static async Task<StorageItemThumbnail?> CoverAsync(string path, uint size)
    {
        try
        {
            var file = await StorageFile.GetFileFromPathAsync(path);
            var thumb = await file.GetThumbnailAsync(ThumbnailMode.MusicView, size, ThumbnailOptions.UseCurrentScale);
            if (thumb?.Type == ThumbnailType.Image) return thumb;
            thumb?.Dispose();
        }
        catch (Exception e) when (IsFileError(e)) { }
        return null;
    }

    public static async Task<IReadOnlyList<LyricLine>> LyricsAsync(string path)
    {
        try
        {
            var file = new FileInfo(Path.ChangeExtension(path, ".lrc"));
            if (file.Exists && file.Length <= 2 * 1024 * 1024)
                return Lyrics.Parse(await File.ReadAllTextAsync(file.FullName));
        }
        catch (Exception e) when (IsFileError(e)) { }
        return [];
    }

    private static bool IsFileError(Exception e) => e is IOException or UnauthorizedAccessException or
        ArgumentException or System.Runtime.InteropServices.COMException or NotSupportedException;
}
