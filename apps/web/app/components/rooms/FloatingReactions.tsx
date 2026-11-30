import { CHAT_ACCENT_COLORS, type FloatingReactionEvent } from "~/lib/rooms/protocol";
import { SenderAvatar } from "./SenderAvatar";

export interface FloatingReactionsProps {
  reactions: FloatingReactionEvent[];
  className?: string;
}

/**
 * Lightweight, non-interactive overlay rendering recent floating emoji reactions.
 */
export function FloatingReactions({
  reactions,
  className = "",
}: FloatingReactionsProps) {
  if (reactions.length === 0) return null;

  return (
    <div
      aria-hidden="true"
      className={`pointer-events-none absolute inset-y-6 right-4 z-30 flex w-32 flex-col items-end justify-end gap-1.5 overflow-hidden pb-2 ${className}`}
    >
      {reactions.slice(-10).map((item) => (
        <div
          key={item.id}
          className="animate-wt-reaction flex shrink-0 items-center gap-1 rounded-full bg-black/65 px-2.5 py-1 text-lg shadow-lg ring-1 ring-white/15 backdrop-blur-sm"
        >
          <SenderAvatar
            displayName={item.senderName}
            avatarUrl={item.senderAvatarUrl ?? null}
            accentColor={item.senderAccentColor ?? CHAT_ACCENT_COLORS[0]}
            size="floating"
          />
          <span>{item.emoji}</span>
        </div>
      ))}
    </div>
  );
}
