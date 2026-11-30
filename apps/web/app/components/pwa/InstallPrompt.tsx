import { useState, useEffect } from "react";
import { Download, X } from "lucide-react";
import { Button } from "~/components/ui/Button";
import { useBrand } from "~/lib/brand";

interface BeforeInstallPromptEvent extends Event {
  prompt(): Promise<void>;
  userChoice: Promise<{ outcome: "accepted" | "dismissed" }>;
}

export function InstallPrompt() {
  const brand = useBrand();
  const [mounted, setMounted] = useState(false);
  const [deferredPrompt, setDeferredPrompt] =
    useState<BeforeInstallPromptEvent | null>(null);
  const [showBanner, setShowBanner] = useState(false);

  // Prevent hydration mismatch - only render on client
  useEffect(() => {
    setMounted(true);
  }, []);

  useEffect(() => {
    if (!mounted) return;

    if (localStorage.getItem("pwa-install-dismissed")) return;

    const handler = (e: Event) => {
      e.preventDefault();
      if (localStorage.getItem("pwa-install-dismissed")) return;
      setDeferredPrompt(e as BeforeInstallPromptEvent);
      setShowBanner(true);
    };

    window.addEventListener("beforeinstallprompt", handler);
    return () => window.removeEventListener("beforeinstallprompt", handler);
  }, [mounted]);

  const handleInstall = async () => {
    if (!deferredPrompt) return;
    deferredPrompt.prompt();
    await deferredPrompt.userChoice;
    setShowBanner(false);
    setDeferredPrompt(null);
  };

  const handleDismiss = () => {
    setShowBanner(false);
    localStorage.setItem("pwa-install-dismissed", Date.now().toString());
  };

  // Don't render on server or if banner shouldn't show
  if (!mounted || !showBanner) return null;

  return (
    <div className="fixed bottom-[calc(1rem+env(safe-area-inset-bottom,0px))] left-[calc(1rem+env(safe-area-inset-left,0px))] right-[calc(1rem+env(safe-area-inset-right,0px))] z-50 mx-auto flex max-w-lg flex-wrap items-center gap-x-4 gap-y-2 rounded-xl border border-border-subtle bg-background-secondary px-4 py-3">
      <div className="flex min-w-0 flex-auto items-center gap-3">
        <Download aria-hidden="true" className="h-5 w-5 shrink-0 text-accent-primary" />
        <span className="text-sm text-foreground-primary">
          Install {brand.name} for quick access
        </span>
      </div>
      <div className="ml-auto flex items-center gap-2">
        <Button size="sm" onClick={handleInstall}>
          Install
        </Button>
        <Button variant="ghost" size="sm" onClick={handleDismiss} aria-label="Dismiss">
          <X aria-hidden="true" className="h-5 w-5" />
        </Button>
      </div>
    </div>
  );
}
