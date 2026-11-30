import { useState, useEffect, useCallback, useRef } from "react";
import { Film, ImageOff, RefreshCw, AlertTriangle, Clock } from "lucide-react";

interface ProxiedImageProps {
  src: string;
  alt: string;
  className?: string;
  loading?: "lazy" | "eager";
  /** Fallback image URL to use if the main image fails */
  fallback?: string;
  /** Whether to show an interactive Retry button when loading fails (default false for card thumbnails) */
  interactiveRetry?: boolean;
}

type ImageStatus = "loading" | "loaded" | "error" | "retrying";
type ErrorType = "rate_limited" | "not_found" | "plex_error" | "network_error" | "unknown";

interface ImageError {
  type: ErrorType;
  message: string;
  retryAfter?: number;
}

/**
 * Image component with error handling, loading states, and retry logic.
 * Designed for images loaded through the Plex proxy API.
 */
export function ProxiedImage({
  src,
  alt,
  className = "",
  loading = "lazy",
  fallback,
  interactiveRetry = false,
}: ProxiedImageProps) {
  // Initialize state based on whether src is valid
  const [status, setStatus] = useState<ImageStatus>(() => src ? "loading" : "error");
  const [error, setError] = useState<ImageError | null>(() =>
    src ? null : { type: "not_found", message: "No image URL" }
  );
  const [retryCount, setRetryCount] = useState(0);
  const [currentSrc, setCurrentSrc] = useState(src || "");
  const retryTimeoutRef = useRef<NodeJS.Timeout | null>(null);
  const maxRetries = 2;

  // Reset when src changes
  useEffect(() => {
    // Handle empty/missing src immediately - don't try to load
    if (!src) {
      setStatus("error");
      setError({ type: "not_found", message: "No image URL" });
      setCurrentSrc("");
      return;
    }

    setStatus("loading");
    setError(null);
    setRetryCount(0);
    setCurrentSrc(src);

    return () => {
      if (retryTimeoutRef.current) {
        clearTimeout(retryTimeoutRef.current);
      }
    };
  }, [src]);

  const handleLoad = useCallback(() => {
    setStatus("loaded");
    setError(null);
  }, []);

  const handleError = useCallback(async () => {
    // Try to determine error type by fetching with HEAD
    let errorInfo: ImageError = {
      type: "unknown",
      message: "Failed to load image",
    };

    // Only check error details for proxy URLs
    if (src.includes("/api/plex/image")) {
      try {
        const response = await fetch(src, { method: "HEAD" });

        if (!response.ok) {
          if (response.status === 429) {
            const retryAfter = response.headers.get("Retry-After");
            errorInfo = {
              type: "rate_limited",
              message: "Rate limited",
              retryAfter: retryAfter ? parseInt(retryAfter, 10) : 30,
            };
          } else if (response.status === 404) {
            errorInfo = {
              type: "not_found",
              message: "Image not found",
            };
          } else {
            errorInfo = {
              type: "plex_error",
              message: `Error ${response.status}`,
            };
          }
        }
      } catch {
        errorInfo = {
          type: "network_error",
          message: "Network error",
        };
      }
    }

    setError(errorInfo);

    // Don't retry for not_found errors
    if (errorInfo.type === "not_found") {
      setStatus("error");
      return;
    }

    // Auto-retry logic
    if (retryCount < maxRetries) {
      setStatus("retrying");
      const delay = errorInfo.type === "rate_limited"
        ? (errorInfo.retryAfter ?? 30) * 1000
        : 2000 * (retryCount + 1);

      console.log(`[Image] Retrying "${alt}" in ${delay}ms (attempt ${retryCount + 1}/${maxRetries})`);

      retryTimeoutRef.current = setTimeout(() => {
        setRetryCount((prev) => prev + 1);
        setCurrentSrc(`${src}${src.includes("?") ? "&" : "?"}_t=${Date.now()}`);
        setStatus("loading");
      }, delay);
    } else {
      setStatus("error");
      // Use fallback if provided
      if (fallback) {
        setCurrentSrc(fallback);
        setStatus("loading");
      }
    }
  }, [src, alt, retryCount, fallback]);

  const handleRetryClick = () => {
    if (retryTimeoutRef.current) {
      clearTimeout(retryTimeoutRef.current);
    }
    setRetryCount(0);
    setError(null);
    setCurrentSrc(`${src}${src.includes("?") ? "&" : "?"}_t=${Date.now()}`);
    setStatus("loading");
  };

  const isLoading = status === "loading" || status === "retrying";
  const hasError = status === "error";

  // Ref to check if image is already loaded (from browser cache)
  const imgRef = useRef<HTMLImageElement>(null);

  // Check if image is already loaded from cache on mount/src change
  useEffect(() => {
    if (imgRef.current?.complete && imgRef.current?.naturalWidth > 0 && status === "loading") {
      setStatus("loaded");
      setError(null);
    }
  }, [currentSrc, status]);

  // For images to fill containers properly with absolute positioning,
  // we render the image directly without a wrapper div when no error handling UI is needed
  return (
    <>
      {/* Loading skeleton - positioned absolutely within parent */}
      {isLoading && (
        <div className={`absolute inset-0 animate-pulse bg-background-elevated ${className}`}>
          {status === "retrying" && (
            <div className="absolute inset-0 flex items-center justify-center">
              <Clock className="h-5 w-5 text-foreground-muted animate-spin" />
            </div>
          )}
        </div>
      )}

      {/* Actual image - fills parent container */}
      {/* GPU hints (backface-visibility, translateZ) prevent sharpness artifacts during scale transforms */}
      {currentSrc && (
        <img
          ref={imgRef}
          src={currentSrc}
          alt={alt}
          className={`absolute inset-0 h-full w-full object-cover transition-opacity duration-200 [backface-visibility:hidden] [transform:translateZ(0)] ${
            status === "loaded" ? "opacity-100" : "opacity-0"
          }`}
          loading={loading}
          onLoad={handleLoad}
          onError={handleError}
        />
      )}

      {/* Missing src placeholder or failed image state */}
      {hasError && error && (
        !src ? (
          <div className="absolute inset-0 flex flex-col items-center justify-center bg-gradient-to-br from-background-elevated to-background-secondary p-3 text-center">
            <Film aria-hidden="true" className="h-7 w-7 text-foreground-muted/70" />
            {alt && (
              <span className="mt-2 line-clamp-2 text-xs font-medium text-foreground-muted">
                {alt}
              </span>
            )}
          </div>
        ) : (
          <div className="absolute inset-0 flex flex-col items-center justify-center bg-gradient-to-br from-background-elevated to-background-secondary p-2 text-center">
            {error.type === "rate_limited" ? (
              <AlertTriangle aria-hidden="true" className="h-6 w-6 text-yellow-500" />
            ) : (
              <ImageOff aria-hidden="true" className="h-6 w-6 text-foreground-muted" />
            )}
            <span className="mt-1 line-clamp-2 text-center text-xs text-foreground-muted">
              {alt || error.message}
            </span>
            {interactiveRetry && (
              <button
                onClick={handleRetryClick}
                className="mt-2 flex items-center gap-1 rounded px-2 py-1 text-xs text-foreground-secondary transition-colors hover:bg-white/10"
                type="button"
              >
                <RefreshCw className="h-3 w-3" aria-hidden="true" />
                Retry
              </button>
            )}
          </div>
        )
      )}
    </>
  );
}
