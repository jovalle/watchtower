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
