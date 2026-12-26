using Lunora.Core;
using Microsoft.UI.Dispatching;
using Windows.Media;
using Windows.Media.Core;
using Windows.Media.Playback;
using Windows.Storage;

namespace Lunora.Desktop.Services;

// All views and the Windows media controls share this transport and queue.
internal sealed class PlaybackService(DispatcherQueue dispatcher, Func<string, Track?> lookup, Func<JellyfinClient?> server) : IDisposable
{
    private readonly MediaPlayer player = new() { AutoPlay = false };
    private MediaSource? source;
    private CancellationTokenSource? remoteRequest;
    private Windows.Storage.Streams.IRandomAccessStream? stream;
    private Action? detach;
    private int request;
    private long resumeMs;
    private bool opened;
    private bool loading;

    public PlaybackQueue Queue { get; } = new();
    public event Action? Changed;
    public event Action? Started;
    public event Action<string>? Played;
    public event Action? Failed;
    public bool Playing => player.PlaybackSession.PlaybackState == MediaPlaybackState.Playing;
    public long DurationMs => opened ? (long)player.PlaybackSession.NaturalDuration.TotalMilliseconds : 0;
    public double Volume { get => player.Volume; set => player.Volume = Math.Clamp(value, 0, 1); }

    public long PositionMs
    {
        get => opened ? (long)player.PlaybackSession.Position.TotalMilliseconds : resumeMs;
        set
        {
            resumeMs = Math.Max(0, value);
            if (opened && player.PlaybackSession.CanSeek && DurationMs > 0)
                player.PlaybackSession.Position = TimeSpan.FromMilliseconds(Math.Min(resumeMs, DurationMs));
        }
    }

    public void Restore(Session session)
    {
        Queue.Replace(session.Paths, session.Current);
        Queue.Repeat = session.Repeat;
        Volume = session.Volume;
        resumeMs = session.PositionMs;
    }

    public void Toggle()
    {
        if (loading) return;
        if (Playing) player.Pause();
        else if (source != null) player.Play();
        else Load(resumeMs);
    }

    public void PauseForWebsite()
    {
        if (loading) Stop();
        else player.Pause();
    }

    public void Move(bool forward)
    {
        if (Queue.Move(forward)) Load();
    }

    public void Stop()
    {
        request++;
        detach?.Invoke();
        detach = null;
        player.Pause();
        player.Source = null;
        source?.Dispose();
        source = null;
        remoteRequest?.Cancel();
        remoteRequest?.Dispose();
        remoteRequest = null;
        stream?.Dispose();
        stream = null;
        resumeMs = 0;
        opened = loading = false;
    }

    public async void Load(long position = 0)
    {
        Stop();
        resumeMs = position;
        Changed?.Invoke();
        if (Queue.Current is not string path) return;
        int version = request;
        loading = true;
        try
        {
            if (lookup(path)?.Remote == true)
            {
                var client = server() ?? throw new InvalidOperationException();
                remoteRequest = new CancellationTokenSource();
                var audio = await client.AudioAsync(path, remoteRequest.Token);
                if (version != request) { audio.Data.Dispose(); return; }
                stream = audio.Data.AsRandomAccessStream();
                source = MediaSource.CreateFromStream(stream, audio.ContentType);
            }
            else
            {
                var file = await StorageFile.GetFileFromPathAsync(path);
                if (version != request) return;
                source = MediaSource.CreateFromStorageFile(file);
            }
            var item = new MediaPlaybackItem(source);
            if (lookup(path) is { } track)
            {
                var metadata = item.GetDisplayProperties();
                metadata.Type = MediaPlaybackType.Music;
                metadata.MusicProperties.Title = track.Title;
                metadata.MusicProperties.Artist = track.Artist;
                metadata.MusicProperties.AlbumTitle = track.Album;
                item.ApplyDisplayProperties(metadata);
            }
            Attach(version, path);
            player.Source = item;
            player.Play();
        }
        catch (Exception)
        {
            if (version == request) Fail();
        }
        finally
        {
            if (version == request) loading = false;
        }
    }

    // Bind callbacks to the source that registered them, including callbacks already
    // queued on a media worker when the user skips to the next track.
    private void Attach(int version, string path)
    {
        bool recorded = false;
        void Dispatch(Action action) => dispatcher.TryEnqueue(() =>
        {
            if (request == version) action();
        });
        void Opened(MediaPlayer sender, object args) => Dispatch(() =>
        {
            opened = true;
            if (resumeMs > 0 && resumeMs < DurationMs) PositionMs = resumeMs;
        });
        void StateChanged(MediaPlaybackSession sender, object args) => Dispatch(() =>
        {
            if (!Playing) return;
            Started?.Invoke();
            if (recorded) return;
            recorded = true;
            Played?.Invoke(path);
        });
        void Ended(MediaPlayer sender, object args) => Dispatch(() =>
        {
            if (Queue.Move(true, automatic: true)) Load();
            else { Stop(); Changed?.Invoke(); }
        });
        void Error(MediaPlayer sender, MediaPlayerFailedEventArgs args) => Dispatch(Fail);
        void Next(MediaPlaybackCommandManager sender, MediaPlaybackCommandManagerNextReceivedEventArgs args)
        {
            if (args.Handled) return;
            args.Handled = true;
            Dispatch(() => Move(true));
        }
        void Previous(MediaPlaybackCommandManager sender, MediaPlaybackCommandManagerPreviousReceivedEventArgs args)
        {
            if (args.Handled) return;
            args.Handled = true;
            Dispatch(() => Move(false));
        }

        var commands = player.CommandManager;
        commands.NextBehavior.EnablingRule = MediaCommandEnablingRule.Always;
        commands.PreviousBehavior.EnablingRule = MediaCommandEnablingRule.Always;
        commands.NextReceived += Next;
        commands.PreviousReceived += Previous;
        player.MediaOpened += Opened;
        player.MediaFailed += Error;
        player.MediaEnded += Ended;
        player.PlaybackSession.PlaybackStateChanged += StateChanged;
        detach = () =>
        {
            commands.NextReceived -= Next;
            commands.PreviousReceived -= Previous;
            player.MediaOpened -= Opened;
            player.MediaFailed -= Error;
            player.MediaEnded -= Ended;
            player.PlaybackSession.PlaybackStateChanged -= StateChanged;
        };
    }

    private void Fail()
    {
        Stop();
        Failed?.Invoke();
    }

    public void Dispose()
    {
        Stop();
        player.Dispose();
    }
}
