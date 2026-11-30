import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router-dom";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ProfileSection } from "~/components/settings/ProfileSection";
import type { UserProfileSettings } from "~/lib/profile";

vi.mock("@remix-run/react", async () => await import("react-router-dom"));

beforeEach(() => {
  vi.stubGlobal("fetch", vi.fn());
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function renderProfileSection(
  initial: UserProfileSettings = { nickname: null, avatarId: null },
  plexDisplayName = "PlexJay",
  plexThumb = "https://plex.tv/users/1/avatar"
) {
  const router = createMemoryRouter([
    {
      path: "/",
      element: (
        <ProfileSection
          initial={initial}
          plexDisplayName={plexDisplayName}
          plexThumb={plexThumb}
        />
      ),
    },
  ]);
  return render(<RouterProvider router={router} />);
}

describe("ProfileSection", () => {
  it("previews nickname and avatar live without auto-submitting, then saves on submit", async () => {
    const fetchMock = vi.mocked(fetch).mockResolvedValue(
      new Response(
        JSON.stringify({
          settings: { profile: { nickname: "Raymond", avatarId: "batman" } },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      )
    );

    renderProfileSection();

    // Initially selects Plex profile
    const plexRadio = screen.getByRole("radio", { name: "Plex Profile" });
    expect(plexRadio).toBeChecked();
    expect(screen.getByText("Using your Plex profile")).toBeInTheDocument();

    // Type a nickname and choose Batman avatar
    const input = screen.getByLabelText("Set a Nickname");
    fireEvent.change(input, { target: { value: "Raymond" } });

    const batmanRadio = screen.getByRole("radio", { name: "Batman" });
    fireEvent.click(batmanRadio);
    expect(batmanRadio).toBeChecked();

    // Live preview updates without auto-submitting
    expect(fetchMock).not.toHaveBeenCalled();
    expect(screen.getByText("Raymond")).toBeInTheDocument();
    expect(screen.getByText("Custom nickname · Batman")).toBeInTheDocument();

    // Submit saves to /api/settings
    fireEvent.click(screen.getByRole("button", { name: "Save Profile" }));

    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/settings",
      expect.objectContaining({
        method: "PUT",
        body: JSON.stringify({
          profile: { nickname: "Raymond", avatarId: "batman" },
        }),
      })
    );
    expect(await screen.findByRole("status")).toHaveTextContent("Profile saved");
  });

  it("allows selecting Plex-derived avatar or resetting both overrides to Plex", async () => {
    const fetchMock = vi.mocked(fetch).mockResolvedValue(
      new Response(
        JSON.stringify({
          settings: { profile: { nickname: null, avatarId: null } },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      )
    );

    renderProfileSection({ nickname: "Raymond", avatarId: "mfdoom" });

    expect(screen.getByRole("radio", { name: "MF DOOM" })).toBeChecked();

    // Selecting Plex Profile tile switches preview avatar back to Plex
    fireEvent.click(screen.getByRole("radio", { name: "Plex Profile" }));
    expect(screen.getByRole("radio", { name: "Plex Profile" })).toBeChecked();
    expect(
      screen.getByText("Custom nickname · Plex profile picture")
    ).toBeInTheDocument();

    // Clicking Reset to Plex Profile persists null overrides
    fireEvent.click(
      screen.getByRole("button", { name: "Reset to Plex Profile" })
    );

    await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/settings",
      expect.objectContaining({
        method: "PUT",
        body: JSON.stringify({
          profile: { nickname: null, avatarId: null },
        }),
      })
    );
    expect(await screen.findByRole("status")).toHaveTextContent(
      "Reset to Plex profile"
    );
    expect(screen.getByLabelText("Set a Nickname")).toHaveValue("");
    expect(screen.getByText("Using your Plex profile")).toBeInTheDocument();
  });

  it("validates overly long nicknames on blur/submit and routes focus to the field", async () => {
    const fetchMock = vi.mocked(fetch);
    renderProfileSection();

    const input = screen.getByLabelText("Set a Nickname");
    fireEvent.change(input, { target: { value: "A".repeat(45) } });
    fireEvent.click(screen.getByRole("button", { name: "Save Profile" }));

    expect(fetchMock).not.toHaveBeenCalled();
    expect(input).toHaveAttribute("aria-invalid", "true");
    expect(input).toHaveFocus();
    expect(screen.getByRole("alert")).toHaveTextContent("40 characters or fewer");

    // Fixing the value clears the error immediately on input
    fireEvent.change(input, { target: { value: "Ace" } });
    expect(input).toHaveAttribute("aria-invalid", "false");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("keeps user edits intact and displays a retryable alert when saving fails", async () => {
    vi.mocked(fetch).mockResolvedValue(
      new Response(JSON.stringify({ error: "Disk full" }), {
        status: 500,
        headers: { "Content-Type": "application/json" },
      })
    );

    renderProfileSection();

    const input = screen.getByLabelText("Set a Nickname");
    fireEvent.change(input, { target: { value: "NightOwl" } });
    fireEvent.click(screen.getByRole("radio", { name: "Daft Punk (Gold)" }));
    fireEvent.click(screen.getByRole("button", { name: "Save Profile" }));

    expect(await screen.findByRole("alert")).toHaveTextContent("Disk full");
    expect(input).toHaveValue("NightOwl");
    expect(screen.getByRole("radio", { name: "Daft Punk (Gold)" })).toBeChecked();
  });
});
