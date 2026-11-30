import { Link, useNavigation, useSearchParams } from "@remix-run/react";
import type { ReactNode } from "react";
import { Container, PageHeader } from "~/components/layout";
import { buttonStyles } from "~/components/ui/Button";

export const inputClass =
  "min-h-11 min-w-0 rounded-md border border-border-emphasis bg-background-elevated px-4 py-2 text-sm text-foreground-primary focus:border-accent-primary focus:outline-none focus:ring-1 focus:ring-accent-primary disabled:opacity-50";
export const controlClass = buttonStyles({ variant: "secondary", size: "sm" });
export const actionClass = buttonStyles({ size: "sm" });

export function SeerrError({ error }: { error: string }) {
  return (
    <div
      role="alert"
      className="my-6 rounded-lg border border-border-emphasis p-5"
    >
      <p className="break-words">{error}</p>
      <div className="mt-4 flex flex-wrap gap-3">
        <Link reloadDocument to="" className={controlClass}>
          Try Again
        </Link>
        <Link to="/app/settings" className={controlClass}>
          Settings
        </Link>
      </div>
    </div>
  );
}

export function SeerrPage({
  title,
  description,
  actions,
  children,
}: {
  title: string;
  description?: string;
  actions?: ReactNode;
  children: ReactNode;
}) {
  const navigation = useNavigation();
  return (
    <Container size="wide" className="pb-16 pt-8">
      <div aria-busy={navigation.state !== "idle"} className="max-w-5xl">
        <PageHeader title={title} description={description} actions={actions} />
        {children}
      </div>
    </Container>
  );
}

export function ListFilter({
  value,
  options,
  label = "Filter by Status",
  counts,
}: {
  value: string;
  options: readonly string[];
  label?: string;
  counts?: Record<string, number>;
}) {
  const [params] = useSearchParams();
  return (
    <nav aria-label={label} className="mb-6 flex flex-wrap gap-x-5 border-b border-border-subtle">
      {options.map((option) => {
        const query = new URLSearchParams(params);
        query.delete("page");
        if (option === "all") query.delete("filter");
        else query.set("filter", option);
        const active = value === option;
        return (
          <Link
            key={option}
            to={{ search: query.toString() }}
            preventScrollReset
            aria-current={active ? "page" : undefined}
            className={`inline-flex min-h-11 items-center gap-2 border-b-2 px-1 text-sm font-medium focus-visible:outline focus-visible:outline-2 focus-visible:outline-accent-primary ${active ? "border-accent-primary text-accent-primary" : "border-transparent text-foreground-secondary hover:text-foreground-primary"}`}
          >
            {option[0].toUpperCase() + option.slice(1)}
            {counts?.[option] !== undefined && (
              <span className="rounded-full bg-background-elevated px-2 text-xs leading-5 tabular-nums">{counts[option]}</span>
            )}
          </Link>
        );
      })}
    </nav>
  );
}

export function Pagination({ page, pages }: { page: number; pages: number }) {
  const [params] = useSearchParams();
  const href = (next: number) => {
    const query = new URLSearchParams(params);
    query.set("page", String(next));
    return `?${query}`;
  };
  if (pages < 2 && page === 1) return null;
  return (
    <nav aria-label="Pagination" className="mt-8 flex flex-wrap items-center gap-4">
      {page > 1 && (
        <Link to={href(page - 1)} className={controlClass}>
          Previous
        </Link>
      )}
      <span className="text-sm text-foreground-secondary">
        Page {page}
        {pages > 0 ? ` of ${pages}` : ""}
      </span>
      {page < pages && (
        <Link to={href(page + 1)} className={controlClass}>
          Next
        </Link>
      )}
    </nav>
  );
}
