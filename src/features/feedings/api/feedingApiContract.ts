/** Agreed persistent wire contract. No transport or backend is implemented here. */
export const FEEDING_NOTES_MAX_LENGTH = 2000; // UTF-16 code units, matching Java String.length().
export const FEEDING_DECIMAL_MAX_LENGTH = 128; // Encoding bound, not a clinical quantity limit.
export const FEEDING_IDEMPOTENCY_HEADER = "Idempotency-Key";

export type PersistentFeedingBody = Readonly<{
  occurredAt: string; // Resolved instant, normalized to UTC ISO-8601 milliseconds.
  timeZone: string; // IANA zone for local-day presentation.
  deliveredVolumeMl: string;
  programmedVolumeMl: string | null;
  pumpRateMlPerHour: string | null;
  caregiverNotes: string;
}>;

/** Child/author are context, never client-supplied body authority. Reuse this snapshot for retries. */
export type PreparedFeedingSubmission = Readonly<{
  childId: string;
  expectedAuthorId: string;
  idempotencyKey: string;
  body: PersistentFeedingBody;
}>;

export type PersistentFeedingRecord = PersistentFeedingBody & Readonly<{
  id: string;
  childId: string;
  recordedBy: Readonly<{ caregiverId: string; displayName: string }>;
  createdAt: string;
  revision: number;
}>;

export type PersistentFeedingPage = Readonly<{
  items: readonly PersistentFeedingRecord[];
  nextCursor: string | null;
}>;

/** Avery's separate validation-only exercise: dose means PROGRAMMED dose. */
export type ValidationOnlyFeedingBody = Readonly<{ doseMl: string; rateMlPerHour: string; notes: string }>;
