#requires -Version 7
# Build a source-only archive, including the wrapper and the plugin test data.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$fixed = @(
    '.gitignore', '.gitattributes', 'LICENSE', 'README.md', 'build.gradle.kts', 'settings.gradle.kts',
    'AGENTS.md', 'PROJECT_CONTEXT.md', 'DEVELOPMENT_STATUS.md', 'CHANGELOG.md', 'TODO.md',
    'service-fields.properties', 'tools/sync.mjs',
    'gradle.properties', 'gradlew', 'gradlew.bat', 'gradle/libs.versions.toml',
    'gradle/wrapper/gradle-wrapper.jar', 'gradle/wrapper/gradle-wrapper.properties',
    'app/build.gradle.kts', 'app/proguard-rules.pro', 'app/libs/README.md',
    'app/onnxruntime/build-onnxruntime.sh', 'app/onnxruntime/reduced_ops_config.txt',
    'app/onnxruntime/verify-runtime.cpp',
    'innertube/build.gradle.kts', 'innertube/README.md', 'baselineprofile/build.gradle.kts',
    'plugin-sdk/schema/manifest.schema.json', 'plugin-sdk/test/fixtures/wire-cases.json',
    'plugin-sdk/test/fixtures/manifest-cases.json', 'tools/package-source.ps1', 'tools/train-automix.cjs', 'tools/check-liquid.cjs', 'tools/check-apk.ps1'
)
$trees = 'app/src', 'app/i18n', 'baselineprofile/src', 'innertube/src'
$files = @(
    $fixed | ForEach-Object { Get-Item -Force -LiteralPath (Join-Path $root $_) }
    Get-ChildItem -File -LiteralPath (Join-Path $root docs) -Filter '*.md'
    foreach ($tree in $trees) {
        Get-ChildItem -Force -File -Recurse -LiteralPath (Join-Path $root $tree) |
            Where-Object { $_.Name -match '\.(am|bin|c|cpp|cvsignore|h|html|java|js|json|kt|mak|md|mecab|open_jtalk|png|sha256|ttf|ttml|txt|xml)$' }
    }
)
$entries = [ordered]@{}
foreach ($file in $files) {
    $name = [IO.Path]::GetRelativePath($root, $file.FullName).Replace('\', '/')
    if ($name -eq 'app/src/main/cpp/third_party/open_jtalk/mecab/src/config.h') { continue }
    if ($file.LinkType -or $name -match '(^|/)(\.\.|\.git|build|\.codex[^/]*|keystore)/|_log\.txt$|-logs[^/]*\.txt$|_Conversation_Export\.md$') {
        throw "Unexpected input: $name"
    }
    if ($file.Extension -match '^\.(properties|xml|kt|kts|java|js|json|txt|md|ps1)$') {
        $patterns = @('BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY|gh[pousr]_[a-z0-9]{36}|github_pat_[a-z0-9_]{64}')
        if ($file.Extension -eq '.properties') {
            $patterns += '^\s*(meloxRelease\w+|storePassword|keyPassword|sdk\.dir)\s*[:=]'
        }
        if (Select-String -Quiet -LiteralPath $file.FullName -Pattern $patterns) {
            throw "Review possible local configuration or credential: $name"
        }
    }
    $entries.Add($name, $file.FullName)
}
$dist = Join-Path $root 'dist'
[IO.Directory]::CreateDirectory($dist) | Out-Null
$target = Join-Path $dist 'Lunora-source.zip'
$stream = [IO.File]::Open($target, [IO.FileMode]::Create, [IO.FileAccess]::Write)
try {
    $archive = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($name in ($entries.Keys | Sort-Object)) {
            $entry = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $entries[$name], $name)
            if ($name -eq 'gradlew' -or $name.EndsWith('.sh')) { $entry.ExternalAttributes = 0x81ED0000 }
        }
    } finally { $archive.Dispose() }
} finally { $stream.Dispose() }
Write-Output "$target ($($entries.Count) files)"
Get-FileHash -Algorithm SHA256 -LiteralPath $target
