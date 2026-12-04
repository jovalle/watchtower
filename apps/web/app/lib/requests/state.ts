export type State = "pending" | "approved" | "declined" | "cancelled" | "failed" | "available";
export type ReviewAction = "approve" | "decline" | "cancel" | "retry";

export const requestLabels: Record<State, string> = {
  pending: "Awaiting approval",
  approved: "Approved",
  declined: "Declined",
  cancelled: "Cancelled",
  failed: "Failed",
  available: "Available",
};
