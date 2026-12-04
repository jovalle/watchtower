import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { TrendingRail } from "~/components/media/TrendingRail";

afterEach(cleanup);

const items = Array.from({ length: 10 }, (_, index) => ({
  ratingKey: String(index + 1),
  title: `Movie ${index + 1}`,
  posterUrl: "",
  year: "2026",
}));

it("exposes one accessible rank per poster and keeps details and Play separate", () => {
  const onDetails = vi.fn();
  const onPlay = vi.fn();
  render(<TrendingRail items={items} onDetails={onDetails} onPlay={onPlay} />);
  expect(screen.getAllByRole("button", { name: /^Rank / })).toHaveLength(10);
  expect(screen.getByText("10")).toHaveAttribute("aria-hidden", "true");
  fireEvent.click(screen.getByRole("button", { name: "Rank 10, Movie 10, 2026" }));
  expect(onDetails).toHaveBeenCalledWith(items[9]);
  expect(onPlay).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Play Movie 10" }));
  expect(onPlay).toHaveBeenCalledWith(items[9]);
});

it("renders only available ranks and hides the rail when empty", () => {
  const handlers = { onPlay: vi.fn(), onDetails: vi.fn() };
  const { rerender } = render(<TrendingRail items={items.slice(0, 2)} {...handlers} />);
  expect(screen.getAllByRole("button", { name: /^Rank / })).toHaveLength(2);
  rerender(<TrendingRail items={[]} {...handlers} />);
  expect(screen.queryByText("Top 10 Trending Movies")).not.toBeInTheDocument();
});
