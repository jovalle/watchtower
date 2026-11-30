import { useCallback, useEffect, useRef, useState } from "react";
import type { ChatSender, FloatingReactionEvent, FloatingReactionRequest } from "~/lib/rooms/protocol";

const REACTION_LIFETIME_MS = 2600;
const MAX_VISIBLE_REACTIONS = 10;

export function useFloatingReactions(roomId: string | null, self: ChatSender | null) {
  const [floating, setFloating] = useState<FloatingReactionEvent[]>([]);
  const origin = useRef<{ id: string; senderId: string } | null>(null);
  const sequence = useRef(0);
  const timeouts = useRef(new Set<ReturnType<typeof setTimeout>>());

  useEffect(() => {
    setFloating([]);
    const pending = timeouts.current;
    return () => {
      for (const timeout of pending) clearTimeout(timeout);
      pending.clear();
    };
  }, [roomId]);

  const showReaction = useCallback((reaction: FloatingReactionEvent) => {
    setFloating((current) => [...current.slice(1 - MAX_VISIBLE_REACTIONS), reaction]);
    const timeout = setTimeout(() => {
      timeouts.current.delete(timeout);
      setFloating((current) => current.filter((item) => item !== reaction));
    }, REACTION_LIFETIME_MS);
    timeouts.current.add(timeout);
  }, []);

  const receiveReaction = useCallback((reaction: FloatingReactionEvent) => {
    // The same account can react from another tab or device.
    const local = origin.current;
    if (local && reaction.originId === local.id && reaction.senderId === local.senderId) return;
    showReaction(reaction);
  }, [showReaction]);

  const sendReaction = useCallback(async (
    emoji: string,
    post: (request: FloatingReactionRequest) => Promise<unknown>,
  ) => {
    if (!roomId) return;
    if (!self) {
      await post({ action: "floating-reaction", emoji });
      return;
    }

    if (origin.current?.senderId !== self.senderId) {
      const bytes = crypto.getRandomValues(new Uint8Array(16));
      const id = Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
      origin.current = { id, senderId: self.senderId };
    }

    const reaction: FloatingReactionEvent = {
      id: `local-${++sequence.current}`,
      emoji,
      senderId: self.senderId,
      senderName: self.displayName,
      senderAvatarUrl: self.avatarUrl,
      senderAccentColor: self.accentColor,
      atMs: Date.now(),
    };
    showReaction(reaction);
    try {
      await post({ action: "floating-reaction", emoji, originId: origin.current.id });
    } catch (error) {
      setFloating((current) => current.filter((item) => item !== reaction));
      throw error;
    }
  }, [roomId, self, showReaction]);

  return { floating, receiveReaction, sendReaction };
}
