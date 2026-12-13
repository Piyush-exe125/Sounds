# Sounds 0.2.0 · private node kit

## Fresh setup / Windows or Linux

Use Java 21 and Python 3.10+. Run java -version first. Extract the entire ZIP. From the extracted folder run

    python setup.py
    cd node
    java -jar Lavalink.jar

Linux par python ki jagah python3 use kar sakte ho. Installer downloads roughly 157 MB and checks SHA-256 before creating node/. Run only once in a fresh folder. For restarts use only the last two commands. The server password is generated in node/application.yml. Keep this file private. The example template uses an environment variable instead. Don't share secrets or logs containing queries.

The installer downloads Lavalink 4.1.1, YouTube 1.18.2, LavaSrc 4.8.3, NothingLink v1.0.6 (reports amazonmusic-plugin 1.0.0) and SlugYZeon 4.4.7. Third-party JARs execute in the same JVM. Review setup.py and provider policies before use. A private node still sends queries to external services. Amazon uses us2.leonodes.xyz and Gaana references gaana-plugin-api.vercel.app. Disable those sources if unwanted. No external cipher service required for startup.

## Existing node / Pterodactyl

Back up application.yml and plugins first. Stop the node. For a fresh Pterodactyl Lavalink server, run setup.py on your PC, then upload the CONTENTS of node/ into its server root. Use Java 21, set server.address to 0.0.0.0 inside the container, server.port to the allocated port and startup JAR to Lavalink.jar. Allow only your bot host via private networking or firewall. Use TLS for remote access. Check that your egg does not replace the config or download other plugin versions on startup.

For an existing custom node merge only the relevant settings. Never install two versions of one source or configure auto-download alongside local JARs. Remove Sounds 0.1.0 before adding 0.2.0. Keep lavalink.server.sources.youtube false and plugins.youtube.enabled true. Restart. Rollback by restoring the backup. Keep HTTP and local sources off for untrusted bot input.

## Discord bot connection

Same machine, outside containers: host 127.0.0.1, port 2333, secure false, password from generated YAML. Separate containers must use an address reachable from the bot. Same PC and same container are different cases. No Discord token goes into Lavalink. Existing bot must connect to voice, manage queue and submit encoded tracks. bot.mjs is a Node 20+ helper. Use load(query) with LL_PASSWORD and optionally LL_URL. It returns an array of Lavalink track objects. Send the first track's encoded field to your player. Only enqueue user-authorized playlists. Do not let a client library prepend ytsearch: to an existing prefix.

## Search routing

Plain sounds:Kesariya Arijit Singh tries ytmsearch then ytsearch then scsearch. Set SOUNDS_PROVIDERS to a comma-separated list of search prefixes without colons to customize. Add |268 for an optional duration in seconds. Scores use title and artist, duration and version penalties. Fallback covers lookup only. Up to 256 track references cached for 120 seconds. Forced source aliases forward directly and preserve search lists. Pass supported platform HTTPS links as raw identifiers without a prefix.

| Example | Forwarded to | Setup |
|---|---|---|
| sounds:yt:Kesariya | ytsearch: | YouTube plugin |
| sounds:myt:Kesariya or sounds:ytm:Kesariya | ytmsearch: | YouTube Music |
| sounds:sc:Kesariya | scsearch: | SoundCloud |
| sounds:gaana:Kesariya | gnsearch: | SlugYZeon |
| sounds:amazon:Kesariya | amzsearch: | NothingLink |
| Instagram Reel URL | raw | NothingLink |
| Bandcamp / Vimeo URL | raw | Lavalink |
| sounds:sp:Kesariya | spsearch: | LavaSrc Spotify |
| sounds:apple:Kesariya | amsearch: | LavaSrc Apple Music |
| sounds:jio:Kesariya | jssearch: | LavaSrc JioSaavn |
| sounds:pandora:Hello | pdsearch: | NothingLink |
| sounds:deezer:Hello | dzsearch: | LavaSrc |
| sounds:tidal:Hello | tdsearch: | LavaSrc |
| sounds:qobuz:Hello | qbsearch: | LavaSrc |
| sounds:yandex:Hello | ymsearch: | LavaSrc |
| sounds:vk:Hello | vksearch: | LavaSrc |

Spotify, Apple, JioSaavn, Pandora and the last five rows are OFF by default. Set credential environment variables in the Lavalink process, enable the matching source in node/application.yml and restart. Spotify requires SPOTIFY_CLIENT_ID and SPOTIFY_CLIENT_SECRET. Apple uses APPLE_MUSIC_TOKEN. These are metadata mirrors with playback dependent on another audio provider. JioSaavn requires an authorized JIOSAAVN_KEY. Without it enabling the source prevents startup. Pandora uses PANDORA_CSRF and plugins.pandora.enabled. For the other providers add their provider-specific credentials and settings from https://github.com/topi314/LavaSrc/blob/4.8.3/application.example.yml before enabling. Alias availability alone does not grant audio access. For optional webhook logs set DISCORD_WEBHOOK and plugins.nothinglink.webhookEnabled. Search logging stays off.

## Diagnostics and API

Open a second terminal in the extracted folder. Run python check.py for local health or python check.py --live to send sample lookups to configured sources. Set LL_URL for a remote HTTPS node. Enter password when prompted. Open sounds-status.html for a static status dashboard. Search or track indicates lookup success only. Empty means disabled, missing results or provider failure. Error means inspect server logs. UnknownHostException indicates a DNS issue. 401 means wrong password. Test actual voice output through your bot.

Authenticated GET endpoints use the Lavalink Authorization header.

- /v4/info lists installed plugins and source managers.
- /v4/sounds/status shows counters. /v4/sounds/routes lists aliases, including disabled providers.
- /v4/sounds/lyrics?title=Hello&artist=Adele requests LRCLIB plain and synced lyrics.
- /v4/sounds/radio?artist=Adele&exclude=Hello requests artist suggestions from Apple iTunes India. Your bot chooses what to queue.
- /v4/sounds/filters returns eight presets. Pass one as the filters object in a player update. An empty object resets filters.

Optional catalog mapping for trusted deployments only: set SOUNDS_CATALOG to a UTF-8 TSV file of lowercase IDs and owned HTTPS audio URLs separated by a tab. sounds:catalog:demo redirects to the configured demo URL. Requires an appropriate URL source. The general HTTP source is off by default. Do not enable unrestricted URL loading for untrusted clients. No CDN hosting or audio downloads included.

## Verification and build

The fresh installer and five plugins started on Java 21. Registration, authenticated routes, routing tests, mock fallback, caching, ranking and the diagnostic report passed. Live YouTube, YTM and SoundCloud searches hit DNS failures here. Gaana and Amazon searches were empty. No live voice, paid-source access, lyrics, recommendations, webhook delivery or external catalog playback verified. This package does not include a hosted management panel, a cipher server or native implementations of the third-party sources.

Rebuild on Linux with JDK 21, unzip and zip using bash build.sh node/Lavalink.jar. The build runs Check before packaging. Restart with the newly built JAR copied into node/plugins.
