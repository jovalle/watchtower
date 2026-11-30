import { useMemo } from "react";
import QRCode from "qrcode";

export interface QrCodeProps {
  value: string;
  size?: number;
  label?: string;
  className?: string;
}

/**
 * Synchronous, offline SVG QR code renderer.
 * Uses the `qrcode` matrix generator directly so SSR and client output match without external calls.
 */
export function QrCode({
  value,
  size = 160,
  label = "Scan QR Code",
  className = "",
}: QrCodeProps) {
  const pathData = useMemo(() => {
    if (!value) return null;
    try {
      const qr = QRCode.create(value, { errorCorrectionLevel: "M" });
      const modules = qr.modules;
      const count = modules.size;
      const parts: string[] = [];
      for (let row = 0; row < count; row++) {
        for (let col = 0; col < count; col++) {
          if (modules.get(row, col)) {
            parts.push(`M${col},${row}h1v1h-1z`);
          }
        }
      }
      return { count, d: parts.join("") };
    } catch {
      return null;
    }
  }, [value]);

  if (!pathData) return null;

  const quiet = 2;
  const viewBoxSize = pathData.count + quiet * 2;

  return (
    <div
      className={`inline-flex items-center justify-center rounded-lg bg-white p-2 shadow-sm ${className}`}
      style={{ width: size, height: size }}
    >
      <svg
        role="img"
        aria-label={label}
        viewBox={`${-quiet} ${-quiet} ${viewBoxSize} ${viewBoxSize}`}
        width={size - 16}
        height={size - 16}
        shapeRendering="crispEdges"
        className="block h-full w-full"
      >
        <rect
          x={-quiet}
          y={-quiet}
          width={viewBoxSize}
          height={viewBoxSize}
          fill="#ffffff"
        />
        <path d={pathData.d} fill="#0a0a0d" />
      </svg>
    </div>
  );
}
