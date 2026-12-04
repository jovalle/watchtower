import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { Billboard } from "~/components/media/Billboard";

afterEach(cleanup);

it("exposes all enabled hero actions and keeps slide controls available on keyboard", () => {
  const surprise = vi.fn();
  const next = vi.fn();
  const select = vi.fn();
  const focus = vi.fn();
  render(<Billboard title="A Film" backdropUrl="/first.jpg" slideCount={2} activeIndex={1}
    slideTitles={["First Film", "A Film"]} onSurprise={surprise}
    onNextSlide={next} onSelectSlide={select} onFocusChange={focus} />);
  fireEvent.click(screen.getByRole("button", { name: "Surprise Me" }));
  expect(surprise).toHaveBeenCalledOnce();
  const nextButton = screen.getByRole("button", { name: "Next Featured Title" });
  nextButton.focus();
  expect(focus).toHaveBeenLastCalledWith(true);
  fireEvent.click(nextButton);
  expect(next).toHaveBeenCalledOnce();
  expect(screen.getByRole("button", { name: "Show Featured Title 2: A Film", pressed: true })).toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Show Featured Title 1: First Film" }));
  expect(select).toHaveBeenCalledWith(0);
  nextButton.blur();
  expect(focus).toHaveBeenLastCalledWith(false);
});

it("omits carousel controls for a single slide", () => {
  render(<Billboard title="A Film" backdropUrl="/first.jpg" />);
  expect(screen.queryByRole("group", { name: "Featured Slides" })).toBeNull();
  expect(screen.queryByRole("button", { name: "Next Featured Title" })).toBeNull();
});

it("allows rotation when the route focuses the hero heading", () => {
  const focus = vi.fn();
  render(<Billboard title="A Film" backdropUrl="/first.jpg" slideCount={2} onFocusChange={focus} />);
  const title = screen.getByRole("heading", { name: "A Film" });
  title.tabIndex = -1;
  title.focus();
  expect(title).toHaveFocus();
  expect(focus).not.toHaveBeenCalled();
});
