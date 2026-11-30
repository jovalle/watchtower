const repository = "jovalle/watchtower";
const apk = "watchtower-tv.apk";
const checksum = `${apk}.sha256`;
const stableTag = /^v(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)$/;
const versionOrder = new Intl.Collator("en", { numeric: true });
const refreshInterval = 5 * 60_000;
const retryInterval = 60_000;
const maxStaleAge = 60 * 60_000;

interface GitHubRelease {
  tag_name: string;
  draft: boolean;
  prerelease: boolean;
  published_at: string | null;
  assets: { name: string; state: string; size: number }[];
}

let lastRelease: { url: string; checkedAt: number } | undefined;
let refreshAfter = 0;
let pending: Promise<void> | undefined;

async function refreshRelease(): Promise<void> {
  try {
    const response = await fetch(`https://api.github.com/repos/${repository}/releases?per_page=100`, {
      headers: { Accept: "application/vnd.github+json" },
      signal: AbortSignal.timeout(5_000),
    });
    if (!response.ok) throw new Error(`GitHub releases returned ${response.status}`);

    const data: unknown = await response.json();
    if (!Array.isArray(data)) throw new Error("GitHub releases returned an invalid list");

    let latest: string | undefined;
    for (const release of data as GitHubRelease[]) {
      if (release?.draft !== false || release.prerelease !== false) continue;
      if (typeof release.published_at !== "string" || !Number.isFinite(Date.parse(release.published_at))) continue;
      const tag = release.tag_name;
      if (typeof tag !== "string" || !stableTag.test(tag) || !Array.isArray(release.assets)) continue;
      if (latest && versionOrder.compare(tag, latest) <= 0) continue;

      const uploaded = new Set(release.assets
        .filter((asset) => asset?.state === "uploaded" && Number.isFinite(asset.size) && asset.size > 0)
        .map((asset) => asset.name));
      if (uploaded.has(apk) && uploaded.has(checksum)) latest = tag;
    }

    const checkedAt = Date.now();
    lastRelease = latest
      ? { url: `https://github.com/${repository}/releases/download/${latest}/${apk}`, checkedAt }
      : undefined;
    refreshAfter = checkedAt + refreshInterval;
  } catch {
    // A temporary GitHub failure can still use the last successful lookup.
    refreshAfter = Date.now() + retryInterval;
  }
}

export async function resolveAndroidRelease(): Promise<string | null> {
  if (!pending && Date.now() >= refreshAfter) {
    pending = refreshRelease().finally(() => { pending = undefined; });
  }
  await pending;
  if (!lastRelease || Date.now() - lastRelease.checkedAt >= maxStaleAge) return null;
  return lastRelease.url;
}
