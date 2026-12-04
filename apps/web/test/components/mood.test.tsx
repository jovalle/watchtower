import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import WatchNavigation from "~/components/library/WatchNavigation";
import MoodPage from "~/routes/app.watch.mood";

vi.mock("@remix-run/react", async () => await import("react-router-dom"));
afterEach(cleanup);

const movies = [
  { ratingKey: "1", title: "The Comeback", type: "movie", detailsHref: "/app/media/movie/1", posterUrl: "" },
  { ratingKey: "2", title: "A Second Act", type: "movie", detailsHref: "/app/media/movie/2", posterUrl: "" },
];

it("opens Pick by Mood with the Watch page's active filters", async () => {
  const router = createMemoryRouter([
    { path: "/app/watch/movies", element: <WatchNavigation /> },
    { path: "/app/watch/mood", element: <h1>Pick by Mood</h1> },
  ], { initialEntries: ["/app/watch/movies?filter=inProgress&genre=Comedy&year=2020&page=3"] });
  render(<RouterProvider router={router} />);
  fireEvent.click(screen.getByRole("link", { name: "Pick by Mood" }));
  expect(await screen.findByRole("heading", { name: "Pick by Mood" })).toBeVisible();
  expect(Object.fromEntries(new URLSearchParams(router.state.location.search))).toEqual({
    mood: "feel-good", type: "movie", filter: "inProgress", genre: "Comedy", year: "2020",
  });
});

it("reveals and replaces a suggestion before the viewer starts playback", async () => {
  const router = createMemoryRouter([{
    path: "/app/watch/mood",
    element: <MoodPage />,
    loader: ({ request }) => {
      const params = new URL(request.url).searchParams;
      const pick = params.get("pick") === "1";
      const title = params.get("after") === "1" ? movies[1] : movies[0];
      return {
        filters: { mood: "feel-good", type: "movie", filter: "inProgress" },
        matches: movies,
        picking: pick,
        suggestion: pick
          ? { ...title, playHref: `/app/watch/${title.ratingKey}`, playLabel: "Resume", backdropUrl: "" }
          : null,
        error: null,
      };
    },
  }], { initialEntries: ["/app/watch/mood?type=movie&filter=inProgress"] });
  render(<RouterProvider router={router} />);
  expect(await screen.findByRole("link", { name: "The Comeback" })).toBeVisible();
  expect(screen.queryByRole("link", { name: "Resume" })).not.toBeInTheDocument();

  fireEvent.click(screen.getByRole("link", { name: "Shuffle" }));
  expect(await screen.findByRole("heading", { name: "The Comeback" })).toBeVisible();
  expect(screen.getByRole("link", { name: "Details" })).toHaveAttribute("href", "/app/media/movie/1");
  expect(screen.getByRole("link", { name: "Resume" })).toHaveAttribute("href", "/app/watch/1");

  fireEvent.click(screen.getByRole("link", { name: "Shuffle Again" }));
  expect(await screen.findByRole("heading", { name: "A Second Act" })).toBeVisible();
  expect(router.state.location.pathname).toBe("/app/watch/mood");
  expect(new URLSearchParams(router.state.location.search).get("filter")).toBe("inProgress");
  expect(screen.getByRole("link", { name: "Resume" })).toHaveAttribute("href", "/app/watch/2");
});
