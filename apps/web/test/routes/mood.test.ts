import { afterEach, expect, it, vi } from "vitest";
import { loader } from "~/routes/app.watch.mood";

vi.mock("~/lib/auth/session.server", () => ({
  requireServerToken: async (request: Request) => request.headers.get("Fixture-Profile"),
}));
vi.mock("~/lib/env.server", () => ({
  env: { PLEX_SERVER_URL: "http://plex.test", PLEX_CLIENT_ID: "fixture" },
}));

const film = (ratingKey: string, genre: string, extra = {}) => ({
  ratingKey, title: `Film ${ratingKey}`, guid: `plex://movie/${ratingKey}`,
  type: "movie", year: 2020, Genre: [{ tag: genre }], ...extra,
});

const watch = (query = "", profile = "owner") =>
  loader({
    request: new Request(`http://watchtower.test/app/watch/mood?${query}`, {
      headers: { "Fixture-Profile": profile },
    }),
    params: {},
    context: {},
  });

const directory = (...entries: object[]) => Response.json({ MediaContainer: { Directory: entries } });
const metadata = (...items: object[]) =>
  Response.json({ MediaContainer: { totalSize: items.length, offset: 0, Metadata: items } });

function plex(respond: (url: URL, profile: string) => Response) {
  const fetcher = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(String(input));
    expect(url.origin).toBe("http://plex.test");
    return respond(url, new Headers(init?.headers).get("X-Plex-Token") || "");
  });
  vi.stubGlobal("fetch", fetcher);
  return fetcher;
}

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it("builds a shortlist with the signed-in profile's library, genre, year and watch state", async () => {
  const paths: string[] = [];
  plex((url, profile) => {
    paths.push(url.pathname);
    if (url.pathname === "/library/sections") {
      return directory({ key: profile === "member" ? "1" : "2", type: "movie" }, { key: "shows", type: "show" });
    }
    if (/\/genre$/.test(url.pathname)) {
      return directory({ key: profile === "member" ? "5" : "6", title: "Comedy" });
    }
    expect(url.searchParams.get("inProgress")).toBe("1");
    expect(url.searchParams.get("year")).toBe("2020");
    expect(url.searchParams.get("genre")).toBe(profile === "member" ? "5" : "6");
    return metadata(film(profile === "member" ? "11" : "22", "Comedy", { viewOffset: 60_000 }));
  });

  const filters = "type=movie&genre=Comedy&year=2020&filter=inProgress";
  const memberResponse = await watch(filters, "member");
  expect(memberResponse.headers.get("Cache-Control")).toBe("private, no-store");
  const member = await memberResponse.json();
  const owner = await (await watch(filters)).json();
  expect(member.matches.map(({ ratingKey }: { ratingKey: string }) => ratingKey)).toEqual(["11"]);
  expect(owner.matches.map(({ ratingKey }: { ratingKey: string }) => ratingKey)).toEqual(["22"]);
  expect(member.suggestion).toBeNull();
  expect(paths).toEqual([
    "/library/sections", "/library/sections/1/genre", "/library/sections/1/all",
    "/library/sections", "/library/sections/2/genre", "/library/sections/2/all",
  ]);
});

it("matches genre or specific summary terms, and reports empty moods without a fallback pick", async () => {
  plex((url) => url.pathname === "/library/sections"
    ? directory({ key: "1", type: "movie" })
    : metadata(
      film("1", "Science Fiction"),
      film("2", "Drama", { summary: "A closed time loop repeatedly traps the crew." }),
      film("3", "Drama", { summary: "The performers look to fix the timeline of the recital." }),
    ));

  const data = await (await watch("mood=mind-benders", "genre-and-summary")).json();
  expect(data.matches.map(({ ratingKey }: { ratingKey: string }) => ratingKey)).toEqual(["1", "2"]);
  const empty = await (await watch("mood=crime-thriller&pick=1", "genre-and-summary")).json();
  expect(empty.matches).toEqual([]);
  expect(empty.suggestion).toBeNull();
  expect(empty.error).toBeNull();
});

it("excludes the last title and its duplicate editions when another match exists", async () => {
  vi.spyOn(Math, "random").mockReturnValue(0);
  plex((url) => {
    if (url.pathname === "/library/sections") return directory({ key: "1", type: "movie" });
    expect(url.searchParams.get("unwatched")).toBe("1");
    return metadata(
      film("1", "Comedy"),
      film("2", "Comedy", { guid: "plex://movie/1" }),
      film("3", "Family"),
      film("4", "Horror"),
    );
  });

  const first = await (await watch("filter=unwatched&pick=1", "repeat")).json();
  expect(first.suggestion).toMatchObject({ ratingKey: "1", playHref: "/app/watch/1", playLabel: "Play" });
  const next = await (await watch("filter=unwatched&pick=1&after=1", "repeat")).json();
  expect(next.suggestion?.ratingKey).toBe("3");
  expect(next.matches).toHaveLength(2);
});

it("keeps a sole match available and uses the existing movie loader's resume path", async () => {
  plex((url) => url.pathname === "/library/sections"
    ? directory({ key: "1", type: "movie" })
    : metadata(film("7", "Thriller", { viewOffset: 60000 })));

  const data = await (await watch("mood=crime-thriller&pick=1&after=7", "single")).json();
  expect(data.suggestion).toMatchObject({ ratingKey: "7", playHref: "/app/watch/7", playLabel: "Resume" });
});

it("uses the series on-deck episode and its resume state rather than a series rating key", async () => {
  plex((url) => {
    if (url.pathname === "/library/sections") return directory({ key: "shows", type: "show" });
    if (url.pathname === "/library/sections/shows/all") {
      expect(url.searchParams.get("inProgress")).toBe("1");
      return metadata({ ratingKey: "show", guid: "plex://show/a", title: "Crime Drama", type: "show", Genre: [{ tag: "Crime" }] });
    }
    if (url.pathname === "/library/metadata/show/children") return metadata(
      { ratingKey: "specials", type: "season", index: 0, leafCount: 1 },
      { ratingKey: "watched", type: "season", index: 1, leafCount: 2, viewedLeafCount: 2 },
      { ratingKey: "started", type: "season", index: 2, leafCount: 2, viewedLeafCount: 1 }
    );
    expect(url.pathname).toBe("/library/metadata/started/children");
    return metadata(
      { ratingKey: "unwatched", type: "episode", index: 1 },
      { ratingKey: "current", type: "episode", index: 2, viewOffset: 60_000 }
    );
  });

  const data = await (await watch("mood=crime-thriller&type=show&filter=inProgress&pick=1", "series")).json();
  expect(data.suggestion).toMatchObject({
    ratingKey: "show", detailsHref: "/app/media/show/show",
    playHref: "/app/watch/current", playLabel: "Resume",
  });
});

it("reports Plex failures separately from an empty mood", async () => {
  plex(() => new Response(null, { status: 503 }));
  const response = await watch("", "failure");
  expect(response.status).toBe(503);
  const data = await response.json();
  expect(data.error).toMatch(/library/i);
  expect(data.matches).toEqual([]);
});
