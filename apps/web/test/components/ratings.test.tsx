import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, expect, it } from "vitest";
import { SourceRatings } from "~/components/media/ratings";

afterEach(cleanup);

it("displays the supplied source scales, including a zero critic score", () => {
  render(<SourceRatings ratings={{ imdb: { rating: "8.25" }, rottenTomatoes: { rating: "0%" } }} />);
  expect(screen.getByLabelText("IMDb 8.3 out of 10")).toBeInTheDocument();
  expect(screen.getByLabelText("Tomatometer 0%")).toBeInTheDocument();
});

it("omits unavailable or invalid sources without hiding usable scores", () => {
  render(<SourceRatings ratings={{ imdb: { rating: "N/A" }, rottenTomatoes: { rating: "45%" } }} />);
  expect(screen.queryByLabelText(/IMDb/)).toBeNull();
  expect(screen.getByText("45%")).toBeInTheDocument();
  expect(screen.queryByText("Popcornmeter")).toBeNull();
});

it("shows a verified zero audience score independently and links to the official title", () => {
  const url = "https://www.rottentomatoes.com/tv/a_show/s02";
  render(<SourceRatings ratings={{ rottenTomatoes: { rating: "79%" } }} popcornmeter={{ score: 0, url }} />);
  expect(screen.getByRole("link", { name: "Popcornmeter 0% on Rotten Tomatoes" })).toHaveAttribute("href", url);
  expect(screen.getByLabelText("Tomatometer 79%")).toBeInTheDocument();
  expect(screen.queryByLabelText(/IMDb/)).toBeNull();
});
