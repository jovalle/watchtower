import { useState } from "react";
import { Link, useNavigate, useOutletContext } from "@remix-run/react";
import { ArrowRight, MessageSquare, Users } from "lucide-react";
import { buttonStyles } from "~/components/ui/Button";
import { isRoomCode, normalizeRoomCode } from "~/lib/rooms/protocol";
import type { ChatOutletContext } from "./chat";

function formatCodeInput(raw: string): string {
  const clean = normalizeRoomCode(raw).slice(0, 6);
  return clean.length > 3 ? `${clean.slice(0, 3)}-${clean.slice(3)}` : clean;
}

export default function ChatIndexPage() {
  const { signedIn, activeRooms } = useOutletContext<ChatOutletContext>();
  const navigate = useNavigate();
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);

  const normalized = normalizeRoomCode(code);
  const valid = isRoomCode(normalized);

  const handleSubmit = (event: React.FormEvent) => {
    event.preventDefault();
    if (!valid) {
      setError("Enter a 6-character Watch Together room code.");
      return;
    }
    setError(null);
    navigate(`/chat/${encodeURIComponent(normalized)}`);
  };

  return (
    <div className="mx-auto flex w-full max-w-lg flex-1 flex-col justify-center px-4 py-10">
      <div className="rounded-xl border border-border-subtle bg-background-secondary p-4 shadow-xl sm:p-6">
        <div className="mb-5 flex items-center gap-3">
          <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-lg bg-accent-primary/15 text-accent-primary">
            <MessageSquare className="h-5 w-5" />
          </div>
          <div>
            <h1 className="text-xl font-semibold text-foreground-primary">
              Join Watch Together Chat
            </h1>
            <p className="text-sm text-foreground-muted">
              Enter the 6-character code shown in the Watch Together lobby.
            </p>
          </div>
        </div>

        <form onSubmit={handleSubmit} className="space-y-4">
          <div>
            <label
              htmlFor="chat-room-code"
              className="mb-1.5 block text-xs font-semibold uppercase tracking-wider text-foreground-muted"
            >
              Room Code
            </label>
            <input
              id="chat-room-code"
              type="text"
              inputMode="text"
              autoCapitalize="characters"
              autoComplete="off"
              autoCorrect="off"
              spellCheck={false}
              enterKeyHint="go"
              value={formatCodeInput(code)}
              onChange={(e) => {
                setCode(e.target.value);
                setError(null);
              }}
              placeholder="K7M-4NP"
              className="w-full rounded-lg border border-border-emphasis bg-background-primary px-4 py-3 text-center font-mono text-2xl font-bold tracking-[0.25em] text-accent-primary placeholder:text-foreground-muted/40 focus:border-accent-primary focus:outline-none"
            />
          </div>

          {error && (
            <p role="alert" className="text-sm text-red-400">
              {error}
            </p>
          )}

          <button
            type="submit"
            disabled={!valid}
            className={buttonStyles({
              variant: "primary",
              size: "lg",
              className: "w-full gap-2",
            })}
          >
            Join Chat
            <ArrowRight className="h-4 w-4" />
          </button>
        </form>
      </div>

      {signedIn && activeRooms.length > 0 && (
        <section aria-label="Active Showings" className="mt-6 space-y-3">
          <h2 className="text-sm font-semibold text-foreground-secondary">
            Active Showings
          </h2>
          <div className="space-y-2.5">
            {activeRooms.map((room) => (
              <Link
                key={room.roomId}
                to={room.shortCode ? `/chat/${room.shortCode}` : "/chat"}
                className="flex items-center gap-3.5 rounded-xl border border-border-subtle bg-background-secondary p-3 transition-colors hover:border-accent-primary/60 hover:bg-background-elevated"
              >
                {room.posterUrl ? (
                  <img
                    src={room.posterUrl}
                    alt=""
                    className="h-14 w-10 shrink-0 rounded object-cover"
                  />
                ) : (
                  <div className="h-14 w-10 shrink-0 rounded bg-background-elevated" />
                )}
                <div className="min-w-0 flex-1">
                  <div className="flex items-center gap-2">
                    {room.invited && (
                      <span className="rounded bg-accent-primary/20 px-1.5 py-0.5 text-[10px] font-semibold uppercase text-accent-primary">
                        Invited
                      </span>
                    )}
                    <span className="truncate text-xs text-foreground-muted">
                      Hosted by {room.hostName}
                    </span>
                  </div>
                  <p className="truncate text-sm font-semibold text-foreground-primary">
                    {room.title}
                  </p>
                  <div className="mt-0.5 flex items-center gap-2 text-xs text-foreground-muted">
                    <span className="inline-flex items-center gap-1">
                      <Users className="h-3.5 w-3.5" />
                      {room.memberCount} watching
                    </span>
                    {room.shortCode && (
                      <span className="font-mono text-accent-primary">
                        {room.shortCode.slice(0, 3)}-{room.shortCode.slice(3)}
                      </span>
                    )}
                  </div>
                </div>
                <span className="shrink-0 text-xs font-semibold text-accent-primary">
                  Open Chat
                </span>
              </Link>
            ))}
          </div>
        </section>
      )}
    </div>
  );
}
