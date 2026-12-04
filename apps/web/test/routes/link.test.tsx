import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import { linkCsrfToken } from "~/lib/native/link.server";
import { createAuthorization, resetPairingForTests } from "~/lib/native/pairing.server";
import { resetNativeRateLimitsForTests } from "~/lib/native/rate-limit.server";
import LinkDevicePage, { action, loader } from "~/routes/app.link";
import DeviceLinkedPage, { loader as successLoader } from "~/routes/app.link_.success";

vi.mock("~/lib/auth/plex.server", () => ({
  getPlexUser: async () => ({ id: 1, title: "Fixture User" }),
  checkServerAccessDetailed: async () => ({ status: "ok", serverToken: "server-token" }),
}));
vi.mock("~/lib/auth/session.server", () => ({ getPlexToken: async () => "plex-token" }));
vi.mock("~/lib/config/server-config.server", async (original) => ({
  ...await original<typeof import("~/lib/config/server-config.server")>(),
  getServerConfig: () => ({ machineIdentifier: "fixture", serverName: "Fixture Server" }),
}));
vi.mock("~/lib/native/device-store.server", async (original) => ({
  ...await original<typeof import("~/lib/native/device-store.server")>(),
  listAccountDevices: async () => [],
}));

const origin = "https://watchtower.test";
const linkPath = "/app/link";

afterEach(() => {
  cleanup();
  resetPairingForTests();
  resetNativeRateLimitsForTests();
});

it("formats the prefilled link code and pasted characters like the Android screen", async () => {
  const router = createMemoryRouter([
    {
      path: linkPath,
      element: <LinkDevicePage />,
      loader: ({ request, params }) => loader({ request, params, context: {} }),
    },
  ], { initialEntries: [`${linkPath}?code=BCDFGH23`] });
  render(<RouterProvider router={router} />);

  const input = await screen.findByRole("textbox", { name: "Device Link Code" });
  expect(input).toHaveValue("BCDF-GH23");
  fireEvent.change(input, { target: { value: " wxyz 4567 " } });
  expect(input).toHaveValue("WXYZ-4567");
});

it("opens a dedicated confirmation page that remains available on reload", async () => {
  const authorization = createAuthorization({
    deviceName: "Living Room SHIELD", platform: "android-tv", model: null, appVersion: null,
  }, origin, "fixture-ip");
  const response = await action({
    request: new Request(origin + linkPath, {
      method: "POST",
      headers: { Origin: origin },
      body: new URLSearchParams({
        intent: "approve", code: authorization.userCode, csrf: linkCsrfToken("plex-token"),
      }),
    }),
    params: {},
    context: {},
  });

  expect(response.status).toBe(303);
  expect(response.headers.get("Location")).toBe("/app/link/success");
  const cookie = response.headers.get("Set-Cookie")?.split(";", 1)[0] ?? "";
  const successUrl = `${origin}/app/link/success`;
  const loadConfirmation = () => successLoader({
    request: new Request(successUrl, { headers: { Cookie: cookie } }),
    params: {},
    context: {},
  });
  const firstVisit = await loadConfirmation();
  expect(await firstVisit.json()).toEqual({
    deviceName: "Living Room SHIELD", platform: "android-tv", model: null,
  });

  const router = createMemoryRouter([
    { path: "/app/link/success", element: <DeviceLinkedPage />, loader: loadConfirmation },
  ], { initialEntries: ["/app/link/success"] });
  render(<RouterProvider router={router} />);
  expect(await screen.findByRole("heading", { name: "Device Linked" })).toBeVisible();
  expect(screen.getByText("Living Room SHIELD")).toBeVisible();
  expect(screen.queryByRole("textbox", { name: "Device Link Code" })).not.toBeInTheDocument();
  expect(screen.getByRole("link", { name: "Link Another Device" })).toHaveAttribute("href", linkPath);
});

it("returns direct visits without an approval receipt to the link form", async () => {
  await expect(successLoader({
    request: new Request(`${origin}/app/link/success`),
    params: {},
    context: {},
  })).rejects.toMatchObject({ status: 302 });
});
