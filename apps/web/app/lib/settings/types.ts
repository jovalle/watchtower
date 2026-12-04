/**
 * User settings types for per-user configuration storage.
 */

import type { UserProfileSettings } from "~/lib/profile";
import type { CreditsPreferences } from "./credits";

export type { UserProfileSettings };

export interface UserPreferences extends CreditsPreferences {
  autoSkipIntro: boolean;
  autoPlayNextEpisode: boolean;
  showContinueWatching: boolean;
  showRecentlyAdded: boolean;
  showTrending: boolean;
  showCollections: boolean;
  /** Hides everything sourced from outside the library: TMDB trending, search results, and recommendations. */
  discoveryDisabled: boolean;
}

export interface UserSettings {
  version: 1;
  traktUsername: string | null;
  imdbWatchlistIds: string[]; // Format: ur12345678 or ls12345678
  preferences: UserPreferences;
  profile: UserProfileSettings;
  updatedAt: number; // Unix timestamp
}

/**
 * Validation status for a single source.
 */
export type ValidationStatus = "valid" | "invalid";

export interface TraktValidationCache {
  username: string;
  status: ValidationStatus;
  itemCount?: number;
  message?: string;
  validatedAt: number; // Unix timestamp
}

export interface IMDBValidationCache {
  listId: string;
  status: ValidationStatus;
  itemCount?: number;
  message?: string;
  validatedAt: number; // Unix timestamp
}

export interface ValidationCache {
  trakt: TraktValidationCache | null;
  imdb: IMDBValidationCache[];
}
