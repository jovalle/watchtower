import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import BoxOfficePage from "~/routes/app.discover_.boxoffice";

const originalShow = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, "showModal");
const originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, "close");
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  for (const [name, descriptor] of [["showModal", originalShow], ["close", originalClose]] as const) {
    if (descriptor) Object.defineProperty(HTMLDialogElement.prototype, name, descriptor);
    else Reflect.deleteProperty(HTMLDialogElement.prototype, name);
  }
});

it("confirms a Quick Request through the shared API and returns focus to the card's updated action", async () => {
  vi.spyOn(window, "scrollTo").mockImplementation(() => {});
  Object.defineProperty(HTMLDialogElement.prototype, "showModal", { configurable: true, value: function (this: HTMLDialogElement) { this.open = true; } });
  Object.defineProperty(HTMLDialogElement.prototype, "close", { configurable: true, value: function (this: HTMLDialogElement) { this.open = false; } });
  const route = "/app/discover/boxoffice";
  const chart = { start: "2026-11-27", end: "2026-11-29", source: "Operator Test Chart", publishedAt: "2026-11-30T17:00:00Z", market: "US", currency: "USD" };
  const upstream = vi.fn(async (_url: string, init?: RequestInit) => Response.json(init?.method === "POST"
    ? { ok: true, native: true, status: "pending", status4k: "unknown" }
    : { native: true, status: "unknown", status4k: "unknown", requests: [], seasons: [] }));
  vi.stubGlobal("fetch", upstream);
  const router = createMemoryRouter([{ path: route, element: <BoxOfficePage />, loader: () => ({
    nativeRequests: true, refreshFailed: false, late: false, chart, page: 1, pages: 1, markets: ["US"], weeks: [chart],
    rows: [{ rank: 1, title: "Night Signal", grossMinor: 2840000000, movement: "new", movie: { tmdbId: 17, title: "Night Signal", action: { kind: "request" } } }],
  }) }], { initialEntries: [route] });
  render(<RouterProvider router={router} />);
  expect(await screen.findByText("$28,400,000")).toBeInTheDocument();
  expect(screen.getByRole("link", { name: "Night Signal" })).toHaveAttribute("href", "/app/media/movie/tmdb-17");
  const open = screen.getByRole("button", { name: "Quick Request" });
  open.focus();
  fireEvent.click(open);
  expect(screen.getByRole("dialog", { name: "Request Night Signal" })).toBeInTheDocument();
  expect(screen.getByText("Movies (destination selected during review)")).toBeInTheDocument();
  expect(await screen.findByLabelText("Requested Quality")).toHaveValue("standard");
  fireEvent.click(await screen.findByRole("button", { name: "Confirm Request" }));
  const view = await screen.findByRole("link", { name: "View Request" });
  await waitFor(() => expect(view).toHaveFocus());
  expect(upstream.mock.calls.filter(([, init]) => init?.method === "POST")).toEqual([
    ["/api/seerr", expect.objectContaining({ body: JSON.stringify({ type: "movie", tmdbId: 17, is4k: false }) })],
  ]);
  expect(router.state.location.pathname).toBe(route);
});
