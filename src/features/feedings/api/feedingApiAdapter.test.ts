import { emptyFeedingForm } from "../feedingDraft";
import { FEEDING_NOTES_MAX_LENGTH } from "./feedingApiContract";
import { FeedingContractError, decodeFeedingCreation, decodeFeedingHistory, prepareFeedingSubmission, toValidationOnlyBody } from "./feedingApiAdapter";

const CHILD = "11111111-1111-4111-8111-111111111111";
const AUTHOR = "22222222-2222-4222-8222-222222222222";
const OTHER = "33333333-3333-4333-8333-333333333333";
const KEY = "44444444-4444-4444-8444-444444444444";
const EVENT = "55555555-5555-4555-8555-555555555555";
const draft = () => ({ ...emptyFeedingForm(), dateLocal: "2026-01-15", timeLocal: "09:30", deliveredVolumeMl: "90.10",
  programmedVolumeMl: "120", includePumpRate: true, pumpRateMlPerHour: "60", caregiverNotes: "Fictional adapter test only" });
const context = () => ({ childId: CHILD, caregiverId: AUTHOR, idempotencyKey: KEY, occurredAt: "2026-01-15T09:30:00-05:00", timeZone: "America/New_York" });
const prepared = () => prepareFeedingSubmission(draft(), context());
const record = () => ({ ...prepared().body, id: EVENT, childId: CHILD, recordedBy: { caregiverId: AUTHOR, displayName: "Fictional caregiver" },
  createdAt: "2026-01-15T15:00:00.000Z", revision: 1 });

test("preserves decimal precision and keeps programmed and delivered quantities independent", () => {
  const result = prepareFeedingSubmission({ ...draft(), deliveredVolumeMl: "9007199254740993.000000000000000001", programmedVolumeMl: "120.00",
    pumpRateMlPerHour: "0.00000000000000000001" }, context());
  expect(result.body).toMatchObject({ deliveredVolumeMl: "9007199254740993.000000000000000001", programmedVolumeMl: "120.00", pumpRateMlPerHour: "0.00000000000000000001" });
  expect(result.body).not.toHaveProperty("doseMl");
});

test("zero delivery remains a recorded value without deriving completion or clinical outcomes", () => {
  const result = prepareFeedingSubmission({ ...draft(), deliveredVolumeMl: "0.00", programmedVolumeMl: "", includePumpRate: false }, context());
  expect(result.body).toEqual({ occurredAt: "2026-01-15T14:30:00.000Z", timeZone: "America/New_York", deliveredVolumeMl: "0.00",
    programmedVolumeMl: null, pumpRateMlPerHour: null, caregiverNotes: draft().caregiverNotes });
  expect(Object.keys(result.body).sort()).toEqual(["caregiverNotes", "deliveredVolumeMl", "occurredAt", "programmedVolumeMl", "pumpRateMlPerHour", "timeZone"].sort());
});

test.each(["0", "0.000", "-1", "NaN", "1e2"])("a supplied rate must be positive plain decimal text: %s", value => {
  expect(() => prepareFeedingSubmission({ ...draft(), pumpRateMlPerHour: value }, context())).toThrow(FeedingContractError);
});

test("an omitted pump field never reuses hidden text or substitutes zero", () => {
  expect(prepareFeedingSubmission({ ...draft(), includePumpRate: false, pumpRateMlPerHour: "stale invalid input" }, context()).body.pumpRateMlPerHour).toBeNull();
});

test.each(["-1", "Infinity", "1,5", "1".repeat(129)])("rejects unrepresentable delivered text without rounding: %s", value => {
  expect(() => prepareFeedingSubmission({ ...draft(), deliveredVolumeMl: value }, context())).toThrow(FeedingContractError);
});

test("a numeric quantity cannot enter the precise string boundary", () => {
  expect(() => prepareFeedingSubmission({ ...draft(), deliveredVolumeMl: 0.1 as unknown as string }, context())).toThrow("decimal text");
  expect(prepareFeedingSubmission({ ...draft(), programmedVolumeMl: "0" }, context()).body.programmedVolumeMl).toBe("0");
});

test("optional notes default to empty and length is checked without truncating", () => {
  expect(prepareFeedingSubmission({ ...draft(), caregiverNotes: undefined }, context()).body.caregiverNotes).toBe("");
  expect(prepareFeedingSubmission({ ...draft(), caregiverNotes: null }, context()).body.caregiverNotes).toBe("");
  expect(prepareFeedingSubmission({ ...draft(), caregiverNotes: "x".repeat(FEEDING_NOTES_MAX_LENGTH) }, context()).body.caregiverNotes).toHaveLength(2000);
  expect(() => prepareFeedingSubmission({ ...draft(), caregiverNotes: "😀".repeat(1001) }, context())).toThrow("2000 UTF-16");
});

test("matches local date in the selected timezone across a UTC date boundary", () => {
  const result = prepareFeedingSubmission({ ...draft(), timeLocal: "16:15" }, { ...context(), occurredAt: "2026-01-16T00:15:00Z", timeZone: "America/Los_Angeles" });
  expect(result.body.occurredAt).toBe("2026-01-16T00:15:00.000Z");
  expect(() => prepareFeedingSubmission(draft(), { ...context(), occurredAt: "2026-01-16T00:15:00Z" })).toThrow("timezone mismatch");
});

test.each(["2026-01-15T09:30:00", "2026-02-30T09:30:00Z", "2026-01-15T09:30:00-00:00"])("rejects unresolved/invalid occurrence timestamps: %s", occurredAt => {
  expect(() => prepareFeedingSubmission(draft(), { ...context(), occurredAt })).toThrow(FeedingContractError);
});

test("rejects nonexistent DST local time and does not select a fall-back offset silently", () => {
  expect(() => prepareFeedingSubmission({ ...draft(), dateLocal: "2026-03-08", timeLocal: "02:30" },
    { ...context(), occurredAt: "2026-03-08T02:30:00-05:00" })).toThrow("DST gaps");
  const local = { ...draft(), dateLocal: "2026-11-01", timeLocal: "01:30" };
  const early = prepareFeedingSubmission(local, { ...context(), occurredAt: "2026-11-01T01:30:00-04:00" });
  const late = prepareFeedingSubmission(local, { ...context(), occurredAt: "2026-11-01T01:30:00-05:00" });
  expect(early.body.occurredAt).toBe("2026-11-01T05:30:00.000Z");
  expect(late.body.occurredAt).toBe("2026-11-01T06:30:00.000Z");
});

test.each(["childId", "caregiverId", "idempotencyKey"] as const)("rejects placeholder context: %s", field => {
  expect(() => prepareFeedingSubmission(draft(), { ...context(), [field]: "fictional-practice-child" })).toThrow("UUID");
});

test("preparation snapshots retry data and does not generate new submission identity", () => {
  const values = draft(), result = prepareFeedingSubmission(values, context());
  values.deliveredVolumeMl = "999"; values.caregiverNotes = "changed later";
  expect(result.body.deliveredVolumeMl).toBe("90.10");
  expect(result.body.caregiverNotes).toBe("Fictional adapter test only");
  expect(result.idempotencyKey).toBe(KEY);
  expect(Object.isFrozen(result)).toBe(true); expect(Object.isFrozen(result.body)).toBe(true);
});

test("validation-only mapping uses programmed dose, never the delivered quantity", () => {
  const input = { programmedVolumeMl: "120", deliveredVolumeMl: "90", pumpRateMlPerHour: "60", caregiverNotes: " fictional " };
  expect(toValidationOnlyBody(input)).toEqual({ doseMl: "120", rateMlPerHour: "60", notes: "fictional" });
  expect(() => toValidationOnlyBody({ ...input, programmedVolumeMl: undefined as unknown as string })).toThrow("no delivered-volume fallback");
  expect(toValidationOnlyBody({ programmedVolumeMl: "invalid", pumpRateMlPerHour: "0" })).toEqual({ doseMl: "invalid", rateMlPerHour: "0", notes: "" });
});

test("201 decoding accepts server decimal normalization and checks the submitted record", () => {
  const result = decodeFeedingCreation(201, { ...record(), deliveredVolumeMl: "90.100", programmedVolumeMl: "120.0" }, prepared());
  expect(result.id).toBe(EVENT); expect(result.recordedBy.caregiverId).toBe(AUTHOR);
  expect(() => decodeFeedingCreation(201, { ...record(), deliveredVolumeMl: "91" }, prepared())).toThrow("does not match");
});

test("a validation boolean or 200 response cannot acknowledge a feeding save", () => {
  expect(() => decodeFeedingCreation(200, true, prepared())).toThrow("201");
  expect(() => decodeFeedingCreation(201, true, prepared())).toThrow("not a record");
});

test("creation rejects cross-child and different-session author responses", () => {
  expect(() => decodeFeedingCreation(201, { ...record(), childId: OTHER }, prepared())).toThrow("different child");
  expect(() => decodeFeedingCreation(201, { ...record(), recordedBy: { caregiverId: OTHER, displayName: "Fictional other" } }, prepared())).toThrow("session context");
});

test("zero acknowledged volume does not expose an unagreed completion flag", () => {
  const submission = prepareFeedingSubmission({ ...draft(), deliveredVolumeMl: "0" }, context());
  const result = decodeFeedingCreation(201, { ...record(), deliveredVolumeMl: "0", completed: true }, submission);
  expect(result.deliveredVolumeMl).toBe("0"); expect(result).not.toHaveProperty("completed");
});

test("history retains distinct authors for one child and supports an empty page", () => {
  const result = decodeFeedingHistory(200, { items: [record(), { ...record(), id: KEY, recordedBy: { caregiverId: OTHER, displayName: "Fictional other caregiver" } }], nextCursor: "opaque-test-cursor" }, CHILD);
  expect(result.items.map(item => item.recordedBy.caregiverId)).toEqual([AUTHOR, OTHER]);
  expect(decodeFeedingHistory(200, { items: [], nextCursor: null }, CHILD)).toEqual({ items: [], nextCursor: null });
});

test("history fails closed for wrong child, duplicates and incomplete pagination envelopes", () => {
  expect(() => decodeFeedingHistory(200, { items: [{ ...record(), childId: OTHER }], nextCursor: null }, CHILD)).toThrow("different child");
  expect(() => decodeFeedingHistory(200, { items: [record(), record()], nextCursor: null }, CHILD)).toThrow("duplicate");
  expect(() => decodeFeedingHistory(200, { items: [] }, CHILD)).toThrow("cursor");
  expect(() => decodeFeedingHistory(503, { items: [], nextCursor: null }, CHILD)).toThrow("200");
});

test("adapter preparation and decoding never make network requests", () => {
  const network = jest.spyOn(globalThis, "fetch");
  try { const submission = prepared(); decodeFeedingCreation(201, record(), submission); toValidationOnlyBody({ programmedVolumeMl: "120", pumpRateMlPerHour: "60" }); expect(network).not.toHaveBeenCalled(); }
  finally { network.mockRestore(); }
});
