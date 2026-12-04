import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { useRef } from "react";
import { Header } from "~/components/layout/Header";
import { MobileBottomNavigation } from "~/components/layout/bottom";
import { useRouteFocus } from "~/hooks/useRouteFocus";
import type { PlexUser } from "~/lib/auth/plex.server";
vi.mock("@remix-run/react", async () => await import("react-router-dom"));
const user = { id: 1, username: "Tester", title: "Tester" } as PlexUser;
beforeEach(() => {
  vi.spyOn(window, "scrollTo").mockImplementation(() => {});
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute("open", ""); };
  HTMLDialogElement.prototype.show = function () { this.setAttribute("open", ""); };
  HTMLDialogElement.prototype.close = function () { this.removeAttribute("open"); };
  vi.stubGlobal("fetch", vi.fn(async () => new Response(JSON.stringify({ sessions: [] }), { headers: { "Content-Type": "application/json" } })));
  vi.stubGlobal("matchMedia", () => ({ matches: false, addEventListener() {}, removeEventListener() {} }));
});
afterEach(() => { cleanup(); vi.restoreAllMocks(); vi.unstubAllGlobals(); });
function mount(discoveryDisabled = false, path = "/app/watch/movies", isOwner = false) {
  const router = createMemoryRouter([
    { path: "/app/*", element: <><Header user={user} discoveryDisabled={discoveryDisabled} isOwner={isOwner} /><MobileBottomNavigation discoveryDisabled={discoveryDisabled} /></> },
    { path: "/api/notifications", loader: () => ({ unread: 0 }) },
  ], { initialEntries: [path] });
  render(<RouterProvider router={router} />);
  return router;
}
it("opens activity from navigation after closing the menu and restores focus", async () => {
  mount();
  const menu = screen.getByRole("button", { name: "Open Menu" });
  menu.focus();
  fireEvent.click(menu);
  const dialog = screen.getByRole("dialog", { name: "Navigation Menu" });
  expect(within(dialog).getByRole("link", { name: "Notifications" })).toHaveAttribute("href", "/app/notifications");
  expect(within(dialog).getByRole("link", { name: "Watch Together History" })).toHaveAttribute("href", "/app/rooms/history");
  fireEvent.click(within(dialog).getByRole("button", { name: "Streaming Activity" }));
  await waitFor(() => expect(dialog).not.toHaveAttribute("open"));
  expect(screen.getByRole("dialog", { name: "Streaming Activity" })).toBeVisible();
  fireEvent.keyDown(document, { key: "Escape" });
  await waitFor(() => expect(menu).toHaveFocus());
});
it("closes navigation on links and Escape and preserves discovery restrictions", async () => {
  const router = mount(true);
  expect(screen.queryByRole("link", { name: "Discover", hidden: true })).toBeNull();
  const menu = screen.getByRole("button", { name: "Open Menu" });
  fireEvent.click(menu);
  let dialog = screen.getByRole("dialog", { name: "Navigation Menu" });
  fireEvent.click(within(dialog).getByRole("link", { name: "Notifications" }));
  await waitFor(() => expect(router.state.location.pathname).toBe("/app/notifications"));
  expect(dialog).not.toHaveAttribute("open");
  fireEvent.click(menu);
  dialog = screen.getByRole("dialog", { name: "Navigation Menu" });
  fireEvent(dialog, new Event("cancel", { bubbles: true }));
  await waitFor(() => expect(dialog).not.toHaveAttribute("open"));
});

it("closes overlays when switching between compact and desktop navigation", async () => {
  const breakpoint = Object.assign(new EventTarget(), { matches: false });
  vi.stubGlobal("matchMedia", () => breakpoint);
  mount();
  fireEvent.click(screen.getByRole("button", { name: "Open Menu" }));
  const menu = screen.getByRole("dialog", { name: "Navigation Menu" });
  fireEvent.click(within(menu).getByRole("button", { name: "Streaming Activity" }));
  const activity = screen.getByRole("dialog", { name: "Streaming Activity" });
  await act(async () => { breakpoint.matches = true; breakpoint.dispatchEvent(new Event("change")); });
  expect(activity).not.toHaveAttribute("open");
  expect(menu).not.toHaveAttribute("open");
});

it("releases the mobile scroll lock when navigation changes the page", async () => {
  const router = mount();
  fireEvent.click(screen.getByRole("button", { name: "Open Menu" }));
  const menu = screen.getByRole("dialog", { name: "Navigation Menu" });
  expect(document.documentElement.style.overflowY).toBe("hidden");

  await act(async () => { await router.navigate("/app/search"); });

  expect(menu).not.toHaveAttribute("open");
  expect(document.documentElement.style.overflowY).toBe("");
});

function SearchFixture({ search = false }: { search?: boolean }) {
  const main = useRef<HTMLElement>(null);
  useRouteFocus(main);
  return <>
    <Header user={user} />
    <main ref={main}>
      <h1>{search ? "Search" : "Movies"}</h1>
      {search ? <input type="search" aria-label="Search titles" defaultValue="night" data-route-focus /> : <>
        <textarea aria-label="Review" />
        <div contentEditable suppressContentEditableWarning><span>Editable title</span></div>
        <div role="textbox" aria-label="Custom field" />
        <dialog aria-label="Request"><button type="button">Confirm</button></dialog>
        <div hidden data-player-page><button type="button">Play</button></div>
      </>}
      <button type="button">Browse</button>
    </main>
  </>;
}

function mountShortcut(path = "/app/watch/movies") {
  const search = vi.fn(() => null);
  const router = createMemoryRouter([
    { path: "/app/watch/movies", element: <SearchFixture /> },
    { path: "/app/search", loader: search, element: <SearchFixture search /> },
    { path: "/api/notifications", loader: () => ({ unread: 0 }) },
  ], { initialEntries: [path] });
  render(<RouterProvider router={router} />);
  return { router, search };
}

it("advertises slash and opens Search on shifted keyboard layouts", async () => {
  const { router, search } = mountShortcut();
  const link = screen.getByRole("link", { name: "Search" });
  expect(link).toHaveAttribute("aria-keyshortcuts", "/");
  expect(within(link).getByText("/").tagName).toBe("KBD");
  expect(fireEvent.keyDown(screen.getByRole("heading", { name: "Movies" }), { key: "/", shiftKey: true })).toBe(false);
  expect(await screen.findByRole("searchbox")).toHaveFocus();
  expect(router.state.location.pathname).toBe("/app/search");
  expect(search).toHaveBeenCalledTimes(1);
  await act(async () => { await router.navigate(-1); });
  expect(router.state.location.pathname).toBe("/app/watch/movies");
});

it("focuses the existing Search field without changing the query, loader, or history", async () => {
  const { router, search } = mountShortcut("/app/search?q=night");
  const input = await screen.findByRole("searchbox");
  const locationKey = router.state.location.key;
  const browse = screen.getByRole("button", { name: "Browse" });
  browse.focus();
  expect(fireEvent.keyDown(browse, { key: "/" })).toBe(false);
  expect(input).toHaveFocus();
  expect(input).toHaveValue("night");
  expect(router.state.location.search).toBe("?q=night");
  expect(router.state.location.key).toBe(locationKey);
  expect(search).toHaveBeenCalledTimes(1);
  expect(fireEvent.keyDown(input, { key: "/" })).toBe(true);
});

it("leaves slash to editors, modal and player contexts, and other key handlers", () => {
  const { router, search } = mountShortcut();
  const browse = screen.getByRole("button", { name: "Browse" });
  for (const target of [
    screen.getByRole("textbox", { name: "Review" }),
    screen.getByText("Editable title"),
    screen.getByRole("textbox", { name: "Custom field" }),
  ]) expect(fireEvent.keyDown(target, { key: "/" })).toBe(true);

  const dialog = document.querySelector("dialog[aria-label=Request]")!;
  dialog.setAttribute("open", "");
  expect(fireEvent.keyDown(dialog.querySelector("button")!, { key: "/" })).toBe(true);
  expect(fireEvent.keyDown(browse, { key: "/" })).toBe(true);
  dialog.removeAttribute("open");
  const player = document.querySelector<HTMLElement>("[data-player-page]")!;
  player.hidden = false;
  expect(fireEvent.keyDown(player.querySelector("button")!, { key: "/" })).toBe(true);
  player.hidden = true;

  for (const options of [{ altKey: true }, { metaKey: true }, { ctrlKey: true }, { repeat: true }, { isComposing: true }]) {
    expect(fireEvent.keyDown(browse, { key: "/", ...options })).toBe(true);
  }
  browse.addEventListener("keydown", (event) => event.preventDefault(), { once: true });
  fireEvent.keyDown(browse, { key: "/" });
  expect(router.state.location.pathname).toBe("/app/watch/movies");
  expect(search).not.toHaveBeenCalled();
});

it.each(["metaKey", "ctrlKey"])("retains the Search shortcut using %s", async (modifier) => {
  mountShortcut();
  expect(fireEvent.keyDown(screen.getByRole("button", { name: "Browse" }), { key: "k", [modifier]: true })).toBe(false);
  expect(await screen.findByRole("searchbox")).toHaveFocus();
});

it.each([
  ["/app", "Home"],
  ["/app/watch/series", "Series"],
  ["/app/media/show/42", "Series"],
  ["/app/watch/movies", "Movies"],
  ["/app/media/movie/42", "Movies"],
  ["/app/stuff/watchlist", "Watchlist"],
  ["/app/discover/releases", "Discover"],
  ["/app/media/movie/tmdb-42", "Discover"],
])("marks %s as %s across primary navigation", (path, label) => {
  mount(false, path);
  for (const navigation of ["Primary Navigation", "Mobile Navigation"]) {
    const nav = within(screen.getByRole("navigation", { name: navigation }));
    expect(nav.getAllByRole("link").map((link) => link.textContent)).toEqual(["Home", "Series", "Movies", "Watchlist", "Discover"]);
    expect(nav.getByRole("link", { name: label, current: "page" })).toBeInTheDocument();
  }
  expect(within(screen.getByRole("banner")).getByRole("link", { name: "Settings" })).toHaveAttribute("href", "/app/settings");
});

it("keeps My Stuff available from desktop and mobile menus", () => {
  mount();
  fireEvent.click(screen.getByRole("button", { name: "Account Menu" }));
  expect(screen.getByRole("link", { name: "My Stuff" })).toHaveAttribute("href", "/app/stuff");
  fireEvent.keyDown(document, { key: "Escape" });
  fireEvent.click(screen.getByRole("button", { name: "Open Menu" }));
  const menu = within(screen.getByRole("dialog", { name: "Navigation Menu" }));
  expect(menu.getByRole("link", { name: "My Stuff" })).toHaveAttribute("href", "/app/stuff");
  expect(menu.getByRole("link", { name: "Watch" })).toHaveAttribute("href", "/app/watch");
});

it.each([true, false])("only offers Server Activity to an owner in either menu (owner=%s)", (isOwner) => {
  mount(false, "/app", isOwner);
  fireEvent.click(screen.getByRole("button", { name: "Account Menu" }));
  expect(screen.queryByRole("link", { name: "Server Activity" })?.getAttribute("href")).toBe(isOwner ? "/app/activity" : undefined);
  fireEvent.keyDown(document, { key: "Escape" });
  fireEvent.click(screen.getByRole("button", { name: "Open Menu" }));
  const menu = within(screen.getByRole("dialog", { name: "Navigation Menu" }));
  expect(menu.queryByRole("link", { name: "Server Activity" })?.getAttribute("href")).toBe(isOwner ? "/app/activity" : undefined);
});
