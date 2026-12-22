# Sounds 5.2.0

A single music plugin for Lavalink 4. Tested locally with Lavalink 4.2.2 and Java 21.

## Install

Choose one method.

- Maven — copy [application.auto.yml](application.auto.yml) to application.yml. Lavalink downloads the pinned version on startup. Change the version to upgrade.
- Manual — put [Sounds-5.2.0.jar](Sounds-5.2.0.jar) in plugins and copy [application.example.yml](application.example.yml) to application.yml.

Set LAVALINK_SERVER_PASSWORD in the hosting panel and use the same password in your bot. The default address is 127.0.0.1 and the default port is 25518. On container hosts set SERVER_ADDRESS to 0.0.0.0, use the allocated SERVER_PORT and restrict access to the bot. Keep a single Sounds version installed. The JAR includes youtube-source snapshot f45bbb7aebfcbc1c553769e04af6cd43afa8b7c3, LavaSrc and SlugYZeon. Avoid duplicate plugin installations.

## Playback

| Identifier | What happens |
| --- | --- |
| sounds:Anuv Jain Husn | Searches multiple providers and ranks matches. |
| ytsearch:Husn | Searches YouTube. |
| ytmsearch:Husn | Searches YouTube Music. |
| scsearch:Husn | Searches SoundCloud. |
| gnsearch:Husn | Searches Gaana when available. |
| jssearch:Husn | Uses configured JioSaavn or searches Gaana, SoundCloud, YouTube Music and YouTube in that order without a JioSaavn key. |
| spsearch:Husn, amsearch:Husn, azsearch:Husn | Looks up Spotify, Apple Music or Amazon Music metadata and searches for matching audio. |

Provider availability and authentication vary. A search hit does not verify a playable stream. The legacy YouTube and SoundCloud switches are disabled because the bundle supplies those managers.

- YouTube and YouTube Music searches, direct links and Mix tracks stay on YouTube. Only exact video ID metadata recovery and same-stream refresh remain. Other catalogs retain audio mirroring.
- Search caches recent matches and shares concurrent lookups.
- Playback prefers stereo Opus when available and ranks clients by recent audio starts.
- Recovery can refresh an interrupted stream once. Backup matching checks recording ID, artist, title, duration and version. A substitute may differ or be unavailable.
- Health tracking temporarily lowers priority for failing providers. Check /v4/sounds/diagnostics with Lavalink authorization.
- Standard Lavalink filters and optional Sounds presets remain available. Multi-node placement and migration belong to the bot.

## Upgrade from 4.0.0

Version 5 removes the lyrics, radio, stations and podcasts endpoints, related bot.mjs exports and outgoing cooldown webhooks. Keep 4.0.0 if an integration depends on them. Previous Maven artifacts remain available. Preserve any custom authentication and provider settings when merging YAML.

## Test

Run bash checks/run.sh for regression tests and bash checks/youtube.sh for live original-stream probes. Neither validates a Discord voice session. Use bash build.sh Lavalink.jar to rebuild.

For keyless search, leave plugins.lavasrc.sources.jiosaavn disabled. Public JioSaavn song links require accessible title and artist metadata. If a page is blocked, try jssearch:Artist Song. This mode uses other providers for audio and does not supply native JioSaavn streams as YouTube backups.

## Instagram and audio settings in 5.2.0

Pass a public https://www.instagram.com/reel/SHORTCODE/ or /p/ video URL directly to Lavalink. Set plugins.sounds.instagram.enabled to false to disable. Only public pages exposing an Instagram or Facebook CDN MP4 in Open Graph metadata work. Private content, login pages, redirects, image posts and adaptive-only media are unsupported. No account cookies are required. The MP4 downloads to a temporary file before decoding, up to 48 MiB with four concurrent requests. Duration is unknown at load time. Allow temporary disk space and outbound HTTPS. Local and HTTP sources can stay disabled.

Search starts the next provider after 150 ms for sounds: or 180 ms for routed searches when parallel search is enabled. Catalog matching uses 100 ms. Explicit YouTube requests stay YouTube-only. When Opus is below 96 kbps and a valid default stereo alternative has more than twice its bitrate, the engine keeps the higher-rate alternative. Audio probes use generated test tones, not live Instagram or Discord.
