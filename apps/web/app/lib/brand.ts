import { createContext, useContext } from "react";

export interface BrandConfig {
  isOfficialRelease: boolean;
  name: string;
  shortMark: string;
  logoPath: string;
  logoAspectClass: string;
  faviconPath: string;
  iconPath: string;
}

export function getBrandConfig(isOfficialRelease: boolean): BrandConfig {
  if (isOfficialRelease) {
    return {
      isOfficialRelease: true,
      name: "Watchtower",
      shortMark: "W",
      logoPath: "/logo.png",
      logoAspectClass: "aspect-[376/86]",
      faviconPath: "/favicon-32x32.png",
      iconPath: "/icon-192.png",
    };
  }
  return {
    isOfficialRelease: false,
    name: "Watchtower*",
    shortMark: "W*",
    logoPath: "/logo-starred.png",
    logoAspectClass: "aspect-[410/86]",
    faviconPath: "/favicon-starred-32.png",
    iconPath: "/icon-starred-192.png",
  };
}

const BrandContext = createContext<BrandConfig>(getBrandConfig(false));

export const BrandProvider = BrandContext.Provider;

export function useBrand(): BrandConfig {
  return useContext(BrandContext);
}
