import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, redirect, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import Notifications from "~/routes/app.notifications";
import LinkDevicePage from "~/routes/app.link";
import DeviceLinkedPage from "~/routes/app.link_.success";

vi.mock("@remix-run/react", async () => await import("react-router-dom"));
afterEach(cleanup);

it("shows a notification load error without claiming the inbox is empty", async () => {
  const router = createMemoryRouter([{ path: "/", element: <Notifications />, loader: () => ({ asOf: 0, notifications: [], limited: false, error: "Seerr unavailable" }) }]);
  render(<RouterProvider router={router} />);
  expect(await screen.findByRole("alert")).toHaveTextContent("Seerr unavailable");
  expect(screen.queryByRole("heading", { name: "No Updates Yet" })).not.toBeInTheDocument();
  expect(screen.getByRole("button", { name: "Mark All Read" })).toBeDisabled();
});

it("disables read actions while submitting and exposes action errors", async () => {
  let finish!: (result: { error: string }) => void;
  const router = createMemoryRouter([{
    path: "/", element: <Notifications />,
    loader: () => ({ asOf: 0, notifications: [{ id: "1", title: "Arrival", state: "Available", createdAt: 0, read: false, href: "/app/requests" }], error: null, limited: false }),
    action: () => new Promise((resolve) => { finish = resolve; }),
  }]);
  render(<RouterProvider router={router} />);
  const markAll = await screen.findByRole("button", { name: "Mark All Read" });
  expect(markAll).toHaveAttribute("title", "Mark All Read");
  expect(markAll).toHaveTextContent("Mark All Read");
  fireEvent.click(markAll);
  await waitFor(() => expect(screen.getByRole("button", { name: "Mark as Read" })).toBeDisabled());
  await act(async () => finish({ error: "Couldn't mark notifications read." }));
  expect(await screen.findByRole("alert")).toHaveTextContent("Couldn't mark notifications read.");
});

it("filters to unread notifications and marks an individual poster row read in place", async () => {
  let read = false;
  const router = createMemoryRouter([{
    path: "/app/notifications", element: <Notifications />,
    loader: () => ({
      asOf: 100,
      notifications: [
        { id: "arrival", title: "Arrival", posterUrl: "/arrival.jpg", state: "Available", createdAt: 100, read, href: "/app/media/movie/tmdb-1" },
        { id: "alien", title: "Alien", state: "Approved", createdAt: 50, read: true, href: "/app/media/movie/tmdb-2" },
      ], error: null, limited: false,
    }),
    action: async ({ request }) => {
      read = (await request.formData()).get("id") === "arrival";
      return { unread: read ? 0 : 1 };
    },
  }], { initialEntries: ["/app/notifications?filter=unread"] });
  render(<RouterProvider router={router} />);
  const title = await screen.findByRole("heading", { name: "Arrival" });
  expect(title.closest("a")).toHaveAttribute("href", "/app/media/movie/tmdb-1");
  expect(title.closest("a")?.querySelector("img")).toHaveAttribute("src", "/arrival.jpg");
  expect(screen.queryByRole("heading", { name: "Alien" })).not.toBeInTheDocument();
  fireEvent.click(screen.getByRole("button", { name: "Mark as Read" }));
  expect(await screen.findByRole("heading", { name: "You’re All Caught Up" })).toBeInTheDocument();
  expect(router.state.location.search).toBe("?filter=unread");
  fireEvent.click(screen.getByRole("link", { name: "All" }));
  expect(await screen.findByRole("heading", { name: "Alien" })).toBeInTheDocument();
});

it("prevents repeat device link submissions and announces invalid codes as errors", async () => {
  let finish!: (result: { ok: boolean; message: string; authorization: null }) => void;
  const router = createMemoryRouter([{
    path: "/", element: <LinkDevicePage />,
    loader: () => ({ code: "ABCD-EFGH", csrf: "fixture", devices: [] }),
    action: () => new Promise((resolve) => { finish = resolve; }),
  }]);
  render(<RouterProvider router={router} />);
  const submit = await screen.findByRole("button", { name: "Continue" });
  fireEvent.click(submit);
  await waitFor(() => expect(submit).toBeDisabled());
  await act(async () => finish({ ok: false, message: "That code is invalid or has expired.", authorization: null }));
  expect(await screen.findByRole("alert")).toHaveTextContent("That code is invalid or has expired.");
  expect(submit).not.toBeDisabled();
});

it.each([
  { button: "Link Device", intent: "approve" },
  { button: "Deny", intent: "deny" },
])("reviews the matched device inline and submits $intent", async ({ button, intent }) => {
  const code = "BCDF-GHJK";
  const action = vi.fn(async ({ request }: { request: Request }) => {
    const form = await request.formData();
    if (form.get("intent") === "lookup") {
      return { ok: true, message: null, authorization: {
        code: "BCDFGHJK", deviceName: "Living Room TV", platform: "android-tv",
        model: "SHIELD", appVersion: "1.8.1", ageSeconds: 10, origin: "https://watchtower.example",
      } };
    }
    expect(form.get("intent")).toBe(intent);
    expect(form.get("code")).toBe("BCDFGHJK");
    expect(form.get("csrf")).toBe("fixture");
    return intent === "approve"
      ? redirect("/app/link/success", 303)
      : { ok: true, message: "Link request denied.", authorization: null };
  });
  const router = createMemoryRouter([
    {
      path: "/app/link", element: <LinkDevicePage />,
      loader: () => ({ code: "", csrf: "fixture", devices: [] }), action,
    },
    {
      path: "/app/link/success", element: <DeviceLinkedPage />,
      loader: () => ({ deviceName: "Living Room TV", platform: "android-tv", model: "SHIELD" }),
    },
  ], { initialEntries: ["/app/link"] });
  render(<RouterProvider router={router} />);

  fireEvent.change(await screen.findByRole("textbox", { name: "Device Link Code" }), { target: { value: code } });
  fireEvent.click(screen.getByRole("button", { name: "Continue" }));
  expect(await screen.findByRole("heading", { name: "Confirm Your Device" })).toHaveFocus();
  expect(screen.getByText("Living Room TV")).toBeVisible();
  expect(screen.getByText("SHIELD")).toBeVisible();
  expect(screen.queryByRole("textbox", { name: "Device Link Code" })).not.toBeInTheDocument();
  expect(screen.getByRole("heading", { name: "Linked Devices" })).toBeVisible();

  fireEvent.click(screen.getByRole("button", { name: button }));
  if (intent === "approve") {
    expect(await screen.findByRole("heading", { name: "Device Linked" })).toBeVisible();
    expect(router.state.location.pathname).toBe("/app/link/success");
    expect(screen.getByRole("link", { name: "Go Home" })).toHaveAttribute("href", "/app");
    fireEvent.click(screen.getByRole("link", { name: "Link Another Device" }));
    const input = await screen.findByRole("textbox", { name: "Device Link Code" });
    expect(input).toHaveValue("");
  } else {
    expect(await screen.findByText("Link request denied.")).toHaveAttribute("role", "status");
    const input = screen.getByRole("textbox", { name: "Device Link Code" });
    expect(input).toHaveValue(code);
    expect(input).toHaveFocus();
  }
  expect(action).toHaveBeenCalledTimes(2);
});
