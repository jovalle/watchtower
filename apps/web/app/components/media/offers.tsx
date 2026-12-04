import { useId } from "react";
import { useFetcher, useSearchParams } from "@remix-run/react";
import { Button } from "~/components/ui";
import type { loader } from "~/routes/api.tmdb.offers";

const kinds = [
  ["flatrate", "Subscription"],
  ["free", "Free"],
  ["ads", "With Ads"],
  ["rent", "Rent"],
  ["buy", "Buy"],
] as const;

const regions = new Intl.DisplayNames(["en"], { type: "region", fallback: "code" });

export function WhereToWatch({ type, tmdbId }: { type: "movie" | "show"; tmdbId: number }) {
  const offers = useFetcher<typeof loader>();
  const [params] = useSearchParams();
  const countries = useId();
  const countryCode = params.get("region") ?? "US";
  const loading = offers.state !== "idle";
  const availability = offers.data?.availability;
  const country = offers.data && regions.of(offers.data.region);

  return (
    <details className="rounded-lg border border-border-subtle bg-background-elevated px-4">
      <summary className="min-h-11 cursor-pointer py-3 text-base font-semibold">Where to Watch</summary>
      <div className="space-y-4 pb-4">
        <offers.Form method="get" action="/api/tmdb/offers" className="flex flex-wrap items-end gap-3">
          <input type="hidden" name="type" value={type} />
          <input type="hidden" name="id" value={tmdbId} />
          <label className="flex flex-col gap-1 text-sm">
            Country Code
            <input name="region" defaultValue={/^[A-Z]{2}$/.test(countryCode) ? countryCode : "US"} maxLength={2} required pattern="[A-Za-z]{2}" list={countries}
              className="min-h-11 w-28 rounded-md border border-border-subtle bg-background-primary px-3 text-foreground-primary focus-visible:ring-2 focus-visible:ring-accent-primary" />
          </label>
          <datalist id={countries}>
            {["US", "CA", "GB", "AU", "DE", "FR", "IN", "JP", "MX"].map((region) =>
              <option key={region} value={region}>{regions.of(region)}</option>,
            )}
          </datalist>
          <Button type="submit" variant="secondary" disabled={loading}>Check Availability</Button>
        </offers.Form>
        <div aria-live="polite" aria-busy={loading} className="space-y-3">
          {loading ? <p className="text-sm text-foreground-secondary">Checking availability…</p>
            : offers.data && (!availability ? (
              <p className="text-sm text-foreground-secondary">Streaming availability is temporarily unavailable.</p>
            ) : availability.providers.length === 0 ? (
              <p className="text-sm text-foreground-secondary">No streaming offers were found for {country}.</p>
            ) : (
              <>
                <h3 className="font-semibold">Available in {country}</h3>
                {kinds.map(([offer, heading]) => {
                  const providers = availability.providers.filter((provider) => provider.offer === offer);
                  return providers.length > 0 && (
                    <section key={offer} className="space-y-2">
                      <h4 className="text-sm font-semibold text-foreground-secondary">{heading}</h4>
                      <ul className="flex flex-wrap gap-x-4 gap-y-2">
                        {providers.map(({ id, name, logoUrl }) => (
                          <li key={id} className="flex min-w-0 items-center gap-2 text-sm">
                            {logoUrl && <img src={logoUrl} alt="" className="h-7 w-7 rounded object-contain" loading="lazy" />}
                            <span className="break-words">{name}</span>
                          </li>
                        ))}
                      </ul>
                    </section>
                  );
                })}
              </>
            ))}
          {!loading && availability && (
            <p className="text-sm text-foreground-secondary">
              Streaming data provided by JustWatch.
              {availability.link && <> <a href={availability.link} className="inline-flex min-h-11 items-center text-accent-primary underline">View Regional Offers</a></>}
            </p>
          )}
        </div>
      </div>
    </details>
  );
}
