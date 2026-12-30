import Constants from "expo-constants";

export type DeliveryMode = "development" | "offline-demo" | "connected-beta";
export function deliveryModeFromExtra(extra: unknown): DeliveryMode {
  const value = extra && typeof extra === "object" ? (extra as Record<string, unknown>).tchAppMode : undefined;
  return value === "development" || value === "connected-beta" ? value : "offline-demo";
}
export function getDeliveryMode(): DeliveryMode { return deliveryModeFromExtra(Constants.expoConfig?.extra); }
