export const alertRuleIds = ["plex_health", "transcodes", "job_failures", "concurrency"] as const;
export type AlertRuleId = typeof alertRuleIds[number];
export type JobOutcome = "succeeded" | "failed";

export interface AlertPreferences {
  enabled: boolean;
  threshold: number;
  cooldownMinutes: number;
}

export const alertLimits = { maxThreshold: 100, maxCooldownMinutes: 1440 };
export const defaultAlerts: Record<AlertRuleId, AlertPreferences> = {
  plex_health: { enabled: true, threshold: 3, cooldownMinutes: 15 },
  transcodes: { enabled: true, threshold: 3, cooldownMinutes: 15 },
  job_failures: { enabled: true, threshold: 3, cooldownMinutes: 15 },
  concurrency: { enabled: true, threshold: 6, cooldownMinutes: 15 },
};

export function isAlertRuleId(value: unknown): value is AlertRuleId {
  return alertRuleIds.some((id) => id === value);
}
