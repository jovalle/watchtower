import { afterEach, expect, it, vi } from "vitest";
import { listPlexHomeUsers, switchPlexHomeUser } from "~/lib/native/profiles.server";

afterEach(() => vi.unstubAllGlobals());

it("identifies the same Watchtower client when listing and switching Plex Home profiles", async () => {
  const user = { id: 10, uuid: "fixture-profile", title: "Fixture Profile" };
  const upstream = vi.fn(async (_url: string, request: RequestInit) =>
    request.method === "POST"
      ? Response.json({ ...user, authToken: "fixture-profile-token" })
      : Response.json([user]),
  );
  vi.stubGlobal("fetch", upstream);

  const [available] = await listPlexHomeUsers("fixture-account-token", "10");
  await switchPlexHomeUser("fixture-account-token", available.raw, null);

  const clientIdentifiers = upstream.mock.calls.map(([, request]) =>
    new Headers(request.headers).get("X-Plex-Client-Identifier"),
  );
  expect(clientIdentifiers[0]).toMatch(/^[\da-f-]{36}$/i);
  expect(clientIdentifiers[1]).toEqual(clientIdentifiers[0]);
});
