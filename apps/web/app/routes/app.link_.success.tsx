import type { LoaderFunctionArgs, MetaFunction } from "@remix-run/node";
import { json, redirect } from "@remix-run/node";
import { Link, useLoaderData } from "@remix-run/react";
import { CheckCircle2 } from "lucide-react";
import { Container } from "~/components/layout";
import { buttonStyles } from "~/components/ui/Button";
import { getPlexToken } from "~/lib/auth/session.server";
import { devicePlatformLabel } from "~/lib/native/contract";
import { getLinkReceipt } from "~/lib/native/link.server";

export const meta: MetaFunction = () => [{ title: "Device Linked | Watchtower" }];

export async function loader({ request }: LoaderFunctionArgs) {
  const token = await getPlexToken(request);
  const device = token ? await getLinkReceipt(request, token) : null;
  if (!device) throw redirect("/app/link");
  return json(device, { headers: { "Cache-Control": "private, no-store" } });
}

export default function DeviceLinkedPage() {
  const { deviceName, platform, model } = useLoaderData<typeof loader>();
  return (
    <Container size="wide" className="pb-16 pt-10 sm:pt-16 lg:pt-20">
      <div className="mx-auto max-w-[30rem] rounded-xl border border-border-subtle bg-background-secondary p-5 text-center sm:p-6">
        <div className="mx-auto flex h-16 w-16 items-center justify-center rounded-full bg-emerald-500/15 text-emerald-400 ring-1 ring-emerald-500/40">
          <CheckCircle2 aria-hidden="true" className="h-9 w-9" />
        </div>
        <h1 className="mt-4 text-2xl font-bold tracking-tight text-foreground-primary">Device Linked</h1>
        <div className="mt-3 rounded-lg border border-border-subtle bg-background-elevated/70 px-4 py-3">
          <p className="break-words font-semibold text-foreground-primary">{deviceName}</p>
          <p className="mt-0.5 break-words text-sm text-foreground-muted">
            {[devicePlatformLabel(platform), model].filter(Boolean).join(" · ")}
          </p>
        </div>
        <p className="mt-3 text-sm text-foreground-secondary">Return to your device to finish signing in.</p>
        <div className="mt-6 flex flex-col gap-3">
          <Link to="/app" className={buttonStyles({ variant: "primary", className: "w-full" })}>Go Home</Link>
          <Link to="/app/link" className={buttonStyles({ variant: "secondary", className: "w-full" })}>
            Link Another Device
          </Link>
        </div>
      </div>
    </Container>
  );
}
