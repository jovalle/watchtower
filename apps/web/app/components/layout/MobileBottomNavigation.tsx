import { Link, useLocation } from "@remix-run/react";
import { primaryNavigation } from "./navigation";

export function MobileBottomNavigation({ discoveryDisabled = false }: { discoveryDisabled?: boolean }) {
  const { pathname } = useLocation();
  return (
    <nav aria-label="Mobile Navigation"
      className="fixed inset-x-0 bottom-0 z-40 border-t border-border-subtle bg-background-primary/95 pb-[env(safe-area-inset-bottom,0px)] pl-safe pr-safe backdrop-blur-sm lg:hidden">
      <div className="flex">
        {primaryNavigation(pathname, discoveryDisabled).map(({ label, to, icon: Icon, current }) => (
          <Link key={to} to={to} aria-current={current ? "page" : undefined}
            className={`flex min-h-14 min-w-0 flex-1 flex-col items-center justify-center gap-0.5 px-0.5 text-xs focus-visible:outline focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent-primary ${
              current ? "font-semibold text-accent-primary" : "text-foreground-secondary hover:text-foreground-primary"
            }`}>
            <Icon aria-hidden="true" className="h-5 w-5" />
            {label}
          </Link>
        ))}
      </div>
    </nav>
  );
}
