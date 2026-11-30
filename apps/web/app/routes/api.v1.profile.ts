import type { ActionFunctionArgs, LoaderFunctionArgs } from "@remix-run/node";
import { AVATAR_PRESETS, normalizeAvatarId } from "~/lib/profile";
import { getUserProfile, setUserSettings } from "~/lib/settings/storage.server";
import { NativeError, nativeJson, readJsonObject, requireMethod, withNativeErrors } from "~/lib/native/http.server";
import { recheckPrincipal, requireNativePrincipal, type NativePrincipal } from "~/lib/native/principal.server";
import { resolveProfileThumbUrl } from "~/lib/native/resources.server";

async function avatarSettings(principal: NativePrincipal, avatarId: string | null) {
  const profile = principal.profile;
  const plexProfile = profile.thumbUrl?.startsWith("/avatars/") ? { ...profile, thumbUrl: undefined } : profile;
  const plexThumbUrl = await resolveProfileThumbUrl(plexProfile, principal.plexToken) ?? null;
  return { avatarId, plexThumbUrl, presets: AVATAR_PRESETS };
}

export async function loader({ request }: LoaderFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "GET");
    const principal = await requireNativePrincipal(request);
    const { avatarId } = await getUserProfile(Number(principal.userId));
    const result = await avatarSettings(principal, avatarId);
    await recheckPrincipal(principal);
    return nativeJson(result, requestId);
  });
}

export async function action({ request }: ActionFunctionArgs) {
  return withNativeErrors(request, async (requestId) => {
    requireMethod(request, "PATCH");
    const principal = await requireNativePrincipal(request);
    const body = await readJsonObject(request);
    if (Object.keys(body).length !== 1 || !Object.hasOwn(body, "avatarId")) {
      throw new NativeError(400, "invalid_request", "An avatar selection is required.");
    }
    const avatar = normalizeAvatarId(body.avatarId);
    if (!avatar.ok) throw new NativeError(400, "invalid_request", avatar.error);
    const userId = Number(principal.userId);
    const result = await avatarSettings(principal, avatar.value);
    await recheckPrincipal(principal);
    await setUserSettings(userId, { profile: { avatarId: avatar.value } });
    return nativeJson(result, requestId);
  });
}
