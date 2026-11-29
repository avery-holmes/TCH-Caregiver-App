/**
 * PROVISIONAL: names, timestamp representation, identity placement and units
 * must be agreed with Avery's Java learning track before HTTP integration.
 */
export type ProvisionalFeedingRequest = {
  childId: string;
  occurredAtLocal: string; // YYYY-MM-DDTHH:mm, deliberately not a UTC instant
  timeZone: string; // IANA zone; ambiguous/nonexistent DST times remain unresolved
  deliveredVolumeMl: number;
  pumpRateMlPerHour: number | null;
  programmedVolumeMl: number | null;
  caregiverNotes: string;
};

/** Proposed server response; no server response is fetched or fabricated by this UI. */
export type ProvisionalFeedingResponse = ProvisionalFeedingRequest & {
  id: string;
  recordedBy: { caregiverId: string; displayName: string };
  createdAt: string;
  revision: number;
};

/** Distinct from offline CareEvent and from an acknowledged server record. */
export type FictionalFeedingRecord = {
  previewId: string;
  source: "fictional-example" | "fictional-entry";
  caregiverLabel: string;
  request: ProvisionalFeedingRequest;
};