import { PLEX_DISCOVER_URL } from "./constants";

const PLEX_IMAGE_PATH = /^\/(library|playlists|photo\/:\/transcode)[/?]/;

export interface ResolvedImageTarget {
  url: string;
  fallbackUrl: string | null;
  isExternal: boolean;
  normalizedSource: string;
  width: number | null;
  height: number | null;
  format: "webp" | "original";
}

function isAllowedExternalHost(hostname: string): boolean {
  return (
    hostname === "plex.tv" ||
    hostname.endsWith(".plex.tv") ||
    hostname === "image.tmdb.org"
  );
}

function isPlexHostedPhoto(url: URL): boolean {
  return (
    (url.hostname === "metadata-static.plex.tv" || url.hostname.endsWith(".plex.tv")) &&
    !/\/avatar(?:\/|$)/i.test(url.pathname)
  );
}

function parseDimension(value: number | string | null | undefined): number | null {
  if (value === null || value === undefined || value === "") return null;
  const parsed = typeof value === "number" ? value : Number(value);
  if (!Number.isInteger(parsed) || parsed < 1 || parsed > 4000) return null;
  return parsed;
}

function resolveDimensions(
  searchParams: URLSearchParams,
  dims?: { width?: number | null; height?: number | null }
): { width: number | null; height: number | null } {
  const rawWidth = searchParams.get("width");
  const rawHeight = searchParams.get("height");
  searchParams.delete("width");
  searchParams.delete("height");
  return {
    width:
      dims?.width !== undefined && dims?.width !== null
        ? parseDimension(dims.width)
        : parseDimension(rawWidth),
    height:
      dims?.height !== undefined && dims?.height !== null
        ? parseDimension(dims.height)
        : parseDimension(rawHeight),
  };
}

function buildPlexDirectUrl(
  plexServerUrl: string,
  cleanPath: string,
  token: string
): string {
  const baseUrl = plexServerUrl.replace(/\/+$/, "");
  const separator = cleanPath.includes("?") ? "&" : "?";
  return `${baseUrl}${cleanPath}${separator}X-Plex-Token=${encodeURIComponent(token)}`;
}

function buildPlexTranscodeUrl(
  plexServerUrl: string,
  sourceUrl: string,
  token: string,
  width: number | null,
  height: number | null
): string {
  const baseUrl = plexServerUrl.replace(/\/+$/, "");
  const params = new URLSearchParams();
  if (width !== null) params.set("width", String(width));
  if (height !== null) params.set("height", String(height));
  params.set("minSize", "1");
  params.set("upscale", "1");
  params.set("format", "webp");
  params.set("url", sourceUrl);
  params.set("X-Plex-Token", token);
  return `${baseUrl}/photo/:/transcode?${params.toString()}`;
}

function stripTokenParams(searchParams: URLSearchParams): void {
  for (const key of Array.from(searchParams.keys())) {
    if (/^x-plex-token$/i.test(key)) {
      searchParams.delete(key);
    }
  }
}

function hasTokenParam(searchParams: URLSearchParams): boolean {
  for (const key of searchParams.keys()) {
    if (/^x-plex-token$/i.test(key)) {
      return true;
    }
  }
  return false;
}

function parseAndValidateExternalUrl(rawPath: string): URL | null {
  let url: URL;
  try {
    url = new URL(rawPath);
  } catch {
    return null;
  }
  // External metadata images are public; never forward a Plex token off-server.
  if (
    url.protocol !== "https:" ||
    !isAllowedExternalHost(url.hostname) ||
    url.username ||
    url.password
  ) {
    return null;
  }
  stripTokenParams(url.searchParams);
  return url;
}

function parseAndValidateRelativePlexPath(rawPath: string): URL | null {
  if (
    !PLEX_IMAGE_PATH.test(rawPath) ||
    rawPath.includes("..") ||
    rawPath.includes("\\") ||
    /%2e/i.test(rawPath) ||
    /x-plex-token/i.test(rawPath)
  ) {
    return null;
  }

  let parsed: URL;
  try {
    parsed = new URL(rawPath, "http://plex.invalid");
  } catch {
    return null;
  }

  if (parsed.origin !== "http://plex.invalid" || parsed.pathname.startsWith("//")) {
    return null;
  }

  let decodedPathname: string;
  try {
    decodedPathname = decodeURIComponent(parsed.pathname);
  } catch {
    return null;
  }

  if (decodedPathname.includes("..") || decodedPathname.includes("\\")) {
    return null;
  }

  const normalizedPath = `${parsed.pathname}${parsed.search}`;
  if (!PLEX_IMAGE_PATH.test(normalizedPath) || hasTokenParam(parsed.searchParams)) {
    return null;
  }

  return parsed;
}

/**
 * Resolves an image path or external URL into a primary upstream fetch target
 * (using Plex's WebP transcoder when dimensions apply) and an optional fallback URL.
 */
export function resolveImageTarget(
  rawPath: string,
  token: string,
  plexServerUrl: string,
  dims?: { width?: number | null; height?: number | null }
): ResolvedImageTarget | null {
  if (rawPath.startsWith("http://") || rawPath.startsWith("https://")) {
    const url = parseAndValidateExternalUrl(rawPath);
    if (!url) return null;

    const { width, height } = resolveDimensions(url.searchParams, dims);
    const cleanExternalUrl = url.toString();

    if (isPlexHostedPhoto(url) && (width !== null || height !== null)) {
      return {
        url: buildPlexTranscodeUrl(plexServerUrl, cleanExternalUrl, token, width, height),
        fallbackUrl: cleanExternalUrl,
        isExternal: true,
        normalizedSource: cleanExternalUrl,
        width,
        height,
        format: "webp",
      };
    }

    return {
      url: cleanExternalUrl,
      fallbackUrl: null,
      isExternal: true,
      normalizedSource: cleanExternalUrl,
      width: null,
      height: null,
      format: "original",
    };
  }

  const parsed = parseAndValidateRelativePlexPath(rawPath);
  if (!parsed) return null;

  if (parsed.pathname.startsWith("/photo/:/transcode")) {
    const cleanTranscodePath = `${parsed.pathname}${parsed.search}`;
    return {
      url: buildPlexDirectUrl(plexServerUrl, cleanTranscodePath, token),
      fallbackUrl: null,
      isExternal: false,
      normalizedSource: cleanTranscodePath,
      width: null,
      height: null,
      format: "original",
    };
  }

  const { width, height } = resolveDimensions(parsed.searchParams, dims);
  const search = parsed.searchParams.toString();
  const cleanPath = search ? `${parsed.pathname}?${search}` : parsed.pathname;

  const directUrl = buildPlexDirectUrl(plexServerUrl, cleanPath, token);
  const isClearLogo = /\/clearLogo(?:\/|$)/i.test(parsed.pathname);

  if (isClearLogo || (width === null && height === null)) {
    return {
      url: directUrl,
      fallbackUrl: null,
      isExternal: false,
      normalizedSource: cleanPath,
      width: null,
      height: null,
      format: "original",
    };
  }

  return {
    url: buildPlexTranscodeUrl(plexServerUrl, cleanPath, token, width, height),
    fallbackUrl: directUrl,
    isExternal: false,
    normalizedSource: cleanPath,
    width,
    height,
    format: "webp",
  };
}

/** Returns the upstream URL for an allowed image path, or null if the path is not allowed. */
export function resolveImageUrl(
  path: string,
  token: string,
  plexServerUrl: string
): string | null {
  if (path.startsWith("http://") || path.startsWith("https://")) {
    const url = parseAndValidateExternalUrl(path);
    return url ? url.toString() : null;
  }

  const parsed = parseAndValidateRelativePlexPath(path);
  if (!parsed) return null;

  return buildPlexDirectUrl(
    plexServerUrl,
    `${parsed.pathname}${parsed.search}`,
    token
  );
}

const DISCOVER_IMAGE_PATH = /^\/library\/[\w-]+(\/[\w-]+)*$/;

/** Returns the Plex Discover URL for a relative Discover image path, or null if the path is not allowed. */
export function resolveDiscoverImageUrl(
  path: string,
  width: string | null,
  height: string | null
): string | null {
  if (!DISCOVER_IMAGE_PATH.test(path)) return null;
  const url = new URL(path, PLEX_DISCOVER_URL);
  for (const [key, value] of [
    ["width", width],
    ["height", height],
  ] as const) {
    const size = Number(value);
    if (Number.isInteger(size) && size > 0 && size <= 4000)
      url.searchParams.set(key, String(size));
  }
  return url.toString();
}
