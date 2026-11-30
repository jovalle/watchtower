import { act, cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { InstallPrompt } from "~/components/pwa/InstallPrompt";

beforeEach(() => {
  const values = new Map<string, string>();
  vi.stubGlobal("localStorage", {
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => values.set(key, value),
    clear: () => values.clear(),
  });
});

afterEach(() => {
  cleanup();
  localStorage.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

it("keeps the install notice dismissed on later visits", () => {
  const now = vi.spyOn(Date, "now").mockReturnValue(1_000_000_000);
  const { unmount } = render(<InstallPrompt />);
  fireEvent(window, new Event("beforeinstallprompt", { cancelable: true }));
  fireEvent.click(screen.getByRole("button", { name: "Dismiss" }));
  unmount();

  now.mockReturnValue(1_000_000_000 + 8 * 24 * 60 * 60 * 1000);
  render(<InstallPrompt />);
  fireEvent(window, new Event("beforeinstallprompt", { cancelable: true }));
  expect(screen.queryByRole("button", { name: "Install" })).toBeNull();
});

it("dismisses the install banner after a declined native install prompt", async () => {
  render(<InstallPrompt />);
  const event = Object.assign(new Event("beforeinstallprompt", { cancelable: true }), {
    prompt: vi.fn(async () => {}),
    userChoice: Promise.resolve({ outcome: "dismissed" }),
  });
  act(() => { window.dispatchEvent(event); });
  fireEvent.click(screen.getByRole("button", { name: "Install" }));
  await waitFor(() => expect(screen.queryByRole("button", { name: "Install" })).toBeNull());
  expect(event.prompt).toHaveBeenCalledOnce();
});
