import { useRef } from "react";
import { Button } from "~/components/ui/Button";

export function RoomEndAction({
  onEnd,
  disabled = false,
}: {
  onEnd: () => Promise<void> | void;
  disabled?: boolean;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  return (
    <>
      <Button type="button" variant="secondary" size="sm" disabled={disabled}
        onClick={() => dialog.current?.showModal()}>
        End Room for Everyone
      </Button>
      <dialog
        ref={dialog}
        aria-label="End Room for Everyone?"
        className="m-auto max-w-sm rounded-xl border border-border-subtle bg-background-secondary p-5 text-foreground-primary backdrop:bg-black/65"
      >
        <h2 className="text-lg font-semibold">End Room for Everyone?</h2>
        <p className="mt-2 text-sm text-foreground-secondary">
          Everyone will leave the room and shared playback will stop.
        </p>
        <div className="mt-4 flex flex-wrap justify-end gap-2">
          <Button type="button" size="sm" variant="secondary" onClick={() => dialog.current?.close()}>
            Keep Room
          </Button>
          <Button type="button" size="sm" variant="primary" onClick={() => {
            dialog.current?.close();
            void onEnd();
          }}>
            End Room for Everyone
          </Button>
        </div>
      </dialog>
    </>
  );
}
