# Local Network Access

Run the publisher on the LAN host that can reach Watchtower's local or Docker-published port. Linux hosts need Avahi and its `avahi-publish-address` and `avahi-publish-service` commands. macOS uses the system `dns-sd` command. The publisher supports one private IPv4 LAN link per instance.

From the repo root, after starting Watchtower:

```sh
node apps/web/scripts/lan/serve.mjs
```

The publisher reads the app's readiness endpoint before opening an HTTP listener or registering DNS-SD. On HTTP deployments it binds port 80 on the selected LAN address and publishes `watchtower.local` and `_watchtower._tcp.local.`. The separate listener forwards the public host and protocol to Watchtower on loopback. It only accepts requests from the selected subnet. If the host cannot bind port 80, the publisher verifies and advertises the direct LAN IP and published port instead. If another device owns the name, it advertises the working IP address.

| Environment | When to set it |
| --- | --- |
| `WATCHTOWER_PORT` | Host-published port if it differs from 9001. A host-run app may use its existing `PORT`. |
| `WATCHTOWER_LAN_INTERFACE` | Interface to use when more than one private LAN address is present. |
| `WATCHTOWER_LAN_HTTPS_URL` | Existing client-reachable HTTPS origin, including its port if it differs from 443. |
| `DATA_PATH` | Shared data directory if the host app uses a non-default path or the container volume is elsewhere. |

On a bare host, point the publisher at the app's actual loopback listener and use the same data directory for both processes. With `docker-compose.yml`, run the publisher outside the container. The container continues to listen on 9001, and `WATCHTOWER_PORT` selects the host-side published port. The default Docker data mount is `apps/web/data` on the host. The publisher's service account must be able to write its `lan/` status directory, and Watchtower must be able to read it.

The host may require a service capability to bind port 80. Give the publisher only the permission it needs, or keep the verified published-port fallback. On HTTPS deployments, supply the already working HTTPS origin. The host publisher verifies that origin with normal TLS validation before advertising it. It keeps the configured HTTPS path and does not open the port 80 proxy.

Open **Settings → Server Administration → Local Network Access** as the Plex server owner to see the working URL or IP fallback. Refresh the page after a change. If multicast is filtered but peer IP traffic is allowed, use the IP fallback. Client isolation that also blocks IP traffic requires a reachable routed or HTTPS deployment.

The publisher checks for address and readiness changes periodically and unregisters when stopped by SIGINT or SIGTERM. Android setup validates that a discovered server supports the app's API version and pairing. Release Android builds continue to require HTTPS and a platform-trusted certificate. Debug builds can pair over HTTP.

## Test Deployment

Use a separate instance and data directory on a test LAN before enabling the publisher on your regular network. For a bare host and a bridged Compose deployment, verify:

1. Open the advertised URL from a phone and a second computer and complete Plex sign-in.
2. On Android, check the setup discovery list and select the advertised server. Use a debug build for HTTP or a release build with the verified HTTPS origin.
3. Repeat with port 80 already in use, a competing mDNS name, and multicast filtering. Check the reported direct URL from a peer.
4. For HTTPS, verify the existing origin, certificate, and secure cookie behavior. Stop the publisher and verify that the advertisement disappears and Settings reports it stopped.

Bonjour and Docker port publication use different network scopes. The host publisher advertises the reachable host-side endpoint on the LAN. [Bonjour Concepts](https://developer.apple.com/library/archive/documentation/Cocoa/Conceptual/NetServices/Articles/about.html) · [Docker Port Publishing](https://docs.docker.com/engine/network/port-publishing/)
