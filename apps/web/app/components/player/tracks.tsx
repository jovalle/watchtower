import { useEffect, useRef, useState } from "react";
import { Check, X } from "lucide-react";
import { Button } from "~/components/ui";

interface Track {
  id: number;
  displayTitle: string;
  codec?: string;
  channels?: number;
}

interface TrackPickerProps {
  audio: Track[];
  subtitles: Track[];
  selectedAudio: number | null;
  selectedSubtitle: number | null;
  pending: boolean;
  error: string | null;
  onSelect: (kind: "audio" | "subtitle", id: number) => void;
  onClose: () => void;
}

function TrackChoices({ title, tracks, current, pending, onSelect }: {
  title: string;
  tracks: Track[];
  current: number | null;
  pending: boolean;
  onSelect: (id: number) => void;
}) {
  return (
    <>
      <h3 className="mb-2 px-2 text-sm font-semibold text-foreground-secondary">{title}</h3>
      {!tracks.length && <p className="px-2 text-sm text-foreground-secondary">No tracks were reported.</p>}
      {tracks.map(({ id, displayTitle, codec, channels }) => {
        const selected = id === current;
        const channelLabel = channels === 6 ? "5.1" : channels === 8 ? "7.1" : channels ? `${channels}ch` : "";
        return (
          <button type="button" key={id} aria-pressed={selected} disabled={pending}
            onClick={() => onSelect(id)}
            className={`flex min-h-11 w-full items-center justify-between gap-2 rounded-md px-2 py-2 text-left text-sm transition-colors hover:bg-white/10 ${selected ? "bg-white/10 text-white" : "text-foreground-secondary"}`}>
            <span className="min-w-0 break-words">
              <span className="block">{displayTitle}</span>
              {(codec || channelLabel) && <span className="block text-xs text-foreground-muted">{[codec?.toUpperCase(), channelLabel].filter(Boolean).join(" · ")}</span>}
            </span>
            {selected && <Check aria-hidden="true" className="h-4 w-4 shrink-0 text-accent-primary" />}
          </button>
        );
      })}
    </>
  );
}

export function TrackPicker({ audio, subtitles, selectedAudio, selectedSubtitle, pending, error, onSelect, onClose }: TrackPickerProps) {
  const [tab, setTab] = useState<"audio" | "subtitle">(audio.length ? "audio" : "subtitle");
  const modal = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = modal.current;
    const trigger = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    dialog?.showModal();
    return () => {
      dialog?.close();
      trigger?.focus({ preventScroll: true });
    };
  }, []);
  return (
    <dialog ref={modal} aria-label="Audio & Subtitles" onCancel={(event) => { event.preventDefault(); onClose(); }}
      className="fixed inset-x-0 bottom-0 top-auto m-0 hidden max-h-[calc(100dvh-1rem)] w-full max-w-none flex-col overflow-hidden rounded-t-xl border border-border-emphasis bg-background-primary text-foreground-primary backdrop:bg-black/65 open:flex md:inset-0 md:m-auto md:w-[min(44rem,calc(100%-2rem))] md:rounded-xl">
      <div className="flex items-center justify-between gap-2 border-b border-border-subtle px-4 py-2">
        <h2 className="text-lg font-semibold">Audio &amp; Subtitles</h2>
        <Button type="button" variant="ghost" size="sm" aria-label="Close Audio & Subtitles" onClick={onClose}>
          <X aria-hidden="true" className="h-5 w-5" />
        </Button>
      </div>
      <div role="group" aria-label="Track Type" className="flex gap-2 px-4 pt-2 md:hidden">
        <Button type="button" variant={tab === "audio" ? "secondary" : "ghost"} size="sm"
          aria-pressed={tab === "audio"} onClick={() => setTab("audio")}>Audio ({audio.length})</Button>
        <Button type="button" variant={tab === "subtitle" ? "secondary" : "ghost"} size="sm"
          aria-pressed={tab === "subtitle"} onClick={() => setTab("subtitle")}>Subtitles ({subtitles.length})</Button>
      </div>
      <div className="grid min-h-0 flex-1 md:grid-cols-2 md:divide-x md:divide-border-subtle">
        <div className={`max-h-[min(24rem,48dvh)] min-h-0 overflow-y-auto px-3 py-3 md:block ${tab !== "audio" ? "hidden" : ""}`}>
          <TrackChoices title="Audio Language" tracks={audio} current={selectedAudio} pending={pending} onSelect={(id) => onSelect("audio", id)} />
        </div>
        <div className={`max-h-[min(24rem,48dvh)] min-h-0 overflow-y-auto px-3 py-3 md:block ${tab !== "subtitle" ? "hidden" : ""}`}>
          <TrackChoices title="Subtitles" tracks={[{ id: 0, displayTitle: "Off" }, ...subtitles]} current={selectedSubtitle ?? 0}
            pending={pending} onSelect={(id) => onSelect("subtitle", id)} />
        </div>
      </div>
      <div className="flex items-center justify-between gap-3 border-t border-border-subtle px-4 pt-2 pb-[max(0.5rem,env(safe-area-inset-bottom,0px))]">
        {error ? <p role="alert" className="text-sm text-red-400">{error}</p>
          : <p role="status" className="text-sm text-foreground-secondary">{pending ? "Changing Track…" : ""}</p>}
        <Button type="button" size="sm" onClick={onClose}>Done</Button>
      </div>
    </dialog>
  );
}
