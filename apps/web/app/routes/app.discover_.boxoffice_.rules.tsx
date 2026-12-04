import { json, type HeadersFunction, type LoaderFunctionArgs } from "@remix-run/node";
import { Link, useLoaderData, useRevalidator } from "@remix-run/react";
import { Container, PageHeader } from "~/components/layout";
import { Button, buttonStyles } from "~/components/ui";
import { formatWeekendGross } from "~/lib/boxoffice/format";
import { previewBoxOfficeRule } from "~/lib/boxoffice/rules.server";
import { operationsPrivateHeaders as privateHeaders, requireOperationsOwner } from "~/lib/operations/owner.server";

export const headers: HeadersFunction = () => privateHeaders;
export const meta = () => [{ title: "Preview Automatic Adds | Watchtower" }];

export async function loader({ request }: LoaderFunctionArgs) {
  const config = await requireOperationsOwner(request);
  return json(await previewBoxOfficeRule(config), { headers: privateHeaders });
}

const labels = {
  eligible: "Would Queue",
  rank: "Outside Rank Cutoff",
  gross: "Below Minimum Gross",
  unverified: "Movie Identity Unverified",
  in_library: "Already in Plex",
  plex_unverified: "Plex Match Needs Review",
  duplicate: "Duplicate Chart Entry",
  already_requested: "Existing Request or Job",
  already_added: "Previously Added by Rule",
};

const dates = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeZone: "UTC" });
const timestamps = new Intl.DateTimeFormat("en-US", { dateStyle: "medium", timeStyle: "short", timeZone: "UTC" });

export default function BoxOfficeRulePreview() {
  const { rule, chart, rows, message } = useLoaderData<typeof loader>();
  const preview = useRevalidator();
  const eligible = rows.filter(({ status }) => status === "eligible").length;
  return (
    <Container size="wide" className="pb-16 pt-8">
      <PageHeader title="Preview Automatic Adds" description="See what the rule would queue from the current weekend chart."
        actions={<>
          <Button variant="secondary" disabled={preview.state !== "idle"} onClick={() => preview.revalidate()}>Refresh Preview</Button>
          <Link to="/app/discover/boxoffice" className={buttonStyles({ variant: "ghost" })}>Weekend Box Office</Link>
        </>}
      />
      {preview.state !== "idle" && <p role="status" className="sr-only">Refreshing Preview</p>}
      {rule && (
        <dl className="mb-6 grid gap-4 rounded-lg border border-border-subtle bg-background-elevated p-4 sm:grid-cols-2 lg:grid-cols-4">
          <div><dt className="text-sm text-foreground-secondary">Rule Status</dt><dd>{rule.enabled ? "Enabled" : "Disabled"}</dd></div>
          <div><dt className="text-sm text-foreground-secondary">Market and Currency</dt><dd>{rule.market} · {rule.currency}</dd></div>
          <div><dt className="text-sm text-foreground-secondary">Rank Cutoff</dt><dd>Top {rule.maxRank}</dd></div>
          <div><dt className="text-sm text-foreground-secondary">Minimum Gross</dt><dd>{formatWeekendGross(rule.minimumGrossMinor, rule.currency)}</dd></div>
          <div><dt className="text-sm text-foreground-secondary">Movie Quality</dt><dd>{rule.is4k ? "4K" : "Standard"}</dd></div>
          <div className="break-all"><dt className="text-sm text-foreground-secondary">Quality Profile</dt><dd>{rule.profileId} · Revision {rule.profileRevision}{rule.profileLocalRevision !== undefined && ` · Local Revision ${rule.profileLocalRevision}`}</dd></div>
          <div className="break-all"><dt className="text-sm text-foreground-secondary">Destination</dt><dd>{rule.rootId}</dd></div>
        </dl>
      )}
      {chart && <p className="mb-4 break-words text-foreground-secondary">
        {dates.formatRange(new Date(chart.start), new Date(chart.end))} · {chart.source} · Published {timestamps.format(new Date(chart.publishedAt))} UTC
      </p>}
      {message && <p role="status">{message}</p>}
      {chart && !message && (
        <>
          <h2 className="mb-3 text-xl font-semibold">{eligible === 1 ? "1 Movie Would Queue" : `${eligible} Movies Would Queue`}</h2>
          <ol className="divide-y divide-border-subtle rounded-lg border border-border-subtle bg-background-elevated">
            {rows.map(({ rank, title, grossMinor, status }) => (
              <li key={rank} className="grid min-w-0 gap-1 p-4 sm:grid-cols-[minmax(0,1fr)_minmax(7rem,auto)_minmax(13rem,auto)] sm:gap-4">
                <span className="min-w-0 break-words font-medium">{rank}. {title}</span>
                <span className="text-foreground-secondary">{formatWeekendGross(grossMinor, chart.currency)}</span>
                <span className={status === "eligible" ? "font-semibold text-foreground-primary" : "text-foreground-secondary"}>{labels[status]}</span>
              </li>
            ))}
          </ol>
        </>
      )}
    </Container>
  );
}
