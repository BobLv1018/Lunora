using Microsoft.Data.Sqlite;

namespace Lunora.Core;

public sealed record Session(string[] Paths, string? Current, long PositionMs, string Theme, double Volume,
    RepeatMode Repeat);

public sealed class LibraryStore
{
    private readonly string connectionString;

    public LibraryStore(string file)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(file))!);
        connectionString = new SqliteConnectionStringBuilder { DataSource = file, Pooling = false }.ToString();
        using var db = Open();
        using var cmd = db.CreateCommand();
        cmd.CommandText = """
            PRAGMA journal_mode=WAL;
            CREATE TABLE IF NOT EXISTS tracks(
                path TEXT PRIMARY KEY COLLATE NOCASE, title TEXT NOT NULL, artist TEXT NOT NULL,
                album TEXT NOT NULL, duration INTEGER NOT NULL, favorite INTEGER DEFAULT 0, lastPlayed INTEGER DEFAULT 0);
            CREATE TABLE IF NOT EXISTS queue(id INTEGER PRIMARY KEY, path TEXT NOT NULL);
            CREATE TABLE IF NOT EXISTS bookmarks(key TEXT PRIMARY KEY, item TEXT NOT NULL);
            CREATE TABLE IF NOT EXISTS preferences(name TEXT PRIMARY KEY, value TEXT NOT NULL);
            CREATE TABLE IF NOT EXISTS session(
                id INTEGER PRIMARY KEY, current TEXT, position INTEGER, theme TEXT, volume REAL, repeat INTEGER);
            """;
        cmd.ExecuteNonQuery();
    }

    private SqliteConnection Open()
    {
        var db = new SqliteConnection(connectionString);
        db.Open();
        return db;
    }

    public MusicSite SelectedSite
    {
        get
        {
            using var db = Open();
            using var cmd = db.CreateCommand();
            cmd.CommandText = "SELECT value FROM preferences WHERE name='site'";
            return cmd.ExecuteScalar() as string == "QQ" ? MusicSite.QQ : MusicSite.NetEase;
        }
        set
        {
            using var db = Open();
            using var cmd = db.CreateCommand();
            cmd.CommandText = "INSERT OR REPLACE INTO preferences(name,value) VALUES('site',$value)";
            cmd.Parameters.AddWithValue("$value", value.ToString());
            cmd.ExecuteNonQuery();
        }
    }

    public IReadOnlyList<CatalogItem> Bookmarks()
    {
        using var db = Open();
        using var cmd = db.CreateCommand();
        cmd.CommandText = "SELECT item FROM bookmarks ORDER BY rowid DESC";
        using var rows = cmd.ExecuteReader();
        var items = new List<CatalogItem>();
        while (rows.Read())
            if (System.Text.Json.JsonSerializer.Deserialize<CatalogItem>(rows.GetString(0)) is { } item)
                items.Add(item);
        return items;
    }

    public void Bookmark(CatalogItem item, bool add)
    {
        using var db = Open();
        using var cmd = db.CreateCommand();
        cmd.CommandText = add ? "INSERT OR REPLACE INTO bookmarks(key,item) VALUES($key,$item)" :
            "DELETE FROM bookmarks WHERE key=$key";
        cmd.Parameters.AddWithValue("$key", item.Key);
        if (add) cmd.Parameters.AddWithValue("$item", System.Text.Json.JsonSerializer.Serialize(item));
        cmd.ExecuteNonQuery();
    }

    public IReadOnlyList<Track> LoadTracks()
    {
        using var db = Open();
        using var cmd = db.CreateCommand();
        cmd.CommandText = "SELECT path,title,artist,album,duration,favorite,lastPlayed FROM tracks ORDER BY rowid DESC";
        using var rows = cmd.ExecuteReader();
        var result = new List<Track>();
        while (rows.Read())
            result.Add(new(rows.GetString(0), rows.GetString(1), rows.GetString(2), rows.GetString(3),
                rows.GetInt64(4), rows.GetBoolean(5), rows.GetInt64(6)));
        return result;
    }

    public void Import(IEnumerable<Track> tracks)
    {
        using var db = Open();
        using var tx = db.BeginTransaction();
        using var cmd = db.CreateCommand();
        cmd.Transaction = tx;
        cmd.CommandText = """
            INSERT INTO tracks(path,title,artist,album,duration) VALUES ($path,$title,$artist,$album,$duration)
            ON CONFLICT(path) DO UPDATE SET title=excluded.title,artist=excluded.artist,
                album=excluded.album,duration=excluded.duration
            """;
        var path = cmd.Parameters.Add("$path", SqliteType.Text);
        var title = cmd.Parameters.Add("$title", SqliteType.Text);
        var artist = cmd.Parameters.Add("$artist", SqliteType.Text);
        var album = cmd.Parameters.Add("$album", SqliteType.Text);
        var duration = cmd.Parameters.Add("$duration", SqliteType.Integer);
        foreach (var track in tracks)
        {
            path.Value = track.Path;
            title.Value = track.Title;
            artist.Value = track.Artist;
            album.Value = track.Album;
            duration.Value = track.DurationMs;
            cmd.ExecuteNonQuery();
        }
        tx.Commit();
    }

    public void Favorite(string path, bool value) =>
        UpdateTrack("UPDATE tracks SET favorite=$value WHERE path=$path", path, value ? 1 : 0);

    public void RecordPlay(string path, long timestamp) =>
        UpdateTrack("UPDATE tracks SET lastPlayed=$value WHERE path=$path", path, timestamp);

    public void Remove(string path) => UpdateTrack("DELETE FROM tracks WHERE path=$path", path, null);

    private void UpdateTrack(string sql, string path, long? value)
    {
        using var db = Open();
        using var cmd = db.CreateCommand();
        cmd.CommandText = sql;
        cmd.Parameters.AddWithValue("$path", path);
        if (value.HasValue) cmd.Parameters.AddWithValue("$value", value.Value);
        cmd.ExecuteNonQuery();
    }

    public Session LoadSession()
    {
        using var db = Open();
        using var cmd = db.CreateCommand();
        cmd.CommandText = "SELECT tracks.path FROM queue JOIN tracks ON tracks.path=queue.path ORDER BY queue.id";
        var paths = new List<string>();
        using (var rows = cmd.ExecuteReader())
            while (rows.Read()) paths.Add(rows.GetString(0));
        cmd.CommandText = "SELECT current,position,theme,volume,repeat FROM session WHERE id=1";
        using var state = cmd.ExecuteReader();
        if (!state.Read()) return new([], null, 0, "Default", 1, RepeatMode.Off);
        string? current = state.IsDBNull(0) ? null : state.GetString(0);
        bool present = paths.Contains(current, StringComparer.OrdinalIgnoreCase);
        var repeat = (RepeatMode)state.GetInt32(4);
        return new(paths.ToArray(), present ? current : null, present ? Math.Max(0, state.GetInt64(1)) : 0,
            state.GetString(2), Math.Clamp(state.GetDouble(3), 0, 1), Enum.IsDefined(repeat) ? repeat : RepeatMode.Off);
    }

    public void SaveSession(Session state)
    {
        using var db = Open();
        using var tx = db.BeginTransaction();
        using var cmd = db.CreateCommand();
        cmd.Transaction = tx;
        cmd.CommandText = "DELETE FROM queue";
        cmd.ExecuteNonQuery();
        cmd.CommandText = "INSERT INTO queue(path) VALUES ($path)";
        var param = cmd.Parameters.Add("$path", SqliteType.Text);
        foreach (string path in state.Paths)
        {
            param.Value = path;
            cmd.ExecuteNonQuery();
        }

        cmd.CommandText = """
            INSERT OR REPLACE INTO session(id,current,position,theme,volume,repeat)
            VALUES(1,$current,$position,$theme,$volume,$repeat)
            """;
        cmd.Parameters.Clear();
        cmd.Parameters.AddWithValue("$current", (object?)state.Current ?? DBNull.Value);
        cmd.Parameters.AddWithValue("$position", state.PositionMs);
        cmd.Parameters.AddWithValue("$theme", state.Theme);
        cmd.Parameters.AddWithValue("$volume", state.Volume);
        cmd.Parameters.AddWithValue("$repeat", (int)state.Repeat);
        cmd.ExecuteNonQuery();
        tx.Commit();
    }
}
