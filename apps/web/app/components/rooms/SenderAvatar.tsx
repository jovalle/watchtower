import { useState } from "react";
import { CHAT_ACCENT_COLORS, type ReactionSender } from "~/lib/rooms/protocol";

export function SenderAvatar({ displayName, avatarUrl, accentColor, size = "normal" }: ReactionSender & {
  size?: "normal" | "reaction" | "floating";
}) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  const showImage = avatarUrl && avatarUrl !== failedUrl;
  const sizing = {
    normal: "h-7 w-7 text-xs",
    reaction: "h-4 w-4 text-[10px]",
    floating: "h-6 w-6 text-xs",
  }[size];

  return (
    <span
      aria-hidden="true"
      title={displayName}
      className={`relative inline-flex shrink-0 items-center justify-center overflow-hidden rounded-full font-bold leading-none text-black ring-1 ring-white/15 ${sizing}`}
      style={{ backgroundColor: accentColor }}
    >
      {showImage ? (
        <img
          src={avatarUrl}
          alt=""
          onError={() => setFailedUrl(avatarUrl)}
          className="absolute inset-0 h-full w-full object-cover"
        />
      ) : ([...displayName.trim()][0] || "?").toUpperCase()}
    </span>
  );
}

export function reactionSendersFor(
  senderIds: string[],
  recorded: Record<string, ReactionSender> | undefined,
  participants: Map<string, ReactionSender>
) {
  return senderIds.map((senderId) => ({
    senderId,
    ...(recorded?.[senderId] ?? participants.get(senderId) ?? {
      displayName: "Unknown Viewer",
      avatarUrl: null,
      accentColor: CHAT_ACCENT_COLORS[0],
    }),
  }));
}

export function ReactionAvatars({ senders }: { senders: (ReactionSender & { senderId: string })[] }) {
  return (
    <span className="inline-flex min-w-0 flex-wrap items-center gap-0.5">
      {senders.map(({ senderId, ...sender }) => (
        <SenderAvatar key={senderId} {...sender} size="reaction" />
      ))}
    </span>
  );
}
