/**
 * Header component with Netflix-style navigation.
 *
 * Fixed position header with scroll-based background transition,
 * navigation links, and user menu integration.
 */

import { useState, useEffect, useCallback, useRef } from "react";
import { NavLink, Link, useNavigate, useFetcher, useLocation } from "@remix-run/react";
import { Bell, Menu, Search } from "lucide-react";
import { UserMenu } from "~/components/UserMenu";
import { StreamingDashboard } from "~/components/StreamingDashboard";
import { Logo } from "~/components/ui";
import { useBrand } from "~/lib/brand";
import { Container } from "./Container";
import { MobileMenu } from "./MobileMenu";
import type { PlexUser } from "~/lib/auth/plex.server";

interface HeaderProps {
  user: PlexUser;
  discoveryDisabled?: boolean;
}

interface NavItem {
  label: string;
  to: string;
}

const navItems: NavItem[] = [
  { label: "Watch", to: "/app/watch" },
  { label: "Discover", to: "/app/discover" },
  { label: "My Stuff", to: "/app/stuff" },
];

/**
 * Navigation link with active state styling.
 */
function NavLinkItem({ item }: { item: NavItem }) {
  const { pathname } = useLocation();
  return (
    <NavLink
      to={item.to}
      end={item.to === "/app"}
      className={({ isActive }) => {
        const active = isActive || (item.to === "/app/stuff" && pathname.startsWith("/app/lists/"));
        return `relative flex min-h-11 min-w-11 items-center text-sm transition-colors duration-200 ${
          active
            ? "font-semibold text-foreground-primary"
            : "font-medium text-foreground-secondary hover:text-foreground-primary"
        }`;
      }}
    >
      {({ isActive }) => {
        const active = isActive || (item.to === "/app/stuff" && pathname.startsWith("/app/lists/"));
        return (
          <>
            {item.label}
            {active && (
              <span
                aria-hidden="true"
                className="absolute inset-x-0 bottom-1.5 h-0.5 rounded-full bg-accent-primary"
              />
            )}
          </>
        );
      }}
    </NavLink>
  );
}

export function Header({ user, discoveryDisabled = false }: HeaderProps) {
  const brand = useBrand();
  const { pathname } = useLocation();
  const items = discoveryDisabled ? navItems.filter((item) => item.to !== "/app/discover") : navItems;
  const [isScrolled, setIsScrolled] = useState(false);
  const [isMobileMenuOpen, setIsMobileMenuOpen] = useState(false);
  const [activityOpen, setActivityOpen] = useState(false);
  const menuButton = useRef<HTMLButtonElement>(null);
  const changeActivity = useCallback((open: boolean) => {
    setActivityOpen(open);
    if (open) setIsMobileMenuOpen(false);
    else if (!window.matchMedia("(min-width: 768px)").matches) menuButton.current?.focus();
  }, []);
  const closeOverlays = useCallback(() => {
    setIsMobileMenuOpen(false);
    setActivityOpen(false);
  }, []);
  useEffect(() => { closeOverlays(); }, [pathname, closeOverlays]);
  useEffect(() => {
    const breakpoint = window.matchMedia("(min-width: 768px)");
    breakpoint.addEventListener("change", closeOverlays);
    return () => breakpoint.removeEventListener("change", closeOverlays);
  }, [closeOverlays]);
  const inbox = useFetcher<{ unread: number }>();
  const loadInbox = inbox.load;
  useEffect(() => {
    const poll = () => { if (document.visibilityState === "visible") loadInbox("/api/notifications"); };
    poll();
    const timer = setInterval(poll, 60000);
    document.addEventListener("visibilitychange", poll);
    return () => { clearInterval(timer); document.removeEventListener("visibilitychange", poll); };
  }, [loadInbox]);

  // Throttled scroll handler
  const handleScroll = useCallback(() => {
    const scrolled = window.scrollY > 10;
    setIsScrolled(scrolled);
  }, []);

  useEffect(() => {
    // Check initial scroll position
    handleScroll();

    // Throttle scroll events for performance
    let ticking = false;
    const onScroll = () => {
      if (!ticking) {
        window.requestAnimationFrame(() => {
          handleScroll();
          ticking = false;
        });
        ticking = true;
      }
    };

    window.addEventListener("scroll", onScroll, { passive: true });
    return () => window.removeEventListener("scroll", onScroll);
  }, [handleScroll]);

  const toggleMobileMenu = () => setIsMobileMenuOpen((prev) => !prev);
  const closeMobileMenu = () => setIsMobileMenuOpen(false);

  const navigate = useNavigate();
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.defaultPrevented || e.repeat || e.isComposing) return;
      const chord = (e.metaKey || e.ctrlKey) && e.key.toLowerCase() === "k";
      const slash = e.key === "/" && !e.metaKey && !e.ctrlKey && !e.altKey;
      if (!chord && !slash) return;
      if (slash) {
        const target = e.target instanceof Element ? e.target : document.activeElement;
        if (
          target?.closest('input, textarea, select, [role="textbox"], [contenteditable]:not([contenteditable="false"])') ||
          document.querySelector('dialog[open], [role="dialog"][aria-modal="true"]:not([hidden]), [data-player-page]:not([hidden])')
        ) return;
      }

      if (pathname === "/app/search" || pathname === "/app/search/") {
        const search = document.querySelector<HTMLInputElement>('main input[type="search"][data-route-focus]');
        if (!search) return;
        e.preventDefault();
        closeOverlays();
        search.focus({ preventScroll: true });
        return;
      }

      e.preventDefault();
      closeOverlays();
      navigate("/app/search");
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [navigate, closeOverlays, pathname]);

  return (
    <>
      <header
        className={`fixed left-0 right-[var(--page-scrollbar-gap,0px)] top-0 z-50 h-[var(--app-header-offset)] pt-safe transition-colors duration-300 ${
          isScrolled
            ? "bg-background-primary/95 backdrop-blur-sm"
            : "bg-gradient-to-b from-black/80 to-transparent"
        }`}
      >
        <Container size="wide">
          <div className="flex h-[var(--app-header-height)] items-center justify-between gap-4">
            {/* Left section: Logo + Navigation */}
            <div className="flex shrink-0 items-center gap-8">
              {/* Logo */}
              <Link to="/app" aria-label={`${brand.name} Home`} className="flex h-11 shrink-0 items-center">
                <Logo />
              </Link>

              {/* Desktop Navigation */}
              <nav className="hidden items-center gap-6 md:flex">
                {items.map((item) => (
                  <NavLinkItem key={item.to} item={item} />
                ))}
              </nav>
            </div>

            {/* Right section: Actions + User Menu */}
            <div className="flex shrink-0 items-center gap-2 md:gap-4">
              <Link to="/app/notifications" aria-label={`Notifications${inbox.data?.unread ? `, ${inbox.data.unread} unread` : ""}`} className="relative hidden h-11 w-11 shrink-0 items-center justify-center rounded-md text-foreground-secondary transition-colors hover:bg-background-elevated hover:text-foreground-primary md:flex">
                <Bell className="h-5 w-5" />
                {!!inbox.data?.unread && <span className="absolute right-0.5 top-0.5 rounded-full bg-accent-primary px-1.5 text-xs font-semibold text-accent-foreground">{inbox.data.unread}</span>}
              </Link>
              <Link
                to="/app/search"
                className="flex min-h-11 min-w-11 items-center justify-center gap-2 rounded-md p-2 text-foreground-secondary transition-colors hover:bg-background-elevated hover:text-foreground-primary md:px-3"
                aria-label="Search"
                aria-keyshortcuts="/"
                title="Search"
              >
                <Search aria-hidden="true" className="h-5 w-5" />
                <span className="hidden text-sm md:inline">Search</span>
                <kbd aria-hidden="true" className="hidden rounded border border-border-subtle bg-background-elevated px-1.5 text-xs md:inline">/</kbd>
              </Link>

              {/* Streaming Dashboard */}
              <StreamingDashboard isOpen={activityOpen} onOpenChange={changeActivity} triggerClassName="hidden md:inline-flex" />

              <div className="hidden md:block">
                <UserMenu user={user} />
              </div>

              {/* Mobile hamburger menu */}
              <button
                type="button"
                ref={menuButton}
                onClick={toggleMobileMenu}
                className="relative flex min-h-11 min-w-11 items-center justify-center rounded-md p-2 text-foreground-secondary transition-colors hover:bg-background-elevated hover:text-foreground-primary md:hidden"
                aria-label="Open Menu"
                aria-expanded={isMobileMenuOpen}
              >
                <Menu className="h-6 w-6" />
                {!!inbox.data?.unread && (
                  <span
                    aria-hidden="true"
                    className="absolute right-1.5 top-1.5 h-2.5 w-2.5 rounded-full bg-accent-primary ring-2 ring-background-primary"
                  />
                )}
              </button>
            </div>
          </div>
        </Container>
      </header>

      {/* Mobile Menu */}
      <MobileMenu
        isOpen={isMobileMenuOpen}
        onClose={closeMobileMenu}
        onOpenActivity={() => changeActivity(true)}
        navItems={items}
        user={user}
        unreadCount={inbox.data?.unread ?? 0}
      />
    </>
  );
}
