using System.Net;
using System.Net.Http.Headers;

namespace Lunora.Core;

// A seekable view of a single authenticated library item. Sequential reads share a
// response and a seek starts a new byte range, never an unauthenticated redirect.
internal sealed class JellyfinStream : Stream
{
    private readonly HttpClient client;
    private readonly string endpoint;
    private readonly CancellationTokenSource lifetime;
    private HttpResponseMessage? response;
    private Stream? input;
    private long position;
    private long length;
    private bool ranges;
    private bool disposed;
    internal string ContentType { get; private set; } = "";

    private JellyfinStream(HttpClient client, string endpoint, CancellationToken token)
    {
        this.client = client;
        this.endpoint = endpoint;
        lifetime = CancellationTokenSource.CreateLinkedTokenSource(token);
    }

    internal static async Task<JellyfinStream> OpenAsync(HttpClient client, string endpoint, CancellationToken token)
    {
        var stream = new JellyfinStream(client, endpoint, token);
        try { await stream.Connect(token); return stream; }
        catch { stream.Dispose(); throw; }
    }

    private async Task Connect(CancellationToken token)
    {
        using var request = new HttpRequestMessage(HttpMethod.Get, endpoint);
        request.Headers.Range = new RangeHeaderValue(position, null);
        var next = await client.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, token).ConfigureAwait(false);
        try
        {
            next.EnsureSuccessStatusCode();
            ContentType = next.Content.Headers.ContentType?.MediaType ?? "";
            var range = next.Content.Headers.ContentRange;
            if (next.StatusCode == HttpStatusCode.PartialContent)
            {
                if (range?.From != position || !range.Length.HasValue) throw new InvalidDataException();
                ranges = true;
                length = range.Length.Value;
            }
            else
            {
                if (position != 0) throw new IOException("Server cannot seek.");
                length = next.Content.Headers.ContentLength ?? throw new InvalidDataException();
            }
            input = await next.Content.ReadAsStreamAsync(token).ConfigureAwait(false);
            response = next;
        }
        catch { next.Dispose(); throw; }
    }

    public override bool CanRead => true;
    public override bool CanSeek => true;
    public override bool CanWrite => false;
    public override long Length => length;
    public override long Position { get => position; set => Seek(value, SeekOrigin.Begin); }

    public override long Seek(long offset, SeekOrigin origin)
    {
        long next = origin switch
        {
            SeekOrigin.Begin => offset, SeekOrigin.Current => position + offset, SeekOrigin.End => length + offset,
            _ => throw new ArgumentOutOfRangeException(nameof(origin))
        };
        if (next < 0 || next > length || (!ranges && next != 0 && next != position && next != length))
            throw new IOException("Invalid media offset.");
        if (next != position)
        {
            response?.Dispose();
            response = null;
            input = null;
            position = next;
        }
        return position;
    }

    public override int Read(byte[] buffer, int offset, int count) =>
        ReadAsync(buffer, offset, count, default).GetAwaiter().GetResult();
    public override Task<int> ReadAsync(byte[] buffer, int offset, int count, CancellationToken token) =>
        ReadAsync(buffer.AsMemory(offset, count), token).AsTask();

    public override async ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken token = default)
    {
        if (position == length || buffer.IsEmpty) return 0;
        using var cancel = CancellationTokenSource.CreateLinkedTokenSource(token, lifetime.Token);
        cancel.CancelAfter(TimeSpan.FromSeconds(30));
        if (input == null) await Connect(cancel.Token).ConfigureAwait(false);
        int count = await input!.ReadAsync(buffer, cancel.Token).ConfigureAwait(false);
        position += count;
        return count;
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing && !disposed)
        {
            disposed = true;
            lifetime.Cancel();
            response?.Dispose();
            lifetime.Dispose();
        }
        base.Dispose(disposing);
    }

    public override void Flush() { }
    public override void SetLength(long value) => throw new NotSupportedException();
    public override void Write(byte[] buffer, int offset, int count) => throw new NotSupportedException();
}
