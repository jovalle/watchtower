export const creditsChoices = {
  creditsCountdownSeconds: [5, 10, 15, 20, 30],
  creditsFallbackSeconds: [0, 15, 30, 45, 60],
};

export interface CreditsPreferences {
  creditsCountdownSeconds?: number;
  creditsFallbackSeconds?: number;
}

export function isCreditsPreference(key: string): key is keyof CreditsPreferences {
  return Object.hasOwn(creditsChoices, key);
}
