/**
 * Watchtower profile customization section for /app/settings.
 * Lets users set a custom Watchtower nickname and/or illustrated profile picture
 * overriding their Plex-derived identity, or select/reset back to Plex anytime.
 */

import { useEffect, useId, useRef, useState } from "react";
import { useRevalidator } from "@remix-run/react";
import {
  AlertCircle,
  Check,
  CheckCircle,
  Loader2,
  RotateCcw,
  Save,
  User,
} from "lucide-react";
import { buttonStyles } from "~/components/ui/Button";
import { Typography, toast } from "~/components/ui";
import {
  AVATAR_PRESETS,
  MAX_NICKNAME_LENGTH,
  getAvatarPreset,
  normalizeNickname,
  resolveUserProfile,
  type UserProfileSettings,
} from "~/lib/profile";

interface ProfileSectionProps {
  initial: UserProfileSettings;
  plexDisplayName: string;
  plexThumb: string;
}

type SaveStatus = "idle" | "saving" | "resetting" | "success" | "error";

export function ProfileSection({
  initial,
  plexDisplayName,
  plexThumb,
}: ProfileSectionProps) {
  const revalidator = useRevalidator();
  const baseId = useId();
  const headingId = `${baseId}-heading`;
  const nicknameId = `${baseId}-nickname`;
  const nicknameHintId = `${baseId}-nickname-hint`;
  const nicknameErrorId = `${baseId}-nickname-error`;
  const nicknameInputRef = useRef<HTMLInputElement>(null);

  const [savedProfile, setSavedProfile] = useState<UserProfileSettings>(initial);
  const [nickname, setNickname] = useState<string>(initial.nickname ?? "");
  const [avatarId, setAvatarId] = useState<string | null>(initial.avatarId);
  const [nicknameError, setNicknameError] = useState<string>("");
  const [saveStatus, setSaveStatus] = useState<SaveStatus>("idle");
  const [statusMessage, setStatusMessage] = useState<string>("");

  // Sync local state if loader data refreshes externally
  useEffect(() => {
    setSavedProfile(initial);
    setNickname(initial.nickname ?? "");
    setAvatarId(initial.avatarId);
  }, [initial]);

  useEffect(() => {
    if (saveStatus === "success") {
      const timer = setTimeout(() => {
        setSaveStatus("idle");
        setStatusMessage("");
      }, 3000);
      return () => clearTimeout(timer);
    }
  }, [saveStatus]);

  const trimmedNickname = nickname.trim();
  const normalizedDraftNickname = trimmedNickname || null;
  const nicknameLength = [...nickname].length;

  const hasChanges =
    normalizedDraftNickname !== (savedProfile.nickname ?? null) ||
    avatarId !== (savedProfile.avatarId ?? null);

  const hasSavedOverrides =
    Boolean(savedProfile.nickname) || Boolean(savedProfile.avatarId);
  const hasDraftOverrides =
    Boolean(normalizedDraftNickname) || Boolean(avatarId);

  const preview = resolveUserProfile(
    { title: plexDisplayName, thumb: plexThumb },
    { nickname: normalizedDraftNickname, avatarId }
  );

  const selectedPreset = getAvatarPreset(avatarId);
  const selectedAvatarLabel = selectedPreset?.label ?? "Plex Profile";

  const sourceSummary = (() => {
    if (preview.isCustomNickname && preview.isCustomAvatar) {
      return `Custom nickname · ${selectedAvatarLabel}`;
    }
    if (preview.isCustomNickname) {
      return "Custom nickname · Plex profile picture";
    }
    if (preview.isCustomAvatar) {
      return `Plex name · ${selectedAvatarLabel}`;
    }
    return "Using your Plex profile";
  })();

  const isBusy = saveStatus === "saving" || saveStatus === "resetting";

  const validateNicknameField = (raw: string): string => {
    const result = normalizeNickname(raw);
    return result.ok ? "" : result.error;
  };

  const persistProfile = async (
    nextProfile: UserProfileSettings,
    mode: "save" | "reset"
  ) => {
    setSaveStatus(mode === "reset" ? "resetting" : "saving");
    setStatusMessage("");

    try {
      const response = await fetch("/api/settings", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ profile: nextProfile }),
      });
      const data = (await response.json().catch(() => ({}))) as {
        error?: string;
        settings?: { profile?: UserProfileSettings };
      };
      if (!response.ok) {
        throw new Error(data.error || "Failed to update profile");
      }

      const persisted = data.settings?.profile ?? nextProfile;
      setSavedProfile(persisted);
      setNickname(persisted.nickname ?? "");
      setAvatarId(persisted.avatarId ?? null);
      setNicknameError("");
      setSaveStatus("success");
      const message =
        mode === "reset" ? "Reset to Plex profile" : "Profile saved";
      setStatusMessage(message);
      toast(message);
      revalidator.revalidate();
    } catch (err) {
      setSaveStatus("error");
      setStatusMessage(
        err instanceof Error ? err.message : "Failed to update profile"
      );
    }
  };

  const handleSubmit = async (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const error = validateNicknameField(nickname);
    if (error) {
      setNicknameError(error);
      nicknameInputRef.current?.focus();
      return;
    }
    setNicknameError("");
    await persistProfile(
      { nickname: normalizedDraftNickname, avatarId },
      "save"
    );
  };

  const handleResetToPlex = async () => {
    setNicknameError("");
    if (hasSavedOverrides) {
      await persistProfile({ nickname: null, avatarId: null }, "reset");
    } else {
      setNickname("");
      setAvatarId(null);
      setSaveStatus("idle");
      setStatusMessage("");
    }
  };

  const describedBy = nicknameError
    ? `${nicknameHintId} ${nicknameErrorId}`
    : nicknameHintId;

  return (
    <section
      id="profile"
      className="scroll-mt-24 rounded-lg border border-border-subtle bg-background-elevated p-6"
    >
      <div className="mb-6">
        <Typography variant="subtitle" as="h2" id={headingId} className="mb-2">
          Profile
        </Typography>
        <Typography variant="body" className="text-foreground-secondary">
          Customize your Watchtower nickname and profile picture. These override
          your Plex profile across Watchtower, and you can select or reset to
          your Plex profile anytime.
        </Typography>
      </div>

      <form
        onSubmit={handleSubmit}
        aria-labelledby={headingId}
        noValidate
        className="grid grid-cols-1 gap-4 md:grid-cols-[minmax(0,17.5rem)_minmax(0,1fr)]"
      >
        {/* Left column: Nickname input + Live Preview card */}
        <div className="flex min-w-0 flex-col gap-4">
          {/* Set a Nickname card */}
          <div className="rounded-lg border border-border-subtle bg-background-secondary p-4">
            <div className="mb-1.5 flex items-baseline justify-between gap-2">
              <label
                htmlFor={nicknameId}
                className="text-sm font-semibold text-foreground-primary"
              >
                Set a Nickname
              </label>
              <span
                className={`text-xs tabular-nums ${
                  nicknameLength > MAX_NICKNAME_LENGTH
                    ? "text-red-400"
                    : "text-foreground-muted"
                }`}
              >
                {nicknameLength}/{MAX_NICKNAME_LENGTH}
              </span>
            </div>

            <p id={nicknameHintId} className="mb-2.5 break-words text-xs text-foreground-muted">
              Leave blank to use your Plex name ({plexDisplayName}).
            </p>

            <input
              ref={nicknameInputRef}
              id={nicknameId}
              name="nickname"
              type="text"
              value={nickname}
              autoComplete="nickname"
              enterKeyHint="done"
              placeholder={plexDisplayName}
              aria-describedby={describedBy}
              aria-invalid={nicknameError ? "true" : "false"}
              onChange={(e) => {
                const next = e.target.value;
                setNickname(next);
                if (nicknameError) {
                  setNicknameError(validateNicknameField(next));
                }
                if (saveStatus === "error") {
                  setSaveStatus("idle");
                  setStatusMessage("");
                }
              }}
              onBlur={() => {
                setNicknameError(validateNicknameField(nickname));
              }}
              className={`min-h-12 min-w-0 w-full rounded-md border bg-background-elevated px-3.5 py-2.5 text-base text-foreground-primary placeholder:text-foreground-muted focus:outline-none focus:ring-1 ${
                nicknameError
                  ? "border-red-400 focus:border-red-400 focus:ring-red-400"
                  : "border-border-emphasis focus:border-accent-primary focus:ring-accent-primary"
              }`}
            />

            {nicknameError && (
              <p
                id={nicknameErrorId}
                role="alert"
                className="mt-2 flex items-start gap-1.5 text-xs text-red-400"
              >
                <AlertCircle className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                <span>{nicknameError}</span>
              </p>
            )}

            {trimmedNickname.length > 0 && (
              <button
                type="button"
                onClick={() => {
                  setNickname("");
                  setNicknameError("");
                  nicknameInputRef.current?.focus();
                }}
                className="mt-2.5 inline-flex min-h-11 items-center text-xs font-medium text-foreground-secondary underline-offset-4 transition-colors hover:text-foreground-primary hover:underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-accent-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background-secondary"
              >
                Use Plex Name
              </button>
            )}
          </div>

          {/* Live Preview & Actions card */}
          <div className="flex flex-1 flex-col justify-between gap-4 rounded-lg border border-border-subtle bg-background-secondary p-4">
            <div>
              <p className="mb-3 text-sm font-semibold text-foreground-primary">
                Profile Preview
              </p>
              <div className="flex min-w-0 items-center gap-3.5">
                {preview.thumb ? (
                  <img
                    src={preview.thumb}
                    alt=""
                    className="h-14 w-14 shrink-0 rounded-full object-cover ring-2 ring-accent-primary/40"
                  />
                ) : (
                  <div className="flex h-14 w-14 shrink-0 items-center justify-center rounded-full bg-background-elevated ring-2 ring-border-emphasis">
                    <User className="h-6 w-6 text-foreground-secondary" aria-hidden="true" />
                  </div>
                )}
                <div className="min-w-0 flex-1">
                  <p
                    title={preview.displayName}
                    className="truncate text-base font-semibold text-foreground-primary"
                  >
                    {preview.displayName}
                  </p>
                  <p className="truncate text-xs text-foreground-muted">
                    {sourceSummary}
                  </p>
                </div>
              </div>
            </div>

            <div className="space-y-2.5 pt-2">
              <button
                type="submit"
                disabled={isBusy || (!hasChanges && !nicknameError)}
                className={buttonStyles({
                  variant: "primary",
                  size: "sm",
                  className: "w-full gap-2",
                })}
              >
                {saveStatus === "saving" ? (
                  <>
                    <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
                    Saving...
                  </>
                ) : (
                  <>
                    <Save className="h-4 w-4" aria-hidden="true" />
                    Save Profile
                  </>
                )}
              </button>

              {(hasSavedOverrides || hasDraftOverrides) && (
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={handleResetToPlex}
                  className={buttonStyles({
                    variant: "secondary",
                    size: "sm",
                    className: "w-full gap-2",
                  })}
                >
                  {saveStatus === "resetting" ? (
                    <>
                      <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
                      Resetting...
                    </>
                  ) : (
                    <>
                      <RotateCcw className="h-4 w-4" aria-hidden="true" />
                      Reset to Plex Profile
                    </>
                  )}
                </button>
              )}

              {saveStatus === "success" && statusMessage && (
                <div
                  role="status"
                  className="flex items-center gap-2 text-xs text-green-500"
                >
                  <CheckCircle className="h-4 w-4 shrink-0" aria-hidden="true" />
                  <span>{statusMessage}</span>
                </div>
              )}

              {saveStatus === "error" && statusMessage && (
                <div
                  role="alert"
                  className="flex min-w-0 items-center gap-2 break-words text-xs text-red-400"
                >
                  <AlertCircle className="h-4 w-4 shrink-0" aria-hidden="true" />
                  <span className="min-w-0 break-words">{statusMessage}</span>
                </div>
              )}
            </div>
          </div>
        </div>

        {/* Right column: Choose a Profile Picture grid */}
        <div className="min-w-0 rounded-lg border border-border-subtle bg-background-secondary p-4">
          <fieldset className="m-0 min-w-0 border-0 p-0">
            <legend className="mb-3 block w-full border-b border-border-subtle pb-2.5 text-sm font-semibold text-foreground-primary">
              Choose a Profile Picture
            </legend>

            <div className="grid grid-cols-4 gap-2.5 sm:gap-3">
              {/* First tile: Plex-derived avatar option */}
              {(() => {
                const optionId = `${baseId}-avatar-plex`;
                const isSelected = avatarId === null;
                return (
                  <div className="relative">
                    <input
                      id={optionId}
                      type="radio"
                      name="avatarId"
                      value=""
                      checked={isSelected}
                      onChange={() => {
                        setAvatarId(null);
                        if (saveStatus === "error") {
                          setSaveStatus("idle");
                          setStatusMessage("");
                        }
                      }}
                      className="peer sr-only"
                    />
                    <label
                      htmlFor={optionId}
                      title="Plex Profile"
                      className={`group relative flex aspect-square min-h-12 min-w-12 w-full cursor-pointer items-center justify-center rounded-full bg-background-elevated transition-transform duration-150 hover:scale-105 peer-focus-visible:outline peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-accent-primary ${
                        isSelected
                          ? "ring-2 ring-accent-primary ring-offset-2 ring-offset-background-secondary"
                          : "ring-1 ring-border-emphasis hover:ring-foreground-secondary"
                      }`}
                    >
                      <span className="sr-only">Plex Profile</span>
                      {plexThumb ? (
                        <img
                          src={plexThumb}
                          alt=""
                          className="h-full w-full rounded-full object-cover"
                        />
                      ) : (
                        <User
                          className="h-6 w-6 text-foreground-secondary"
                          aria-hidden="true"
                        />
                      )}
                      <span
                        aria-hidden="true"
                        className="pointer-events-none absolute -bottom-1 left-1/2 -translate-x-1/2 rounded-full bg-background-primary px-1.5 py-0.5 text-[10px] font-semibold leading-none text-foreground-primary ring-1 ring-border-emphasis"
                      >
                        Plex
                      </span>
                      {isSelected && (
                        <span
                          aria-hidden="true"
                          className="pointer-events-none absolute -right-0.5 -top-0.5 flex h-5 w-5 items-center justify-center rounded-full bg-accent-primary text-accent-foreground shadow"
                        >
                          <Check className="h-3 w-3 stroke-[3]" />
                        </span>
                      )}
                    </label>
                  </div>
                );
              })()}

              {/* 19 Watchtower preset illustrated avatars */}
              {AVATAR_PRESETS.map((preset) => {
                const optionId = `${baseId}-avatar-${preset.id}`;
                const isSelected = avatarId === preset.id;
                return (
                  <div key={preset.id} className="relative">
                    <input
                      id={optionId}
                      type="radio"
                      name="avatarId"
                      value={preset.id}
                      checked={isSelected}
                      onChange={() => {
                        setAvatarId(preset.id);
                        if (saveStatus === "error") {
                          setSaveStatus("idle");
                          setStatusMessage("");
                        }
                      }}
                      className="peer sr-only"
                    />
                    <label
                      htmlFor={optionId}
                      title={preset.label}
                      className={`group relative flex aspect-square min-h-12 min-w-12 w-full cursor-pointer items-center justify-center rounded-full bg-background-elevated transition-transform duration-150 hover:scale-105 peer-focus-visible:outline peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-accent-primary ${
                        isSelected
                          ? "ring-2 ring-accent-primary ring-offset-2 ring-offset-background-secondary"
                          : "ring-1 ring-border-subtle hover:ring-foreground-secondary"
                      }`}
                    >
                      <span className="sr-only">{preset.label}</span>
                      <img
                        src={preset.src}
                        alt=""
                        loading="lazy"
                        className="h-full w-full rounded-full object-cover"
                      />
                      {isSelected && (
                        <span
                          aria-hidden="true"
                          className="pointer-events-none absolute -right-0.5 -top-0.5 flex h-5 w-5 items-center justify-center rounded-full bg-accent-primary text-accent-foreground shadow"
                        >
                          <Check className="h-3 w-3 stroke-[3]" />
                        </span>
                      )}
                    </label>
                  </div>
                );
              })}
            </div>

            <p className="mt-3 text-xs text-foreground-muted">
              Selected: <span className="text-foreground-secondary">{selectedAvatarLabel}</span>
            </p>
          </fieldset>
        </div>
      </form>
    </section>
  );
}
