import { devicePlatformLabel } from "~/lib/native/contract";
import type { ActionFunctionArgs, LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json } from "@remix-run/node";
import { Form, Link, useActionData, useLoaderData, useNavigation } from "@remix-run/react";
import { CheckCircle2, Trash2 } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { Container } from "~/components/layout";
import { Button, buttonStyles } from "~/components/ui/Button";
import { checkServerAccessDetailed, getPlexUser } from "~/lib/auth/plex.server";
import { getPlexToken } from "~/lib/auth/session.server";
import { getServerConfig } from "~/lib/config/server-config.server";
import { listAccountDevices, revokeDeviceSession, toDeviceSummary } from "~/lib/native/device-store.server";
import { NativeError, requestClientIp } from "~/lib/native/http.server";
import { linkCsrfToken, requireLinkCsrf, sanitizeUserCode } from "~/lib/native/link.server";
import { approveAuthorization, denyAuthorization, lookupAuthorization } from "~/lib/native/pairing.server";
import { enforceRateLimit } from "~/lib/native/rate-limit.server";

export const meta: MetaFunction = () => [{ title: "Link a Device | Watchtower" }];

async function browserIdentity(request: Request) {
  const plexToken = await getPlexToken(request);
  if (!plexToken) throw new Response("Authentication required", { status: 401 });
  const user = await getPlexUser(plexToken);
  const config = getServerConfig();
  if (!user || !config) throw new Response("Authentication required", { status: 401 });
  return { plexToken, user, config };
}

export async function loader({ request }: LoaderFunctionArgs) {
  const { plexToken, user } = await browserIdentity(request);
  const devices = await listAccountDevices(String(user.id));
  return json({
    code: sanitizeUserCode(new URL(request.url).searchParams.get("code")),
    csrf: linkCsrfToken(plexToken),
    devices: devices.map((device) => toDeviceSummary(device, "")),
  });
}

export async function action({ request, context }: ActionFunctionArgs) {
  try {
    const { plexToken, user, config } = await browserIdentity(request);
    const form = await request.formData();
    requireLinkCsrf(request, form.get("csrf"), linkCsrfToken(plexToken));
    const intent = form.get("intent");
    if (intent === "revoke") {
      const id = String(form.get("deviceSessionId") ?? "");
      const devices = await listAccountDevices(String(user.id));
      if (!devices.some((device) => device.deviceSessionId === id)) {
        throw new NativeError(404, "not_found", "Device not found.");
      }
      await revokeDeviceSession(id);
      return json({ ok: true, message: "Device revoked.", authorization: null, linkedDevice: null });
    }
    const code = sanitizeUserCode(String(form.get("code") ?? ""));
    enforceRateLimit("pair-lookup-user", String(user.id), 10, 10 * 60 * 1000);
    enforceRateLimit("pair-lookup-ip", requestClientIp(request, context), 30, 10 * 60 * 1000);
    const authorization = lookupAuthorization(code);
    if (!authorization) {
      return json({ ok: false, message: "That code is invalid or has expired.", authorization: null, linkedDevice: null }, { status: 404 });
    }
    if (intent === "lookup") {
      return json({ ok: true, message: null, linkedDevice: null, authorization: {
        code,
        deviceName: authorization.input.deviceName,
        platform: authorization.input.platform,
        model: authorization.input.model,
        appVersion: authorization.input.appVersion,
        ageSeconds: Math.floor((Date.now() - authorization.createdAtMs) / 1000),
        origin: new URL(request.url).origin,
      } });
    }
    if (intent === "deny") {
      denyAuthorization(code);
      return json({ ok: true, message: "Link request denied.", authorization: null, linkedDevice: null });
    }
    if (intent !== "approve") throw new NativeError(400, "invalid_request", "Unknown action.");
    const access = await checkServerAccessDetailed(plexToken);
    if (access.status === "unavailable") {
      throw new NativeError(503, "upstream_unavailable", "Plex is temporarily unavailable. Try again.", true, 60);
    }
    if (access.status === "denied") {
      throw new NativeError(403, "forbidden", "You no longer have access to this Plex server.");
    }
    const approved = approveAuthorization(code, {
      name: authorization.input.deviceName,
      platform: authorization.input.platform,
      model: authorization.input.model,
      appVersion: authorization.input.appVersion,
      account: { userId: String(user.id), title: user.plexTitle ?? user.title },
      profile: {
        userId: String(user.id),
        title: user.title,
        restricted: false,
        owner: access.isOwner === true,
        protected: false,
        thumbUrl: user.thumb
          ? user.thumb.startsWith("/avatars/")
            ? user.thumb
            : `/api/v1/images?src=${encodeURIComponent(user.thumb)}&w=128&h=128`
          : null,
      },
      serverMachineId: config.machineIdentifier,
      serverName: access.serverName ?? config.serverName,
      accountPlexToken: plexToken,
      plexToken,
      serverToken: access.serverToken,
      isOwner: access.isOwner === true,
    });
    if (!approved) return json({ ok: false, message: "That code is invalid or has expired.", authorization: null, linkedDevice: null }, { status: 404 });
    return json({
      ok: true,
      message: "Device linked. You can return to the device.",
      authorization: null,
      linkedDevice: {
        deviceName: authorization.input.deviceName,
        platform: authorization.input.platform,
        model: authorization.input.model,
      },
    });
  } catch (error) {
    if (error instanceof NativeError) return json({ ok: false, message: error.message, authorization: null, linkedDevice: null }, { status: error.status });
    throw error;
  }
}

export default function LinkDevicePage() {
  const data = useLoaderData<typeof loader>();
  const actionData = useActionData<typeof action>();
  const authorization = actionData?.authorization;
  const confirming = Boolean(authorization);
  const [dismissedSuccess, setDismissedSuccess] = useState(false);
  const [lastConfirmedDevice, setLastConfirmedDevice] = useState<{
    deviceName: string;
    platform: Parameters<typeof devicePlatformLabel>[0];
    model?: string | null;
  } | null>(null);
  const [confirmRevokeId, setConfirmRevokeId] = useState<string | null>(null);
  const navigation = useNavigation();
  const busy = navigation.state !== "idle";
  const codeInput = useRef<HTMLInputElement>(null);
  const confirmationHeading = useRef<HTMLHeadingElement>(null);
  const successHeading = useRef<HTMLHeadingElement>(null);
  const wasConfirming = useRef(false);

  const isLinkedSuccess =
    !confirming &&
    !dismissedSuccess &&
    Boolean(
      actionData?.ok &&
        (actionData.linkedDevice ||
          actionData.message?.startsWith("Device linked"))
    );
  const linkedDevice = actionData?.linkedDevice ?? lastConfirmedDevice;

  useEffect(() => {
    setDismissedSuccess(false);
    setConfirmRevokeId(null);
  }, [actionData]);

  useEffect(() => {
    if (authorization) {
      setLastConfirmedDevice({
        deviceName: authorization.deviceName,
        platform: authorization.platform,
        model: authorization.model,
      });
    }
  }, [authorization]);

  useEffect(() => {
    if (confirming) {
      confirmationHeading.current?.focus();
    } else if (isLinkedSuccess) {
      successHeading.current?.focus();
    } else if (wasConfirming.current) {
      codeInput.current?.focus();
    }
    wasConfirming.current = confirming;
  }, [confirming, isLinkedSuccess]);

  const handleLinkAnother = () => {
    setDismissedSuccess(true);
    if (codeInput.current) {
      codeInput.current.value = "";
    }
    requestAnimationFrame(() => codeInput.current?.focus());
  };

  return (
    <Container size="wide" className="pb-16 pt-10 sm:pt-16 lg:pt-20">
      <div className="mx-auto max-w-[30rem]">
        <header className="mb-6 text-center">
          <h1 className="text-3xl font-bold tracking-tight text-foreground-primary sm:text-4xl">Link a Device</h1>
          <p className="mt-2 text-foreground-secondary">
            {isLinkedSuccess
              ? "Your device is connected and ready to stream."
              : confirming
                ? "Make sure the details below match your device."
                : "Enter the code shown on your device."}
          </p>
        </header>

        <div className="rounded-xl border border-border-subtle bg-background-secondary p-5 sm:p-6" aria-busy={busy}>
          <div hidden={confirming || isLinkedSuccess}>
            <Form method="post">
              <input type="hidden" name="csrf" value={data.csrf} />
              <input type="hidden" name="intent" value="lookup" />
              <label htmlFor="code" className="block text-sm font-medium text-foreground-primary">Device Link Code</label>
              <input
                ref={codeInput}
                id="code"
                name="code"
                defaultValue={data.code}
                placeholder="XXXX-XXXX"
                autoComplete="one-time-code"
                autoCapitalize="characters"
                spellCheck={false}
                maxLength={9}
                required
                aria-describedby={actionData?.ok === false ? "link-feedback" : undefined}
                className="mt-2 min-h-12 w-full rounded-md border border-border-emphasis bg-background-elevated px-4 py-3 font-mono text-lg uppercase tracking-wider text-foreground-primary placeholder:text-foreground-muted focus:border-accent-primary focus:outline-none focus:ring-1 focus:ring-accent-primary"
              />
              {actionData?.message && !isLinkedSuccess && !dismissedSuccess && (
                <p
                  id="link-feedback"
                  role={actionData.ok ? "status" : "alert"}
                  className={`mt-3 break-words text-sm ${actionData.ok ? "text-foreground-secondary" : "text-red-400"}`}
                >
                  {actionData.message}
                </p>
              )}
              <Button type="submit" disabled={busy} className="mt-4 w-full">Continue</Button>
            </Form>
          </div>

          {isLinkedSuccess && (
            <div className="animate-scaleIn py-2 text-center">
              <div className="mx-auto flex h-16 w-16 items-center justify-center rounded-full bg-emerald-500/15 text-emerald-400 ring-1 ring-emerald-500/40 shadow-[0_0_28px_rgba(16,185,129,0.28)]">
                <CheckCircle2 aria-hidden="true" className="h-9 w-9" />
              </div>
              <h2
                ref={successHeading}
                tabIndex={-1}
                className="mt-4 text-2xl font-bold tracking-tight text-foreground-primary"
              >
                Device Linked
              </h2>
              {linkedDevice && (
                <div className="mt-3 rounded-lg border border-border-subtle bg-background-elevated/70 px-4 py-3 text-center">
                  <p className="break-words text-base font-semibold text-foreground-primary">
                    {linkedDevice.deviceName}
                  </p>
                  <p className="mt-0.5 text-sm text-foreground-muted">
                    {[devicePlatformLabel(linkedDevice.platform), linkedDevice.model]
                      .filter(Boolean)
                      .join(" · ")}
                  </p>
                </div>
              )}
              <p role="status" className="mt-3 break-words text-sm text-foreground-secondary">
                {actionData?.message ?? "Device linked. You can return to the device."}
              </p>
              <div className="mt-6 flex flex-col gap-3">
                <Link
                  to="/app"
                  className={buttonStyles({ variant: "primary", size: "md", className: "w-full" })}
                >
                  Go Home
                </Link>
                <Button
                  type="button"
                  variant="secondary"
                  onClick={handleLinkAnother}
                  className="w-full"
                >
                  Link Another Device
                </Button>
              </div>
            </div>
          )}

          {authorization && (
            <>
              <h2 ref={confirmationHeading} tabIndex={-1} className="text-lg font-semibold text-foreground-primary">
                Confirm Your Device
              </h2>
              <p className="mt-2 break-words font-medium text-foreground-primary">{authorization.deviceName}</p>
              <dl className="mt-4 grid grid-cols-2 gap-x-4 gap-y-3 break-words text-sm text-foreground-muted [&>div]:min-w-0">
                <div><dt className="font-medium text-foreground-secondary">Platform</dt><dd>{devicePlatformLabel(authorization.platform)}</dd></div>
                <div><dt className="font-medium text-foreground-secondary">Model</dt><dd>{authorization.model ?? "Not reported"}</dd></div>
                <div><dt className="font-medium text-foreground-secondary">App Version</dt><dd>{authorization.appVersion ?? "Not reported"}</dd></div>
                <div><dt className="font-medium text-foreground-secondary">Requested</dt><dd>{authorization.ageSeconds} seconds ago</dd></div>
                <div className="col-span-2"><dt className="font-medium text-foreground-secondary">Watchtower Instance</dt><dd>{authorization.origin}</dd></div>
              </dl>
              <Form method="post" className="mt-5 flex flex-wrap gap-3">
                <input type="hidden" name="csrf" value={data.csrf} />
                <input type="hidden" name="code" value={authorization.code} />
                <Button type="submit" name="intent" value="approve" disabled={busy} className="flex-1">Link Device</Button>
                <Button type="submit" name="intent" value="deny" variant="secondary" disabled={busy}>Deny</Button>
              </Form>
            </>
          )}
        </div>
        <p role="status" className="sr-only">{busy && navigation.formData ? "Submitting…" : ""}</p>

        <section aria-labelledby="devices-heading" className="mt-8 border-t border-border-subtle pt-5">
          <h2 id="devices-heading" className="text-sm font-semibold text-foreground-secondary">Linked Devices</h2>
          {data.devices.length === 0 ? (
            <p className="mt-2 text-sm text-foreground-muted">No devices linked yet.</p>
          ) : (
            <ul className="mt-1 divide-y divide-border-subtle">
              {data.devices.map((device) => {
                const isConfirmingRevoke = confirmRevokeId === device.deviceSessionId;
                return (
                  <li key={device.deviceSessionId} className="flex flex-wrap items-start justify-between gap-3 py-3">
                    <div className="min-w-0 flex-1 break-words">
                      <p className="text-sm font-medium text-foreground-primary">{device.name}</p>
                      <p className="mt-1 text-sm text-foreground-muted">{[devicePlatformLabel(device.platform), device.model].filter(Boolean).join(" · ")}</p>
                      <p className="mt-1 flex flex-wrap gap-x-3 gap-y-0.5 text-xs text-foreground-muted">
                        <span>Linked {new Date(device.createdAtMs).toLocaleDateString()}</span>
                        <span>Last seen {device.lastSeenAtMs ? new Date(device.lastSeenAtMs).toLocaleString() : "never"}</span>
                        <span>Expires {new Date(device.expiresAtMs).toLocaleDateString()}</span>
                      </p>
                    </div>
                    {isConfirmingRevoke ? (
                      <div className="flex shrink-0 flex-wrap items-center gap-2">
                        <Button
                          type="button"
                          variant="secondary"
                          size="sm"
                          disabled={busy}
                          onClick={() => setConfirmRevokeId(null)}
                        >
                          Cancel
                        </Button>
                        <Form method="post">
                          <input type="hidden" name="csrf" value={data.csrf} />
                          <input type="hidden" name="intent" value="revoke" />
                          <input type="hidden" name="deviceSessionId" value={device.deviceSessionId} />
                          <Button
                            type="submit"
                            disabled={busy}
                            variant="ghost"
                            size="sm"
                            className="!bg-red-600 !text-white hover:!bg-red-700"
                          >
                            Confirm Revoke
                          </Button>
                        </Form>
                      </div>
                    ) : (
                      <Button
                        type="button"
                        disabled={busy}
                        onClick={() => setConfirmRevokeId(device.deviceSessionId)}
                        aria-label={`Revoke ${device.name}`}
                        title={`Revoke ${device.name}`}
                        variant="ghost"
                        size="sm"
                        className="shrink-0 !text-foreground-muted hover:!bg-red-500/10 hover:!text-red-400"
                      >
                        <Trash2 aria-hidden="true" className="h-4 w-4" />
                      </Button>
                    )}
                  </li>
                );
              })}
            </ul>
          )}
        </section>
      </div>
    </Container>
  );
}
