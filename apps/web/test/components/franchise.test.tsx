import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { FranchiseRail } from "~/components/media/FranchiseRail";
import type { Franchise, FranchiseFilm } from "~/lib/franchise";
import FranchisePage from "~/routes/app.franchises.$key";

vi.mock("@remix-run/react", async () => await import("react-router-dom"));
vi.mock("~/components/media/RequestModal", () => ({
  RequestModal: ({ item }: { item: { title: string; tmdbId: number } }) => (
    <dialog open aria-label={`Request ${item.title}`}>{item.tmdbId}</dialog>
  ),
}));
afterEach(cleanup);

function film(tmdbId: number, title: string, releaseDate: string, ratingKey: string | null, watched = false): FranchiseFilm {
  return {
    tmdbId, title, releaseDate, posterUrl: null, ratingKey, watched,
    detailsHref: `/app/media/movie/${ratingKey ?? `tmdb-${tmdbId}`}`,
    playHref: ratingKey ? `/app/watch/${ratingKey}` : null,
  };
}

const franchise: Franchise = {
  key: "star-wars", name: "Star Wars", backdropUrl: null, inLibrary: 2, watched: 0, chronological: true,
  films: [
    film(1895, "Revenge of the Sith", "2005-05-19", null),
    film(330459, "Rogue One", "2016-12-16", "43"),
    film(11, "A New Hope", "1977-05-25", "42"),
  ],
};

function renderFlow(entry = franchise, path = "/app") {
  const router = createMemoryRouter([
    {
      path: "/app",
      element: <FranchiseRail items={[{ ...entry, total: entry.films.length }]} />,
    },
    {
      path: "/app/franchises/:key",
      element: <FranchisePage />,
      loader: ({ request }) => ({
        franchise: entry,
        order: new URL(request.url).searchParams.get("order") === "release" ? "release" : "chronological",
        canRequest: true,
        error: null,
        retryable: false,
      }),
    },
  ], { initialEntries: [path] });
  render(<RouterProvider router={router} />);
}

function displayedTitles() {
  return screen.getAllByRole("listitem").map((row) => within(row).getByRole("heading").textContent);
}

it("opens the Home card and uses the displayed order for Play Next Unwatched", async () => {
  renderFlow();
  fireEvent.click(screen.getByRole("link", { name: /star wars.*2 of 3 in library/i }));
  expect(await screen.findByRole("heading", { name: "Star Wars", level: 1 })).toBeVisible();
  expect(displayedTitles()).toEqual(["Revenge of the Sith", "Rogue One", "A New Hope"]);
  expect(screen.getByText("2 of 3 in Library")).toBeVisible();
  expect(screen.getByText("0 Watched")).toBeVisible();
  expect(screen.getByRole("link", { name: "Play Next Unwatched" })).toHaveAttribute("href", "/app/watch/43");

  fireEvent.click(screen.getByRole("link", { name: "Release Order" }));
  const order = await screen.findByRole("link", { name: "Release Order", current: true });
  expect(order).toBeVisible();
  expect(displayedTitles()).toEqual(["A New Hope", "Revenge of the Sith", "Rogue One"]);
  expect(screen.getByRole("link", { name: "Play Next Unwatched" })).toHaveAttribute("href", "/app/watch/42");
});

it("opens the exact missing title's detail or existing request dialog", async () => {
  renderFlow(franchise, "/app/franchises/star-wars");
  const row = (await screen.findByRole("heading", { name: "Revenge of the Sith" })).closest("li")!;
  expect(within(row).getByText("Missing from Library")).toBeVisible();
  expect(within(row).getByRole("link", { name: "Details" })).toHaveAttribute("href", "/app/media/movie/tmdb-1895");
  fireEvent.click(within(row).getByRole("button", { name: "Request" }));
  expect(screen.getByRole("dialog", { name: "Request Revenge of the Sith" })).toHaveTextContent("1895");
});

it("shows an all-watched state without suggesting a rewatch", async () => {
  renderFlow({
    ...franchise,
    watched: 2,
    films: franchise.films.map((entry) => ({ ...entry, watched: Boolean(entry.ratingKey) })),
  }, "/app/franchises/star-wars");
  expect(await screen.findByText("You’ve watched every installment available in your library.")).toBeVisible();
  expect(screen.queryByRole("link", { name: "Play Next Unwatched" })).not.toBeInTheDocument();
  expect(screen.getAllByText("Watched")).toHaveLength(2);
});
