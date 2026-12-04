import { useState } from "react";

export function PreviewFrame({ source }: { source: string }) {
  const [status, setStatus] = useState<"loading" | "ready" | "unavailable">("loading");
  if (status === "unavailable") return null;
  return <img src={source} alt=""
    onLoad={() => setStatus("ready")} onError={() => setStatus("unavailable")}
    className={`aspect-video w-full rounded border border-white/20 bg-black object-contain ${status === "loading" ? "hidden" : ""}`} />;
}
