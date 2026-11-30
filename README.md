<div align="center">
  <img src=".github/assets/w-cropped.png" alt="Watchtower" height="240">

  <h1>Watchtower</h1>

  <p><strong>A modern streaming interface for your Plex library</strong></p>

  <p>
    <a href="https://github.com/jovalle/watchtower/releases"><img src="https://img.shields.io/github/v/release/jovalle/watchtower?style=for-the-badge&color=f59e0b" alt="Release"></a>
    <a href="https://github.com/jovalle/watchtower/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/jovalle/watchtower/ci.yml?branch=main&style=for-the-badge&label=build" alt="Build Status"></a>
    <a href="https://github.com/jovalle/watchtower/blob/main/LICENSE"><img src="https://img.shields.io/github/license/jovalle/watchtower?style=for-the-badge&color=f59e0b" alt="License"></a>
  </p>

  <p>
    <img src="https://img.shields.io/badge/docker-%230db7ed.svg?style=for-the-badge&logo=docker&logoColor=white" alt="Docker">
    <a href="https://watchtower.zip"><img src="https://img.shields.io/badge/webapp-f59e0b?style=for-the-badge&logo=googlechrome&logoColor=white" alt="Web"></a>
    <img src="https://img.shields.io/badge/android%20tv-%233DDC84.svg?style=for-the-badge&logo=android&logoColor=white" alt="Android TV">
  </p>
</div>

---

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/2728/512.gif" height="24"> Overview

Watchtower delivers the iconic streaming experience for your personal Plex media library. Hero imagery, smooth animations, clean typography, and pixel-perfect spacing make it look and feel like Netflix, with your own content.

Playback progress syncs with Plex across all your devices. TMDB integration surfaces recommendations and rich metadata with graceful fallback when not configured.

It is living proof that you can have a beautiful, user-friendly interface for your media without sacrificing control, privacy, or ownership. Reject the enshittification.

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/1f3ac/512.gif" height="24"> Features

- **Netflix-style browsing**: Continue Watching, Recently Added, and optional TMDB Trending rows
- **Built-in HLS player**: Quality, audio track and subtitle selection, resume playback, and real-time Plex progress sync
- **Rich metadata**: Cast & crew, IMDb ratings, user ratings, and TMDB recommendations
- **Unified watchlist**: Aggregate Plex and configured Trakt and IMDb watchlists in one view
- **Lists support**: Browse your Plex playlists and collections
- **TV show navigation**: Season/episode browsing with On Deck integration
- **Responsive design**: Optimized for desktop, tablet, and mobile
- **Android**: Native app for Android TV, Google TV, and phones. See the [Android installation guide](apps/android/README.md#install-watchtower).

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/1f4f8/512.gif" height="24"> Screenshots

<p align="center">
  <img src=".github/assets/screenshots/home.png" alt="Watchtower web home with a featured title and Continue Watching" width="100%">
  <br><em>Home: Featured titles and Continue Watching</em>
</p>

<p align="center">
  <img src=".github/assets/screenshots/watchlist.png" alt="Watchlist in My Stuff with source, type, and availability filters" width="100%">
  <br><em>Watchlist: Unified view of Plex, Trakt, and IMDb watchlists</em>
</p>

<p align="center">
  <img src=".github/assets/screenshots/android-tv.png" alt="The Resident season and episode browsing on Watchtower Android TV" width="100%">
  <br><em>Android TV: Browse seasons and episodes on the big screen</em>
</p>

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/1f680/512.gif" height="24"> Quick Start

### Docker (Recommended)

```bash
# Clone and launch
git clone https://github.com/jovalle/watchtower.git
cd watchtower/apps/web
docker compose up -d

# Visit http://localhost:9001 once, then get the setup code
docker compose logs watchtower | grep -A2 'setup code'
```

Sign in with the Plex account that owns your server, enter the setup code, and pick a server connection. The code is printed after the first request and changes on restart until setup is complete. Watchtower saves the server and its token under `apps/web/data/config`, so setup survives restarts. Other users see a "not set up yet" notice until you finish. You can change the server later from **Settings → Server Administration**. The container runs as UID/GID `1001:1001`, so its `./data` bind mount must be writable by that user.

### Local Development

Use Node.js 22.22.2 or later on 22.x, 24.15.0 or later on 24.x, or 26 and newer. Install [Bun](https://bun.sh) and [just](https://just.systems). The pre-commit hook requires Git 2.32 or newer.

```bash
cd apps/web
bun install --frozen-lockfile
cp .env.example .env.local  # First time only; fill in optional service credentials
just serve
```

Open `http://127.0.0.1:9001`. On first setup, the first request prints a setup code in the terminal. `just serve` runs Remix/Vite with live reload for UI and server-route edits; it does not require a production build. Keep the same hostname and port while signing in through Plex.

For Seerr pages, set `SEERR_URL` and `SEERR_API_KEY` in `.env.local` (the API key is in Seerr's **Settings → General**). Vite loads this ignored file automatically; restart `just serve` after changing credentials. Existing `.env` values are also loaded, with `.env.local` taking precedence. Keep secrets unprefixed: `VITE_` variables are exposed to the browser. Plex login and first-time server setup are still required.

Use `just serve 9021` if port 9001 is occupied. For testing on another device on your network, explicitly bind all interfaces with `just serve 9021 0.0.0.0` and open your computer's LAN address on that device. Development uses your configured services and local data; requests and playback actions affect those services.

Run `just check` for lint, TypeScript, and tests, or `just test` for tests alone. `just build` followed by `just start` evaluates a production build without live reload. Run `just` to list recipes. Without just, the equivalent dev command, run from `apps/web/`, is `bun run dev --host 127.0.0.1 --port 9001 --strictPort`.

### Repository Layout

- `apps/web/`: Remix web app and server, its tests, and the local TV E2E harness
- `apps/android/`: Android app for TVs and phones, its native API contract fixtures, and device and release scripts
- `contracts/`: Native API v1 JSON fixtures shared by the web server tests and the Android client tests

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/26a1/512.gif" height="24"> Environment Variables

All optional. The Plex server and token are configured at `/setup`, not through the environment.

| Variable         | Description                                                                                                                                          |
| ---------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| `SESSION_SECRET` | Secret for session cookies. Default: generated and saved to `DATA_PATH/config/session-secret`                                                        |
| `DATA_PATH`      | Data directory for config and caches (default: `/data` in production, `./data` otherwise)                                                            |
| `PLEX_CLIENT_ID` | Client identifier (default: `watchtower-001`)                                                                                                        |
| `PORT`           | Server port (default: `9001`)                                                                                                                        |
| `SECURE_COOKIES` | Secure cookies; defaults to `true` in production and `false` otherwise. The supplied Compose file defaults to `false`; set it to `true` behind HTTPS |
| `TRUST_PROXY`    | Trusted proxies for native pairing limits (Express names/CIDRs or hop count; unset trusts only the socket peer)                                      |
| `TMDB_API_KEY`   | TMDB API key for recommendations and logos ([get free key](https://developer.themoviedb.org))                                                        |
| `OMDB_API_KEY`   | OMDb API key for IMDb, Rotten Tomatoes, and Metacritic ratings                                                                                       |
| `SEERR_URL`      | Seerr/Overseerr/Jellyseerr base URL; requires `SEERR_API_KEY`                                                                                        |
| `SEERR_API_KEY`  | Server-only Seerr API key; requires `SEERR_URL`                                                                                                      |

A complete, valid `SEERR_URL` and `SEERR_API_KEY` environment pair takes precedence over saved **Settings → Integrations** values. Environment credentials are not written to disk by reading settings or saving another integration. Remove the environment pair and restart to use saved settings again; incomplete or invalid environment values also fall back to saved settings. For production, supply variables to the server process; `just start` does not load `.env.local`. Docker's `--env-file` passes variables to `docker run`, but the supplied Compose file passes only the variables listed in its `environment` section. Add others there or in a Compose override, or configure integrations in Settings.

Trakt is enabled only by a saved client ID and secret in Settings → Integrations. A legacy `TRAKT_CLIENT_ID` environment value no longer enables requests; move existing credentials into Integrations to keep using Trakt. Users also need a watchlist username for list imports.

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/1f6a8/512.gif" height="24"> Security Note

> [!NOTE] > **Plex login may warn about an unfamiliar location**
>
> Watchtower uses Plex's hosted sign-in and completes the authorization from the Watchtower server. If Plex reports an unfamiliar login, verify that it corresponds to a sign-in you initiated before approving it.

> [!CAUTION] > **Plex "Networks without auth" can weaken Plex access controls**
>
> If your Plex server has IP addresses or networks configured in **Settings → Network → List of IP addresses and networks that are allowed without auth** (e.g., `192.168.1.0/24`), be aware that Watchtower proxies requests to Plex on behalf of users. This means Plex sees the requests originating from the Watchtower server's IP address, not the end user's.
>
> If the Watchtower host is within an allowed subnet, Plex may treat requests from that host as trusted and bypass its usual authentication or library restrictions. Watchtower still requires Plex sign-in and checks access to the configured server, but do not rely on Plex's per-user restrictions for requests from a trusted network.
>
> **Recommendation:** Review your Plex network settings and avoid including the Watchtower host's subnet in the "allowed without auth" list unless this behavior is intentional.

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/1f433/512.gif" height="24"> Docker Deployment

```bash
# Build and run manually from apps/web/
cd apps/web
docker build -t watchtower .
docker run -d -p 9001:9001 -v "$PWD/data:/data" \
  --name watchtower watchtower

# Or use Docker Compose
docker compose up -d        # Start
docker compose logs -f      # View logs
docker compose down         # Stop
```

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/1f52e/512.gif" height="24"> Roadmap

Features in progress and ideas for future releases:

### Apps & Distribution

- [x] **Android TV app**: Native app for Android TV and Google TV
- [ ] **Android TV distribution**: Publish the app through Google Play or Downloader
- [ ] **In-app updates**: Explore a way to notify users about and install new releases
- [ ] **Public demos**: Offer a privacy-safe web demo and a browser-based TV app showcase
- [ ] **Public website**: Add release information, Android TV installation instructions, and shortcuts to requests, joining, and the dashboard

### Media Server Support

- [ ] **Jellyfin integration**: First-class support for Jellyfin as an alternative to Plex
- [ ] **Multi-server**: Connect multiple media servers simultaneously

### Watchlist & Discovery

- [ ] **Letterboxd sync**: Import watchlists from the film community's favorite platform
- [ ] **Simkl integration**: Sync with Simkl for anime and TV tracking
- [ ] **TMDb lists**: Browse and import TMDb curated lists
- [ ] **TasteDive recommendations**: "If you liked X, you'll love Y" suggestions
- [x] **IMDb and TMDB links**: Open available provider pages from web title details
- [ ] **More title provider links**: Add links to TVDb, Rotten Tomatoes, and other providers

### Playback & Requests

- [ ] **Per-show language preferences**: Remember audio and subtitle choices for each show instead of selecting them for every episode
- [x] **Request and issue lists**: Browse and filter requests and issues
- [x] **Title requests**: Request movies and shows from title details through Seerr
- [ ] **Request management**: Continue refining the lists and make new requests easier to start from the Requests page
- [x] **Android TV version details**: Show the app version and build in settings
- [ ] **Settings details**: Add credits and per-show preferences

### Enhanced Features

- [x] **Watch party**: Synchronized viewing with friends
- [ ] **Offline mode**: Download media for offline playback
- [ ] **Smart playlists**: Auto-generated playlists based on mood, genre, or watch history
- [ ] **Statistics dashboard**: Viewing habits, most-watched genres, watch time analytics (all private and local)
- [ ] **Live TV**: Explore OTA support

### Administration & Security

- [x] **Non-root container**: Run the app as a non-root user with dropped capabilities in Docker Compose
- [ ] **Security audit**: Review permissions and support least-privilege deployments, including read-only media access
- [ ] **Audit report**: Make audit findings available for review
- [ ] **Media management**: Explore corruption detection, cleanup, download streaming, and hard-link imports that preserve seeding
- [ ] **Media automation**: Explore bringing more request and media-management workflows into Watchtower

Have a feature request? [Open an issue](https://github.com/jovalle/watchtower/issues)

## <img src="https://fonts.gstatic.com/s/e/notoemoji/latest/1f49a/512.gif" height="24"> License

MIT
