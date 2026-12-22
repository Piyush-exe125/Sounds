# Sounds 4.0.0 · Lavalink AIO

One plugin JAR for Lavalink 4. Tested with Java 21. Keep just one Sounds JAR in the plugins directory. For Maven installation use [application.auto.yml](application.auto.yml).

[Download Sounds-4.0.0.jar](https://github.com/Piyush-exe125/Sounds/raw/refs/heads/main/Sounds-4.0.0.jar) · [Configuration](application.example.yml)

## 4.0.0 Playback recovery

Backup selection compares recording scores across providers for up to 160 ms after the first eligible match, within the existing search deadline. Exact ISRC matches can return immediately. Close durations earn a bonus after validation. Network, DNS and timeout failures are counted independently. Default recovery order is gnsearch,scsearch,jssearch,ytmsearch. Only registered audio sources can deliver backup audio. Environment overrides take precedence. YouTube extraction remains on youtube-source 1.18.2. A mirror is an alternate recording source, not proof of original playback.

## 3.1.4 YouTube playback

Adaptive ordering favors clients that delivered audio within two minutes. A failure removes that preference. Stream refresh now covers HTTP 502/503/504 within the existing one-reopen limit on eligible tracks. Failure counters can record multiple causes per attempt. Access restrictions can still prevent playback. The bundled extractor remains youtube-source 1.18.2.

## 3.1.3 invalid filters, YouTube IP blocks and empty searches

An invalid player filter, such as tremolo with frequency 0, makes Lavalink fail while building the filter chain. Lavalink reports that as "Something went wrong when decoding the track", so earlier versions treated it as a provider failure: they retried YouTube, searched mirrors and put healthy clients on cooldown. Sounds now recognises filter-chain failures, stops at once, leaves provider and client health untouched and fails the track with a message such as "Invalid player filter (tremolo): Frequency <= 0". GET /v4/sounds/providers reports these as filterErrors. Fix the payload in your bot. bot.mjs exports sanitizeFilters(filters), which drops out-of-range tremolo, vibrato and timescale values, and applyQuality now uses it.

When three different videos fail with login errors within 60 seconds, Sounds treats it as an IP or session block rather than three age-gated videos. YouTube then cools down as a whole for at least 180 seconds, mirror providers are tried first and the optional Discord webhook is notified. GET /v4/sounds/health reports youtubeIpFlags. A successful YouTube playback clears the cooldown. Check oauth, poToken and visitorData, or use a proxy or rotating IPv6 block, if it keeps happening.

A plain text search no longer returns nothing when every provider is on cooldown. Cooldowns now only reorder the providers, and all of them are tried again if none is left.

Set the dev.sounds logger to DEBUG to see every backup lookup result count and candidate score. This shows why "Sounds recovery no match" occurred.

## 3.1.1 YouTube recovery

One login failure now cools down only that video ID. Other YouTube tracks stay eligible. During the video cooldown, Sounds tries a matching provider first and can still probe the original when no match is found. Client priority accounts for failures after format selection. With monitoring enabled, check audioStarts and failedAfterFormat in GET /v4/sounds/engine. Only first audio frames count as starts.

When an auto-generated Mix fails, Sounds can load just the seed video if the list is exactly RD followed by the selected video ID and no index is specified. Successful playlists retain their selection. GET /v4/sounds/stats includes mixSeedRecoveries. This release does not change access requirements. A provider can still require sign-in or decline playback. The live test uses no private credentials and disables mirrors to measure original YouTube playback separately.

## 3.1.0 recovery and load protection

With monitoring enabled, Sounds checks for audio frames on each playback attempt. An empty retry after a seek can now trigger the next eligible mirror. GET /v4/sounds/providers reports emptyAttempts. GET /v4/sounds/quality includes output.providers with recentFirstFrame p50Ms and p95Ms across the last 128 successful starts per source. These timings measure frames entering Lavalink, excluding Discord delivery.

Set plugins.sounds.protection.overloadProtection to false to disable the new guard. By default Sounds skips speculative backup lookups when JVM CPU or heap usage reaches 90% or at least 16 searches are queued. Normal searches and playback recovery remain available. Check pool.skippedWarmups at GET /v4/sounds/performance.

## 3.0.0 YouTube playback engine

Sounds now selects the client order and audio format for non-live YouTube recordings handled by Sounds recovery. The bundled youtube-source 1.18.2 still loads metadata and formats, handles authentication and opens the stream. This is a custom playback layer. It does not implement an independent YouTube extractor or grant access to unavailable recordings.

Client priorities are per node. A failed format lookup lowers priority. Two consecutive failures push the client to the end for 45 seconds by default. Other clients stay available. Eligible stereo WebM Opus tracks are ranked by bitrate within the default audio track. When none qualify, the upstream format selection applies. The estimate measures format lookup time, not audio delivered to Discord.

Check authenticated GET /v4/sounds/engine and /v4/sounds/diagnostics while playing a recording. Compare routed, opusSelected, setupFailures and each client's formatsReady and formatErrors counters. These are in-memory metrics. An empty clients object at startup is expected. Set plugins.sounds.engine.enabled to false and restart to restore the original YouTube playback path while retaining mirror recovery. Live streams keep their existing path.

## Stability and diagnostics

For a manual upgrade, stop one node, move the previous Sounds JAR out of its plugins folder, install the new JAR and remove only the Sounds Maven dependency. Keep the existing private node settings. For a managed install use the 3.1.3 dependency instead and check SOUNDS_VERSION for an older override. Verify the version with GET /v4/info on each node before moving traffic.

The following settings live under plugins.sounds. Older configurations use these defaults.

| Setting | Default | Effect |
| --- | --- | --- |
| engine.enabled | true | Use the Sounds client and format selector. |
| engine.adaptivePriority | true | Reorder clients after failures or slow format responses. |
| engine.clientCooldownSeconds | 45 | Lower priority for 5 to 300 seconds after repeated failures. |
| engine.formatValidation | true | Check HTTPS stream URLs and reject zero-length formats. |
| audio.preferOpus | true | Prefer eligible stereo Opus audio. |
| playback.fallbackDelayMs | 500 | Wait 250 to 5000 ms before requesting backup metadata. |
| playback.warmFallback | true | After 500 ms by default without YouTube audio, prefetch metadata for an alternate recording. Requires caching, parallel search, recovery and a positive retry count. Up to two background searches may run. Disable to avoid extra provider calls. |
| playback.streamRefresh | true | One additional same-video reopen for an interrupted stream, including an early transport failure. |
| playback.maxRetries | 2 | Maximum mirror switches from 0 to 4. The stream refresh has a separate limit. |
| playback.mirrorTimeoutMs | 4000 | Budget for each mirror search round, from 500 to 10000 ms. Provider playback has separate timeouts. |
| mirror.strictVersions | true | Require matching version tags such as live, cover, jukebox and acoustic on mirrors. |
| protection.cooldownSeconds | 90 | Provider playback cooldown from 5 to 300 seconds. |
| protection.maxConcurrentPerProvider | 4 | Limit simultaneous uncached prefix lookups per engine from 1 to 8. |
| audio.masterHeadroomDb | 0 | Add 0 to 9 dB of headroom to processed Master presets only. ULTRAPRO preserves the original audio path. |

Use authenticated GET /v4/sounds/providers for aggregate client errors and provider lookup timings, /v4/sounds/performance for heap and pool usage and /v4/sounds/diagnostics for a combined snapshot. Client failures come from reported exceptions. Cooldowns apply to the provider. The bundled YouTube library implements the clients and cipher handling. Voice reconnects and node migration remain bot responsibilities.

## 0.8.1 playback recovery

With autoRecovery and midTrackRecovery enabled, an interrupted seekable YouTube recording gets one fresh playback attempt at the last position before mirror lookup. Login-only failures and live streams skip this retry. No new settings are required. This cannot grant access to unavailable media or repair Discord voice disconnects.

## 0.8.0 link recovery and song matching

For single YouTube links, Sounds first searches YouTube and YouTube Music for the exact video ID if normal lookup fails. If both miss, public oEmbed metadata can identify the song for a mirror search on other providers. Playlists and Mix URLs keep their existing selection behavior. Login restrictions still apply.

Shazam, Audiomack and JioSaavn song links can also use public metadata. JioSaavn pages may be unavailable in some regions. A resolved link can have unknown duration and does not guarantee playable audio. Mirrors may differ from the requested recording. Matching rejects conflicting valid ISRCs and filters short previews.

Set `plugins.sounds.playback.publicMetadata` to `false` to disable these public lookups. Inspect `publicMetadataMatches`, `videoLookupRetries` and `videoLookupMatches` at `GET /v4/sounds/stats`.

## 0.7.0 update

Use the 3.1.3 dependency and set plugins.sounds.audio.mode to ULTRAPRO. An existing ULTRA override keeps the previous ranking. The plugin runs in one JAR. Keep secrets on your private node.

- Ultra Pro favors official audio and penalizes signs of previews, demos and low quality reuploads. Backup queries start 100 ms apart. The bundled YouTube engine still negotiates stream formats. Search metadata cannot establish actual source fidelity or guarantee access.
- Original, Ultra and Ultra Pro leave the PCM signal untouched. For processed sound, use applyQuality(sessionId, guildId, "Studio Pro") from bot.mjs or send this player PATCH body.

```json
{"filters":{"pluginFilters":{"sounds":{"mode":"studiopro"}}}}
```

| Player mode | Sound |
| --- | --- |
| studiopro | Three linked stereo bands, de-essing and adaptive loudness |
| concert | Wider stereo with a guard against excessive side energy |
| deepbass | Low end boost that decreases with bass level |
| crystalvocal | Extra midrange presence |
| headphone | Reduced stereo width and softer highs |
| bollywood | Gentle midrange lift |
| punjabi | Bass and midrange lift |
| eq20 | 20 peaking bands with peak limiting and no automatic loudness adjustment |

The seven processed presets use 48 kHz K weighting and a rolling 400 ms loudness estimate, updated every 100 ms. The controller aims for -16 LUFS with limited gain. This is not integrated full-track normalization. A linked limiter uses four-times interpolated peaks and ten samples of lookahead. Peak estimates are not certified measurements. Extra DSP uses CPU and requires re-encoding.

For EQ, pass eq20(gains) from bot.mjs as the player filters object. Use 20 numbers from -9 to +9 dB in the order listed by GET /v4/sounds/quality under eqFrequenciesHz. The mastering counters measure processed samples, input overload and limiter activity across players. Provider activeAttempts tracks ongoing playback attempts.

With monitoring and playback.adaptiveBuffer enabled, a 250 ms to 5 second gap between consecutive input frames near an empty buffer temporarily increases the capacity of newly created buffers by up to two seconds, capped at 15 seconds. It leaves current players alone. Cooldowns expire automatically. The next request can try that provider again. Use nextTrack().warm(input) in your bot to prefetch queued metadata.

## Previous audio modes

The automatic download example uses port 25518. Keep your assigned port and credentials on upgrades. Replace only the dependency version if you already have a working 0.5.x configuration. Clear SOUNDS_VERSION if pinned. Restart and re-search tracks.

Ultra is the previous smart search and mirror preset. It scores recording metadata and observed startup reliability after five attempts. It has no additional DSP, preserving the opportunity for compatible Opus passthrough at unity volume. It cannot measure the bitrate of every remote source before playback. Original uses normal ranking without those bonuses. Explicit user-selected URLs keep their identity. Changing a player preset cannot change node-level source selection.

| Player preset | Audio behavior |
| --- | --- |
| ultra, original | Clear effects |
| studio | Dynamic vocal emphasis and linked stereo leveling |
| basspro | Bass boost that backs off as low-frequency energy rises |
| cinema | Stereo widening with short room reflections |
| night | Quieter RMS target with linked peak protection |

The older 0.6 processors use a sample limiter and four-point cubic peak estimation. This is not a certified true-peak or LUFS meter. Effects require decoding and re-encoding. Leave volume at 100 and effects off for unprocessed audio.

GET /v4/sounds/quality returns the configured output format, mode, recommended player filters, provider cache state and measured output. The average bitrate counts encoded payload bytes over cumulative audio time since startup. First-frame times are per-provider means from playback attempt to buffered audio. Success rates count attempts producing frames versus failures before frames. They exclude cancellations and do not measure Discord reception. Disable monitoring to skip the meter.

Node 20+ bots can import applyQuality and quality from bot.mjs. Call await applyQuality(sessionId, guildId) when a player is ready to apply the YAML default. Pass an optional third argument such as "studio" to override it. This resets player volume to 100 and replaces all filters. A YAML mode alone does not send a player PATCH. Other bots can PATCH {"filters":{"pluginFilters":{"sounds":{"mode":"studio"}}}} directly.

Provider caching defaults to 512 entries with a 600-second track TTL and 300-second list TTL. A separate smart-result cache holds up to 256 entries. The largest allowed provider cache is 2000. Avoid high sizes on memory-limited nodes. Use the documented YAML keys from application.auto.yml. Set parallelSearch to false to run the same lookup order serially within the original time budget.

For local files, run python3 media.py crossfade first.wav second.wav mix.flac --seconds 3 with FFmpeg installed. Use a fade shorter than either input. This renders an offline mix. Live Discord queue overlap requires a separate mixer.

## Playback recovery

Remove clients and clientOptions under plugins.youtube to use the built-in defaults. Keep your existing authentication and cipher settings. Explicit configuration takes priority. Standard YouTube OAuth enables the TV client automatically. Android VR uses separate credentials. Do not publish tokens. Client registration does not confirm a valid login. The underlying YouTube service can still reject a request. The plugin tries distinct providers using the full and cleaned title. YouTube and YouTube Music share a playback engine.

Look for Sounds recovery in the node log. A positive resumeMs means a seek was requested, not that Discord received audio. Seekable mid-song retries require matching metadata and durations within three seconds. A different edit can still have timing drift. No automatic retry on cancellation or live streams.

## Audio and discovery in 0.5.0

Both YAML presets use Opus quality 10 and HIGH resampling. No effect is enabled by default. Source quality, voice bitrate and network conditions still matter. To reduce sudden volume changes, send the following JSON in the Lavalink player PATCH after creating the player.

```json
{"filters":{"pluginFilters":{"sounds":{"mode":"balanced"}}}}
```

GET /v4/sounds/filters returns complete filter objects. Wrap one value in a filters property. Reapply after recreating a player. A new filters object replaces existing settings, so merge other filters when needed. Sending an empty filters object clears all effects.

- balanced and night use linked stereo RMS level control and a sample peak limiter. Night targets quieter playback. This is not offline LUFS mastering.
- limit controls peaks only. room adds a short reverb. slowedRoom combines room and timescale. The modes are mutually exclusive.
- off, vocal, bass, 8d, lofi, nightcore, karaoke, vaporwave, tremolo and vibrato are also available. Custom EQ uses Lavalink's equalizer.
- GET /v4/sounds/stats reports provider attempts, failures and mirrors with frames at five seconds. It cannot confirm Discord delivery.
- GET /v4/sounds/stations?name=BBC and /v4/sounds/podcasts?name=music return candidate HTTPS URLs. Review destinations and access rights before playback. Never forward the Lavalink password to media hosts. Use only trusted links and restrict node network access. The standalone example disables HTTP playback.
- For a trusted local feed, run `python3 media.py rss feed.xml show cdn.example.org > catalog.tsv` and set SOUNDS_CATALOG to the absolute TSV path before startup. Use sounds:catalog:show-1 for episode one. Use a new output path to preserve existing catalogs. For short local files, `python3 media.py trim input.wav trimmed.flac` trims edge silence with FFmpeg. Reversing buffers the file in memory. Live playback is unaffected.
- bot.mjs exports nextTrack(), preset(), autoplay(), stations(), podcasts() and lyrics(). Use one nextTrack() per guild, call warm(input) within 45 seconds of the end and take(input) to consume the loaded tracks. Call clear() on queue reset. These helpers require bot integration. They do not join voice, keep a player connected, or prebuffer audio. Set LL_URL and LL_PASSWORD privately.
- JioSaavn is optional. With authorized access, use the jio Spring profile and JIOSAAVN_SECRET_KEY. A registered JioSaavn source joins mirror search. Without it, jssearch: text uses YouTube Music and backups. This fallback does not resolve JioSaavn URLs.
- Mirroring rejects unrequested alternate versions, including slowed, karaoke and cover tracks. The result may still differ from the original recording.

## Playback diagnostics

Amazon Music track links now use public embed metadata. Duration can appear as zero when the page omits it. Apple and Amazon tracks use shorter searches for multi-artist releases. The Mirror output log samples audio frames five seconds after matching. This checks Lavalink output only. Discord voice delivery depends on the bot and voice connection.

## Automatic downloads

Use [application.auto.yml](application.auto.yml) with a private LAVALINK_SERVER_PASSWORD. Stop the node and move old LavaDSPX and duplicate Sounds files outside plugins before restarting. This preset downloads Sounds only. Clear SOUNDS_VERSION if pinned to an older build. Rebuild the queue after upgrading. New YouTube video, playlist and Mix URL results use startup recovery and preserve the selected track. The plugin cannot restore a player deleted by the bot or grant YouTube login access.

## Existing server or Pterodactyl

1. Stop the server and back up the existing configuration and plugins elsewhere.
2. Put only Sounds-3.1.3.jar in plugins/. Remove separate YouTube, SlugYZeon, NothingLink and LavaSrc downloads from the old config.
3. Copy application.example.yml to application.yml alongside Lavalink.jar. Set LAVALINK_SERVER_PASSWORD privately or replace the placeholder in your local file with a strong random password. Use the same password in your bot. Never commit this file.
4. The default address is 127.0.0.1 and the default port is 25518. On Pterodactyl set SERVER_ADDRESS to 0.0.0.0 and SERVER_PORT to the allocation, or set the values directly in the local YAML. Restrict connections to your bot. Use HTTPS for remote access.
5. Restart and check /v4/info with the Authorization header. Look for sounds under plugins. The bundled YouTube provider needs the legacy Lavalink YouTube source disabled as shown in the example.

## Fresh installation

Install Java 21 and Python 3.10+. Run once from the cloned repository.

```sh
python3 setup.py
cd node
java -jar Lavalink.jar
```

On Windows use python instead of python3. The installer downloads a pinned Lavalink server, verifies its SHA-256, copies the single AIO JAR and generates a password in node/application.yml. Existing node folders are preserved.

## YouTube mirrors

Use spsearch:, amsearch: or azsearch: followed by the artist and song, or pass supported Spotify, Apple Music and Amazon Music HTTPS links unchanged. sounds:sp:, sounds:apple:, sounds:amazon: and sounds:itunes: also work. SlugYZeon supplies Spotify and Amazon metadata by default. Apple searches and numeric song and album links use the iTunes catalog without a token. Album lookups request up to 200 entries. Availability depends on region and upstream services.

The queue retains the original catalog metadata, with sourceName sounds. On playback, the plugin starts with YouTube and adds YouTube Music, Gaana and SoundCloud at 180 ms intervals while a strong match is pending. YouTube and YouTube Music share one playback engine. It checks title, artist and duration. An alternative recording may be used if the primary source is unavailable. If a catalog search returns nothing, the original text goes to the regular YouTube-first search path. Links require real metadata. No provider login or subscription is included. Use only authorized material.

For Apple playlist links, enable the apple-api Spring profile and supply APPLE_MUSIC_TOKEN. For the optional Spotify API path enable spotify-api with SPOTIFY_CLIENT_ID and SPOTIFY_CLIENT_SECRET. To enable both, set SPRING_PROFILES_ACTIVE=apple-api,spotify-api and restart using this version's full YAML. Keep credentials private. GET /v4/sounds/mirrors shows aggregate lookup counters, not playback success.

## Faster startup in 0.3.2

Direct music searches give the requested provider 350 ms before starting a backup lookup. Smart searches give it 300 ms, and startup recovery starts the next eligible lookup after 180 ms. A backup may return before the preferred provider. Queries can reach additional providers and use more requests. The worker pool is limited to eight threads with 32 queued tasks. Normal lookups wait up to 4.5 seconds. Each recovery search defaults to 4 seconds and can return early on a match. For titles with featured artists the search includes the credited performer as well as the uploader. This bound excludes the provider playback call itself, URL resolution and catalog pre-processing.

Provider searches and public YouTube lists of up to 100 non-live items use the configured TTL. Simultaneous identical requests share the lookup. Each request gets fresh track clones. GET /v4/sounds/speed shows providerCacheHits, parallelBackups, timeouts and saturated counts. Smart results use trackTTL.

Run CheckSpeed with LavaPlayer on the build classpath for simulated slow search, repeat query and first-frame recovery measurements. Network latency and Discord audio are not simulated end to end.

## Playback recovery

Use the new configuration. Under lavalink.server.sources set youtube and soundcloud to false. Under plugins.sounds set managedSoundcloud to true. This registers SoundCloud after Sounds so direct scsearch requests can recover. Leave plugins.youtube.enabled true. Re-search queued songs after upgrading because existing encoded tracks keep their former handler.

Melo can send ytmsearch:Khat, ytsearch:Khat and scsearch:aarzu directly. A failed SoundCloud batch with unsupported formats triggers up to three individual lookups. On a failed search Sounds tries alternate engines. For supported encoded search results the source name becomes sounds. Playback may switch to a matching recording on another provider at most twice. Direct URLs outside supported handlers, live streams and non-encodable results do not get this protection. A replacement may be a different recording. Avoid duplicates by disabling bot-side retries for the same exception.

- SOUNDS_RECOVERY defaults to gnsearch,scsearch,jssearch,ytmsearch. YouTube and YouTube Music count as one engine. Configure native provider access for JioSaavn playback.
- SOUNDS_PROVIDERS sets the smart search order. Default is ytmsearch,ytsearch,gnsearch,scsearch,jssearch.
- GET /v4/sounds/health returns registered managers, retry counts, login errors, unsupported format errors and cooldowns. Two consecutive non-login playback failures trigger a configurable cooldown (90 seconds by default) for that engine. These are observations, not live uptime probes.
- Optional SOUNDS_DISCORD_WEBHOOK sends aggregate cooldown alerts at most once per minute. Leave unset to disable. Never commit a webhook URL.

The test suite uses synthetic providers, a real LavaPlayer executor and a silent Opus frame. It verifies the fallback code, not third-party availability. No login or subscription is provided by this plugin.

## Bot integration

Send the identifier unchanged to /v4/loadtracks. For Node 20+ see [bot.mjs](bot.mjs). Provide LL_PASSWORD and optionally LL_URL. Your bot handles voice, queueing and playback. Pass supported URLs directly.

| Identifier | Lookup |
| --- | --- |
| sounds:Kesariya Arijit Singh | YouTube Music, Gaana, then SoundCloud fallback |
| sounds:yt:Kesariya | ytsearch: |
| sounds:ytm:Kesariya or sounds:myt:Kesariya | ytmsearch: |
| sounds:sc:Kesariya | scsearch: |
| sounds:apple:Kesariya | Apple catalog via amsearch: |
| sounds:sp:Kesariya | Spotify metadata via spsearch: |
| sounds:gaana:Kesariya | gnsearch: |
| sounds:amazon:Kesariya | azsearch: |
| sounds:pandora:Hello | pdsearch: |
| sounds:itunes:Hello Adele | Apple India catalog metadata matched to a playback provider |

Append a duration in seconds to a smart query, for example `sounds:Hello Adele|295`. The cache holds 256 track references for two minutes. Search and initial playback can both fall back. A live audio stream can still fail after a successful lookup.

The AIO build omits NothingLink and Instagram. Additional LavaSrc aliases are disabled until configured with appropriate provider access. Avoid enabling a second Spotify or YouTube handler. See [LavaSrc configuration](https://github.com/topi314/LavaSrc/blob/4.8.3/application.example.yml). Some sources require credentials or subscriptions. Use authorized sources only. Provider lookups may send search terms to third parties including gaana-plugin-api.vercel.app and amazon-plugin-api.vercel.app.

## Verification

Run `python3 check.py` for a local status snapshot or `python3 check.py --live` to send sample queries. Enter the node password when prompted. The resulting sounds-status.html stays local. Empty results can indicate a disabled source or upstream failure. HTTP 401 means authentication failed. UnknownHostException indicates a DNS problem. Source registration and live playback are separate checks. Live audio was not verified in the build environment due to network failures.

Authenticated GET endpoints under /v4/sounds include status, routes, filters, lyrics?title=Hello&artist=Adele and radio?artist=Adele. Lyrics use LRCLIB. Radio returns Apple catalog suggestions for the bot to queue. Filters returns eight presets for player updates.

## Build and credits

Run `bash build.sh node/Lavalink.jar` with a JDK 21, Python 3.10+ and unzip. Tests cover ranking, Unicode, cache, routing, mock fallback and catalog parsing. The bundler verifies pinned provider downloads before packaging. Copy the rebuilt JAR into the node after stopping it.

Provider code comes from [youtube-source 1.18.2](https://github.com/lavalink-devs/youtube-source/tree/1.18.2), [LavaSrc 4.8.3](https://github.com/topi314/LavaSrc/tree/4.8.3) and [SlugYZeon 4.4.7](https://github.com/xylen-py/SlugYZeon/tree/4.4.7). See [licenses](notices/). Their plugin descriptors are replaced by a single Spring configuration.
