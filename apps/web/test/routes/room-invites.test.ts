import { describe, expect, test } from "vitest";
import { matchesRoomInvite, parseRoomInvite, watchtowerInviteUrl } from "~/lib/rooms/invites";

const invite = "abcdefghijklmno_pqrstuvwxyz0123456789AZ-_bc";

describe("Watch Together invite links", () => {
  test("reads a valid fragment or normalizes a room code", () => {
    expect(parseRoomInvite(undefined, `#i=${invite}`)).toEqual({ invite });
    expect(parseRoomInvite("aBc234", "#i=invalid")).toEqual({ code: "ABC234" });
    expect(parseRoomInvite(undefined, "#i=invalid")).toBeNull();
  });

  test("hands off the pairing origin and keeps the invite secret in the fragment", () => {
    const origin = "http://127.0.0.1:9031";
    const secretLink = new URL(watchtowerInviteUrl(origin, { invite }));
    expect(secretLink.protocol).toBe("watchtower:");
    expect(secretLink.hostname).toBe("join");
    expect(secretLink.searchParams.get("origin")).toBe(origin);
    expect(secretLink.searchParams.has("i")).toBe(false);
    expect(secretLink.hash).toBe(`#i=${invite}`);
    expect(new URL(watchtowerInviteUrl(origin, { code: "ABC234" })).searchParams.get("code")).toBe("ABC234");
  });

  test("only the exact code or secret bypasses the room switch prompt", () => {
    const current = { secret: invite, shortCode: "ABC234" };
    expect(matchesRoomInvite({ code: "ABC234" }, current)).toBe(true);
    expect(matchesRoomInvite({ invite }, current)).toBe(true);
    expect(matchesRoomInvite({ code: "XYZ567" }, current)).toBe(false);
    expect(matchesRoomInvite({ invite: "-".repeat(43) }, current)).toBe(false);
  });
});
