import { mkdtempSync, mkdirSync, rmSync, writeFileSync, existsSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import * as React from "react";
import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { WarmStatus } from "~/lib/cache/warmer.server";

const mocks = vi.hoisted(() => ({
  dataPath: "",
  isOwner: true,
  requireServerToken: vi.fn(async () => "server-token"),
  isServerOwner: vi.fn(async () => mocks.isOwner),
  getDiskCacheStats: vi.fn(async () => ({
    diskBytes: 615 * 1024 * 1024,
    diskMaxBytes: 2048 * 1024 * 1024,
    diskItems: 420,
    memorySize: 12 * 1024 * 1024,
    memoryItems: 45,
    memoryMaxSize: 100 * 1024 * 1024,
    cacheDir: "/tmp/images",
  })),
  clearCache: vi.fn(async () => {}),
  pruneImageCache: vi.fn(async () => ({ removed: 5, freedBytes: 10240 })),
  startArtworkWarm: vi.fn((options?: { includeEpisodes?: boolean }) => ({
    started: true,
    status: {
      running: true,
      phase: "catalog" as const,
      total: 100,
      completed: 0,
      skipped: 0,
      failed: 0,
      bytesWritten: 0,
      startedAt: 1700000000000,
      finishedAt: null,
      lastError: null,
      ...(options?.includeEpisodes !== undefined ? {} : {}),
    },
  })),
  stopArtworkWarm: vi.fn(() => ({
    running: false,
    phase: "stopped" as const,
    total: 100,
    completed: 25,
    skipped: 10,
    failed: 0,
    bytesWritten: 250000,
    startedAt: 1700000000000,
    finishedAt: 1700000005000,
    lastError: null,
  })),
  getArtworkWarmStatus: vi.fn((): WarmStatus => ({
    running: false,
    phase: "idle",
    total: 0,
    completed: 0,
    skipped: 0,
    failed: 0,
    bytesWritten: 0,
    startedAt: null,
    finishedAt: null,
    lastError: null,
  })),
}));

vi.mock("@remix-run/react", async () => await import("react-router-dom"));

vi.mock("~/lib/env.server", () => ({
  env: {
    get DATA_PATH() {
      return mocks.dataPath;
    },
    SESSION_SECRET: "test-secret",
    SECURE_COOKIES: false,
  },
}));

vi.mock("~/lib/auth/session.server", () => ({
  requireServerToken: mocks.requireServerToken,
  isServerOwner: mocks.isServerOwner,
}));

vi.mock("~/lib/cache/image-cache.server", () => ({
  getDiskCacheStats: mocks.getDiskCacheStats,
  clearCache: mocks.clearCache,
  pruneImageCache: mocks.pruneImageCache,
}));

vi.mock("~/lib/cache/warmer.server", () => ({
  startArtworkWarm: mocks.startArtworkWarm,
  stopArtworkWarm: mocks.stopArtworkWarm,
  getArtworkWarmStatus: mocks.getArtworkWarmStatus,
}));

import { action, loader } from "~/routes/api.cache";
import SettingsPage from "~/routes/app.settings";
import { Toaster } from "~/components/ui";

async function flushAsync(turns = 5) {
  for (let i = 0; i < turns; i++) {
    await new Promise<void>((resolve) => setImmediate(resolve));
  }
}

beforeEach(() => {
  mocks.dataPath = mkdtempSync(join(tmpdir(), "wt-cache-route-"));
  mocks.isOwner = true;
  vi.clearAllMocks();
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  if (mocks.dataPath) {
    rmSync(mocks.dataPath, { recursive: true, force: true });
  }
});

function makeRequest(url: string, init?: RequestInit) {
  return new Request(url, init);
}

describe("api.cache route", () => {
  it("returns 403 for non-owners on GET, POST, and DELETE", async () => {
    mocks.isOwner = false;

    const getRes = await loader({
      request: makeRequest("http://watchtower.test/api/cache"),
      params: {},
      context: {},
    });
    expect(getRes.status).toBe(403);

    const postRes = await action({
      request: makeRequest("http://watchtower.test/api/cache", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "warm" }),
      }),
      params: {},
      context: {},
    });
    expect(postRes.status).toBe(403);

    const deleteRes = await action({
      request: makeRequest("http://watchtower.test/api/cache?scope=images", {
        method: "DELETE",
      }),
      params: {},
      context: {},
    });
    expect(deleteRes.status).toBe(403);
    expect(mocks.startArtworkWarm).not.toHaveBeenCalled();
    expect(mocks.clearCache).not.toHaveBeenCalled();
  });

  it("returns 200 with images and warmer objects on owner GET /api/cache", async () => {
    const res = await loader({
      request: makeRequest("http://watchtower.test/api/cache"),
      params: {},
      context: {},
    });

    expect(res.status).toBe(200);
    const body = await res.json();
    expect(body).toEqual({
      images: expect.objectContaining({
        diskBytes: 615 * 1024 * 1024,
        diskMaxBytes: 2048 * 1024 * 1024,
        diskItems: 420,
      }),
      warmer: expect.objectContaining({
        running: false,
        phase: "idle",
      }),
    });
  });

  it("handles POST warm, stop, prune, and rejects unknown actions with 400", async () => {
    const warmRes = await action({
      request: makeRequest("http://watchtower.test/api/cache", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "warm", includeEpisodes: false }),
      }),
      params: {},
      context: {},
    });
    expect(warmRes.status).toBe(200);
    expect(mocks.startArtworkWarm).toHaveBeenCalledWith({ includeEpisodes: false });
    expect(await warmRes.json()).toEqual({
      ok: true,
      warmer: expect.objectContaining({ running: true, phase: "catalog" }),
    });

    const stopRes = await action({
      request: makeRequest("http://watchtower.test/api/cache", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "stop" }),
      }),
      params: {},
      context: {},
    });
    expect(stopRes.status).toBe(200);
    expect(mocks.stopArtworkWarm).toHaveBeenCalledTimes(1);
    expect(await stopRes.json()).toEqual({
      ok: true,
      warmer: expect.objectContaining({ running: false, phase: "stopped" }),
    });

    const pruneRes = await action({
      request: makeRequest("http://watchtower.test/api/cache", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "prune" }),
      }),
      params: {},
      context: {},
    });
    expect(pruneRes.status).toBe(200);
    expect(mocks.pruneImageCache).toHaveBeenCalledTimes(1);
    expect(await pruneRes.json()).toEqual({
      ok: true,
      warmer: expect.objectContaining({ phase: "idle" }),
      pruned: { removed: 5, freedBytes: 10240 },
    });

    const badRes = await action({
      request: makeRequest("http://watchtower.test/api/cache", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ action: "explode" }),
      }),
      params: {},
      context: {},
    });
    expect(badRes.status).toBe(400);
  });

  it("handles DELETE scope=images, default plex backward compatibility, and scope=all", async () => {
    const plexDir = join(mocks.dataPath, "plex");
    mkdirSync(plexDir, { recursive: true });
    writeFileSync(join(plexDir, "library.json"), "{}");

    const imagesRes = await action({
      request: makeRequest("http://watchtower.test/api/cache?scope=images", {
        method: "DELETE",
      }),
      params: {},
      context: {},
    });
    expect(imagesRes.status).toBe(200);
    expect(mocks.clearCache).toHaveBeenCalledTimes(1);
    expect(existsSync(join(plexDir, "library.json"))).toBe(true);

    vi.clearAllMocks();

    const defaultRes = await action({
      request: makeRequest("http://watchtower.test/api/cache", {
        method: "DELETE",
      }),
      params: {},
      context: {},
    });
    expect(defaultRes.status).toBe(200);
    expect(mocks.clearCache).not.toHaveBeenCalled();
    expect(await defaultRes.json()).toEqual({
      success: true,
      cleared: 1,
    });
    expect(existsSync(join(plexDir, "library.json"))).toBe(false);

    writeFileSync(join(plexDir, "movies.json"), "{}");
    writeFileSync(join(plexDir, "shows.json"), "{}");

    const allRes = await action({
      request: makeRequest("http://watchtower.test/api/cache?scope=all", {
        method: "DELETE",
      }),
      params: {},
      context: {},
    });
    expect(allRes.status).toBe(200);
    expect(mocks.clearCache).toHaveBeenCalledTimes(1);
    expect(await allRes.json()).toMatchObject({
      success: true,
      cleared: 2,
    });
    expect(existsSync(join(plexDir, "movies.json"))).toBe(false);
    expect(existsSync(join(plexDir, "shows.json"))).toBe(false);

    const invalidScopeRes = await action({
      request: makeRequest("http://watchtower.test/api/cache?scope=bogus", {
        method: "DELETE",
      }),
      params: {},
      context: {},
    });
    expect(invalidScopeRes.status).toBe(400);
  });

  it("returns 409 on DELETE scope=images or scope=all while warmer is running, while scope=plex succeeds", async () => {
    const plexDir = join(mocks.dataPath, "plex");
    mkdirSync(plexDir, { recursive: true });
    writeFileSync(join(plexDir, "library.json"), "{}");

    mocks.getArtworkWarmStatus.mockReturnValueOnce({
      running: true,
      phase: "catalog",
      total: 100,
      completed: 10,
      skipped: 0,
      failed: 0,
      bytesWritten: 1024,
      startedAt: 1700000000000,
      finishedAt: null,
      lastError: null,
    });

    const imagesRes = await action({
      request: makeRequest("http://watchtower.test/api/cache?scope=images", {
        method: "DELETE",
      }),
      params: {},
      context: {},
    });
    expect(imagesRes.status).toBe(409);
    expect(await imagesRes.json()).toEqual({
      error: "Stop artwork warming before clearing the artwork cache.",
    });
    expect(mocks.clearCache).not.toHaveBeenCalled();

    mocks.getArtworkWarmStatus.mockReturnValueOnce({
      running: true,
      phase: "episodes",
      total: 100,
      completed: 50,
      skipped: 0,
      failed: 0,
      bytesWritten: 2048,
      startedAt: 1700000000000,
      finishedAt: null,
      lastError: null,
    });

    const allRes = await action({
      request: makeRequest("http://watchtower.test/api/cache?scope=all", {
        method: "DELETE",
      }),
      params: {},
      context: {},
    });
    expect(allRes.status).toBe(409);
    expect(await allRes.json()).toEqual({
      error: "Stop artwork warming before clearing the artwork cache.",
    });
    expect(mocks.clearCache).not.toHaveBeenCalled();
    expect(existsSync(join(plexDir, "library.json"))).toBe(true);

    mocks.getArtworkWarmStatus.mockReturnValueOnce({
      running: true,
      phase: "catalog",
      total: 100,
      completed: 10,
      skipped: 0,
      failed: 0,
      bytesWritten: 1024,
      startedAt: 1700000000000,
      finishedAt: null,
      lastError: null,
    });

    const plexRes = await action({
      request: makeRequest("http://watchtower.test/api/cache?scope=plex", {
        method: "DELETE",
      }),
      params: {},
      context: {},
    });
    expect(plexRes.status).toBe(200);
    expect(await plexRes.json()).toEqual({
      success: true,
      cleared: 1,
    });
    expect(mocks.clearCache).not.toHaveBeenCalled();
    expect(existsSync(join(plexDir, "library.json"))).toBe(false);
  });
});

function renderSettings(isOwner: boolean) {
  const loaderData = {
    settings: {
      version: 1,
      traktUsername: null,
      imdbWatchlistIds: [],
      preferences: {
        autoPlayNextEpisode: true,
        autoSkipIntro: false,
        showContinueWatching: true,
        showRecentlyAdded: true,
        showTrending: true,
        showCollections: true,
        discoveryDisabled: false,
      },
      profile: { nickname: null, avatarId: null },
      updatedAt: 0,
    },
    plexProfile: { displayName: "Owner", thumb: "" },
    validationCache: { trakt: null, imdb: [] },
    isOwner,
    plexServer: isOwner ? { name: "Home", url: "http://plex.local:32400" } : null,
    integrations: null,
    trakt: { available: false, connected: false, username: null, scrobble: false },
  };
  const router = createMemoryRouter([
    {
      path: "/",
      element: React.createElement(SettingsPage),
      loader: () => loaderData,
    },
  ]);
  return render(
    React.createElement(
      React.Fragment,
      null,
      React.createElement(RouterProvider, { router }),
      React.createElement(Toaster)
    )
  );
}

describe("SettingsPage Artwork Cache panel", () => {
  it("hides Server Administration and Artwork Cache for non-owners", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);

    renderSettings(false);
    expect(await screen.findByRole("heading", { name: "Settings" })).toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: "Artwork Cache" })).not.toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("displays disk usage, warms without episode stills, polls every 2s while running, stops, and clears", async () => {
    let running = false;
    let phase: "idle" | "catalog" | "done" | "stopped" = "idle";
    let diskBytes = 615 * 1024 * 1024;
    let diskItems = 420;
    let completed = 0;

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? "GET";

      if (url === "/api/cache" && method === "GET") {
        if (running) {
          if (completed >= 10) {
            running = false;
            phase = "done";
          } else {
            completed += 10;
          }
        }
        return Response.json({
          images: {
            diskBytes,
            diskMaxBytes: 2048 * 1024 * 1024,
            diskItems,
            memorySize: 0,
            memoryItems: 0,
            memoryMaxSize: 100 * 1024 * 1024,
            cacheDir: "/tmp/images",
          },
          warmer: {
            running,
            phase,
            total: phase === "idle" ? 0 : 100,
            completed,
            skipped: 0,
            failed: 0,
            bytesWritten: 0,
            startedAt: phase === "idle" ? null : 1700000000000,
            finishedAt: running ? null : 1700000005000,
            lastError: null,
          },
        });
      }

      if (url === "/api/cache" && method === "POST") {
        const body = JSON.parse(String(init?.body ?? "{}"));
        if (body.action === "warm") {
          running = true;
          phase = "catalog";
          return Response.json({
            ok: true,
            warmer: {
              running: true,
              phase: "catalog",
              total: 100,
              completed: 0,
              skipped: 0,
              failed: 0,
              bytesWritten: 0,
              startedAt: 1700000000000,
              finishedAt: null,
              lastError: null,
            },
          });
        }
        if (body.action === "stop") {
          running = false;
          phase = "stopped";
          return Response.json({
            ok: true,
            warmer: {
              running: false,
              phase: "stopped",
              total: 100,
              completed,
              skipped: 0,
              failed: 0,
              bytesWritten: 0,
              startedAt: 1700000000000,
              finishedAt: 1700000003000,
              lastError: null,
            },
          });
        }
      }

      if (url === "/api/cache?scope=images" && method === "DELETE") {
        diskBytes = 0;
        diskItems = 0;
        return Response.json({ success: true, scope: "images" });
      }

      return Response.json({});
    });
    vi.stubGlobal("fetch", fetchMock);

    renderSettings(true);

    expect(await screen.findByText("615 MB / 2,048 MB")).toBeInTheDocument();
    expect(screen.getByText("420 cached files")).toBeInTheDocument();

    const checkbox = screen.getByRole("checkbox", { name: "Include Episode Stills" });
    expect(checkbox).toBeChecked();
    fireEvent.click(checkbox);
    expect(checkbox).not.toBeChecked();

    // Open clear confirmation, then start warming: confirmation should collapse and clear button stay disabled while running
    fireEvent.click(screen.getByRole("button", { name: "Clear Artwork Cache" }));
    expect(screen.getByRole("button", { name: "Confirm Clear" })).toBeInTheDocument();

    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });

    fireEvent.click(screen.getByRole("button", { name: "Warm Artwork Cache" }));
    await act(async () => {
      await flushAsync();
    });

    expect(screen.getByRole("button", { name: "Stop Warming" })).toBeInTheDocument();
    expect(screen.getByText("Warming catalog artwork...")).toBeInTheDocument();
    expect(screen.getByText("Artwork warming started")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Confirm Clear" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Clear Artwork Cache" })).toBeDisabled();
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/cache",
      expect.objectContaining({
        method: "POST",
        body: JSON.stringify({ action: "warm", includeEpisodes: false }),
      })
    );

    const callsAfterWarm = fetchMock.mock.calls.length;

    await act(async () => {
      await vi.advanceTimersByTimeAsync(2000);
      await flushAsync();
    });
    expect(fetchMock.mock.calls.length).toBeGreaterThan(callsAfterWarm);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(2000);
      await flushAsync();
    });
    expect(screen.getByRole("button", { name: "Warm Artwork Cache" })).toBeInTheDocument();
    expect(screen.getByText("Warming complete")).toBeInTheDocument();

    const callsAfterDone = fetchMock.mock.calls.length;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(6000);
      await flushAsync();
    });
    expect(fetchMock.mock.calls.length).toBe(callsAfterDone);

    vi.useRealTimers();

    // Also verify Stop Warming flow and Clear Artwork Cache disabled state while running
    fireEvent.click(screen.getByRole("button", { name: "Warm Artwork Cache" }));
    await waitFor(() => {
      expect(screen.getByRole("button", { name: "Stop Warming" })).toBeInTheDocument();
    });
    expect(screen.getByRole("button", { name: "Clear Artwork Cache" })).toBeDisabled();
    fireEvent.click(screen.getByRole("button", { name: "Stop Warming" }));
    await waitFor(() => {
      expect(screen.getByRole("button", { name: "Warm Artwork Cache" })).toBeInTheDocument();
    });
    expect(screen.getByText("Warming stopped")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Clear Artwork Cache" })).toBeEnabled();
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/cache",
      expect.objectContaining({
        method: "POST",
        body: JSON.stringify({ action: "stop" }),
      })
    );

    fireEvent.click(screen.getByRole("button", { name: "Clear Artwork Cache" }));
    fireEvent.click(screen.getByRole("button", { name: "Confirm Clear" }));

    await waitFor(() => {
      expect(screen.getByText("0 MB / 2,048 MB")).toBeInTheDocument();
    });
    expect(screen.getByText("0 cached files")).toBeInTheDocument();
    expect(fetchMock).toHaveBeenCalledWith("/api/cache?scope=images", { method: "DELETE" });
  });

  it("renders sentence-case phase headings for seasons/cast, episodes, and failed runs", async () => {
    let phase: WarmStatus["phase"] = "seasons_and_cast";
    let running = true;

    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      if (String(input) === "/api/cache") {
        return Response.json({
          images: {
            diskBytes: 1024,
            diskMaxBytes: 2048 * 1024 * 1024,
            diskItems: 1,
            memorySize: 0,
            memoryItems: 0,
            memoryMaxSize: 100 * 1024 * 1024,
            cacheDir: "/tmp/images",
          },
          warmer: {
            running,
            phase,
            total: 10,
            completed: 2,
            skipped: 0,
            failed: 0,
            bytesWritten: 200,
            startedAt: 1700000000000,
            finishedAt: running ? null : 1700000002000,
            lastError: phase === "error" ? "Upstream failure" : null,
          },
        });
      }
      return Response.json({});
    });
    vi.stubGlobal("fetch", fetchMock);
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });

    renderSettings(true);
    await act(async () => {
      await flushAsync();
    });
    expect(screen.getByText("Warming seasons and cast...")).toBeInTheDocument();

    phase = "episodes";
    await act(async () => {
      await vi.advanceTimersByTimeAsync(2000);
      await flushAsync();
    });
    expect(screen.getByText("Warming episode stills...")).toBeInTheDocument();

    phase = "error";
    running = false;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(2000);
      await flushAsync();
    });
    expect(screen.getByText("Warming failed")).toBeInTheDocument();
    expect(screen.getByText("Upstream failure")).toBeInTheDocument();
  });

  it("polls sequentially without overlap, ignores aborted poll results after Stop Warming, and stops on 403 and unmount", async () => {
    const pollResolvers: Array<(res: Response) => void> = [];
    let pollCalls = 0;
    let currentPhase: WarmStatus["phase"] = "idle";
    let currentRunning = false;

    const makeStatsResponse = (
      warmerOverrides: Partial<WarmStatus> = {}
    ) =>
      Response.json({
        images: {
          diskBytes: 1024,
          diskMaxBytes: 2048 * 1024 * 1024,
          diskItems: 2,
          memorySize: 0,
          memoryItems: 0,
          memoryMaxSize: 100 * 1024 * 1024,
          cacheDir: "/tmp/images",
        },
        warmer: {
          running: currentRunning,
          phase: currentPhase,
          total: 10,
          completed: 0,
          skipped: 0,
          failed: 0,
          bytesWritten: 0,
          startedAt: null,
          finishedAt: null,
          lastError: null,
          ...warmerOverrides,
        },
      });

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? "GET";

      if (url === "/api/cache" && method === "GET") {
        if (!currentRunning && currentPhase === "idle") {
          return makeStatsResponse();
        }
        if (!currentRunning && currentPhase === "stopped") {
          return makeStatsResponse({ running: false, phase: "stopped" });
        }
        pollCalls += 1;
        return new Promise<Response>((resolve) => {
          pollResolvers.push(resolve);
        });
      }

      if (url === "/api/cache" && method === "POST") {
        const body = JSON.parse(String(init?.body ?? "{}"));
        if (body.action === "warm") {
          currentRunning = true;
          currentPhase = "catalog";
          return Response.json({
            ok: true,
            warmer: {
              running: true,
              phase: "catalog",
              total: 10,
              completed: 0,
              skipped: 0,
              failed: 0,
              bytesWritten: 0,
              startedAt: 1700000000000,
              finishedAt: null,
              lastError: null,
            },
          });
        }
        if (body.action === "stop") {
          currentRunning = false;
          currentPhase = "stopped";
          return Response.json({
            ok: true,
            warmer: {
              running: false,
              phase: "stopped",
              total: 10,
              completed: 1,
              skipped: 0,
              failed: 0,
              bytesWritten: 0,
              startedAt: 1700000000000,
              finishedAt: 1700000003000,
              lastError: null,
            },
          });
        }
      }

      return Response.json({});
    });
    vi.stubGlobal("fetch", fetchMock);
    vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });

    renderSettings(true);
    await act(async () => {
      await flushAsync();
    });

    fireEvent.click(screen.getByRole("button", { name: "Warm Artwork Cache" }));
    await act(async () => {
      await flushAsync();
    });
    expect(screen.getByText("Warming catalog artwork...")).toBeInTheDocument();

    // Advance 2000ms -> first poll starts and stays pending
    await act(async () => {
      await vi.advanceTimersByTimeAsync(2000);
      await flushAsync();
    });
    expect(pollCalls).toBe(1);

    // Advancing another 6000ms while poll #1 is still in flight must NOT overlap a second poll
    await act(async () => {
      await vi.advanceTimersByTimeAsync(6000);
      await flushAsync();
    });
    expect(pollCalls).toBe(1);

    // Resolve poll #1 -> next poll only schedules 2000ms AFTER poll #1 finished
    const resolveFirstPoll = pollResolvers.shift();
    expect(resolveFirstPoll).toBeTypeOf("function");
    await act(async () => {
      resolveFirstPoll?.(makeStatsResponse({ running: true, phase: "catalog", completed: 3 }));
      await flushAsync();
    });
    expect(pollCalls).toBe(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1999);
      await flushAsync();
    });
    expect(pollCalls).toBe(1);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1);
      await flushAsync();
    });
    expect(pollCalls).toBe(2);

    // Stop warming while poll #2 is in flight, then resolve stale poll #2 with running: true
    const resolveStalePoll = pollResolvers.shift();
    expect(resolveStalePoll).toBeTypeOf("function");
    fireEvent.click(screen.getByRole("button", { name: "Stop Warming" }));
    await act(async () => {
      await flushAsync();
    });
    expect(screen.getByText("Warming stopped")).toBeInTheDocument();

    await act(async () => {
      resolveStalePoll?.(makeStatsResponse({ running: true, phase: "catalog", completed: 99 }));
      await flushAsync();
    });
    expect(screen.getByText("Warming stopped")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Warm Artwork Cache" })).toBeInTheDocument();

    // Verify 403 during active polling stops polling cleanly and surfaces error
    pollCalls = 0;
    fetchMock.mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? "GET";
      if (url === "/api/cache" && method === "POST") {
        currentRunning = true;
        currentPhase = "catalog";
        return Response.json({
          ok: true,
          warmer: {
            running: true,
            phase: "catalog",
            total: 10,
            completed: 0,
            skipped: 0,
            failed: 0,
            bytesWritten: 0,
            startedAt: 1700000000000,
            finishedAt: null,
            lastError: null,
          },
        });
      }
      if (url === "/api/cache" && method === "GET") {
        pollCalls += 1;
        return Response.json(
          { error: "Only the server owner can manage the cache" },
          { status: 403 }
        );
      }
      return Response.json({});
    });

    fireEvent.click(screen.getByRole("button", { name: "Warm Artwork Cache" }));
    await act(async () => {
      await flushAsync();
    });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(2000);
      await flushAsync();
    });
    expect(pollCalls).toBe(1);
    expect(screen.getByRole("alert")).toHaveTextContent(
      "Only the server owner can manage the cache"
    );

    await act(async () => {
      await vi.advanceTimersByTimeAsync(6000);
      await flushAsync();
    });
    expect(pollCalls).toBe(1);

    // Unmount stops an active polling timer cleanly
    cleanup();
    pollCalls = 0;
    fetchMock.mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? "GET";
      if (url === "/api/cache" && method === "GET") {
        pollCalls += 1;
        return makeStatsResponse({ running: true, phase: "catalog" });
      }
      return Response.json({});
    });

    const { unmount: unmountRunning } = renderSettings(true);
    await act(async () => {
      await flushAsync();
    });
    expect(pollCalls).toBe(1);

    unmountRunning();
    await act(async () => {
      await vi.advanceTimersByTimeAsync(6000);
      await flushAsync();
    });
    expect(pollCalls).toBe(1);
  });

  it("surfaces error state instead of toast when POST warm returns phase=error", async () => {
    let warmLastError: string | null = "Plex server is not configured";

    const fetchMock = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input);
      const method = init?.method ?? "GET";
      if (url === "/api/cache" && method === "GET") {
        return Response.json({
          images: {
            diskBytes: 0,
            diskMaxBytes: 2048 * 1024 * 1024,
            diskItems: 0,
            memorySize: 0,
            memoryItems: 0,
            memoryMaxSize: 100 * 1024 * 1024,
            cacheDir: "/tmp/images",
          },
          warmer: {
            running: false,
            phase: "idle",
            total: 0,
            completed: 0,
            skipped: 0,
            failed: 0,
            bytesWritten: 0,
            startedAt: null,
            finishedAt: null,
            lastError: null,
          },
        });
      }
      if (url === "/api/cache" && method === "POST") {
        return Response.json({
          ok: true,
          warmer: {
            running: false,
            phase: "error",
            total: 0,
            completed: 0,
            skipped: 0,
            failed: 0,
            bytesWritten: 0,
            startedAt: null,
            finishedAt: 1700000001000,
            lastError: warmLastError,
          },
        });
      }
      return Response.json({});
    });
    vi.stubGlobal("fetch", fetchMock);

    renderSettings(true);
    await waitFor(() => {
      expect(screen.getByText("0 MB / 2,048 MB")).toBeInTheDocument();
    });

    fireEvent.click(screen.getByRole("button", { name: "Warm Artwork Cache" }));
    await waitFor(() => {
      expect(screen.getByText("Warming failed")).toBeInTheDocument();
    });
    expect(screen.getByRole("alert")).toHaveTextContent("Plex server is not configured");
    expect(screen.queryByText("Artwork warming started")).not.toBeInTheDocument();

    warmLastError = null;
    fireEvent.click(screen.getByRole("button", { name: "Warm Artwork Cache" }));
    await waitFor(() => {
      expect(screen.getByRole("alert")).toHaveTextContent("Failed to start artwork warming");
    });
    expect(screen.queryByText("Artwork warming started")).not.toBeInTheDocument();
  });
});
