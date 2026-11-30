import { useBrand } from "~/lib/brand";

// Stylesheet background, not <img> or inline style: hover-zoom extensions only read those.
export function Logo({ className = "h-7" }: { className?: string }) {
  const brand = useBrand();
  const bgClass = brand.isOfficialRelease
    ? "bg-[url('/logo.png')]"
    : "bg-[url('/logo-starred.png')]";
  return (
    <span
      role="img"
      aria-label={brand.name}
      className={`block ${brand.logoAspectClass} ${bgClass} bg-contain bg-center bg-no-repeat ${className}`}
    />
  );
}
