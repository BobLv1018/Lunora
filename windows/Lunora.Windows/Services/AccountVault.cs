using System.Runtime.InteropServices.WindowsRuntime;
using System.Text.Json;
using Lunora.Core;
using Windows.Security.Cryptography.DataProtection;

namespace Lunora.Desktop.Services;

internal sealed class AccountVault(string folder)
{
    private readonly string file = Path.Combine(folder, "session.dat");

    public async Task SaveAsync(JellyfinSession session)
    {
        Directory.CreateDirectory(folder);
        var provider = new DataProtectionProvider("LOCAL=user");
        var data = await provider.ProtectAsync(JsonSerializer.SerializeToUtf8Bytes(session).AsBuffer());
        string temp = file + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try
        {
            await File.WriteAllBytesAsync(temp, data.ToArray());
            File.Move(temp, file, true);
        }
        finally { File.Delete(temp); }
    }

    public async Task<JellyfinSession?> LoadAsync()
    {
        if (!File.Exists(file)) return null;
        var data = await File.ReadAllBytesAsync(file);
        var provider = new DataProtectionProvider();
        var raw = await provider.UnprotectAsync(data.AsBuffer());
        return JsonSerializer.Deserialize<JellyfinSession>(raw.ToArray());
    }

    public void Clear() => File.Delete(file);
}
