import type { FeedingFormValues } from "../feedingDraft";
import {
  FEEDING_DECIMAL_MAX_LENGTH, FEEDING_NOTES_MAX_LENGTH,
  type PersistentFeedingBody, type PersistentFeedingPage, type PersistentFeedingRecord,
  type PreparedFeedingSubmission, type ValidationOnlyFeedingBody,
} from "./feedingApiContract";

/** Pure payload/response helpers. History transport is isolated in BetaApi and not called by screens. */
export class FeedingContractError extends Error {
  constructor(public readonly field: string, message: string) { super(message); this.name = "FeedingContractError"; }
}

type Draft = Omit<FeedingFormValues, "caregiverNotes"> & { caregiverNotes?: string | null };
type Context = { childId: string; caregiverId: string; idempotencyKey: string; occurredAt: string; timeZone: string };
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
function fail(field: string, message: string): never { throw new FeedingContractError(field, message); }
function uuid(value: unknown, field: string): string {
  if (typeof value !== "string" || !UUID.test(value)) fail(field, "A UUID is required; practice placeholders cannot be submitted.");
  return value.toLowerCase();
}
function decimal(value: unknown, field: string, positive = false): string {
  if (typeof value !== "string") fail(field, "Use decimal text to preserve precision.");
  const text = value.trim();
  if (text.length > FEEDING_DECIMAL_MAX_LENGTH || !/^\d+(?:\.\d+)?$/.test(text)) fail(field, "Enter decimal text without signs, grouping or exponent notation.");
  if (positive && !/[1-9]/.test(text)) fail(field, "A supplied pump rate must be positive; omit an unknown rate.");
  return text;
}
function notes(value: unknown): string {
  if (value == null) return "";
  if (typeof value !== "string") fail("caregiverNotes", "Notes must be text.");
  const text = value.trim();
  if (text.length > FEEDING_NOTES_MAX_LENGTH) fail("caregiverNotes", "Notes must be at most 2000 UTF-16 code units; nothing was truncated.");
  return text;
}
function validDate(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const [year, month, day] = value.split("-").map(Number);
  const date = new Date(0); date.setUTCFullYear(year, month - 1, day);
  return date.getUTCFullYear() === year && date.getUTCMonth() === month - 1 && date.getUTCDate() === day;
}
function instant(value: unknown, field: string): string {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,3})?(?:Z|[+-](?:0\d|1[0-7]):[0-5]\d|[+-]18:00)$/.test(value) ||
      value.endsWith("-00:00") || !validDate(value.slice(0, 10)) || Number(value.slice(11, 13)) > 23 || Number(value.slice(14, 16)) > 59 || Number(value.slice(17, 19)) > 59) {
    fail(field, "An explicit ISO-8601 offset/UTC timestamp with millisecond precision is required.");
  }
  const parsed = Date.parse(value);
  if (!Number.isFinite(parsed)) fail(field, "The timestamp is invalid.");
  return new Date(parsed).toISOString();
}
function zone(value: unknown): string {
  if (typeof value !== "string" || !(value === "UTC" || /^[A-Za-z_]+(?:\/[A-Za-z0-9_+\-]+)+$/.test(value))) fail("timeZone", "Use an IANA timezone.");
  try { new Intl.DateTimeFormat("en", { timeZone: value }).format(0); }
  catch { fail("timeZone", "The timezone is unavailable."); }
  return value;
}

export function prepareFeedingSubmission(draft: Draft, context: Context): PreparedFeedingSubmission {
  const occurredAt = instant(context.occurredAt, "occurredAt"), timeZone = zone(context.timeZone);
  const date = draft.dateLocal.trim(), time = draft.timeLocal.trim();
  if (!validDate(date) || !/^([01]\d|2[0-3]):[0-5]\d$/.test(time)) fail("occurredAt", "Enter a valid local date and 24-hour time.");
  const parts = new Intl.DateTimeFormat("en-CA", { timeZone, calendar: "iso8601", numberingSystem: "latn",
    year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hourCycle: "h23" }).formatToParts(new Date(occurredAt));
  const part = (type: string) => parts.find(item => item.type === type)!.value;
  if (`${part("year")}-${part("month")}-${part("day")}` !== date || `${part("hour")}:${part("minute")}` !== time) {
    fail("occurredAt", "Resolve the selected local time explicitly; timezone mismatch or DST gaps cannot be guessed.");
  }
  const body: PersistentFeedingBody = Object.freeze({
    occurredAt, timeZone,
    deliveredVolumeMl: decimal(draft.deliveredVolumeMl, "deliveredVolumeMl"),
    programmedVolumeMl: draft.programmedVolumeMl.trim() ? decimal(draft.programmedVolumeMl, "programmedVolumeMl") : null,
    pumpRateMlPerHour: draft.includePumpRate ? decimal(draft.pumpRateMlPerHour, "pumpRateMlPerHour", true) : null,
    caregiverNotes: notes(draft.caregiverNotes),
  });
  return Object.freeze({ childId: uuid(context.childId, "childId"), expectedAuthorId: uuid(context.caregiverId, "caregiverId"),
    idempotencyKey: uuid(context.idempotencyKey, "idempotencyKey"), body });
}

/** Field mapping only; invalid numeric text remains available for the lesson's boolean validation. */
export function toValidationOnlyBody(input: { programmedVolumeMl: string; pumpRateMlPerHour: string; caregiverNotes?: string | null }): ValidationOnlyFeedingBody {
  if (typeof input.programmedVolumeMl !== "string" || typeof input.pumpRateMlPerHour !== "string") fail("validation", "Use explicit programmed-dose/rate text; no delivered-volume fallback is allowed.");
  return Object.freeze({ doseMl: input.programmedVolumeMl.trim(), rateMlPerHour: input.pumpRateMlPerHour.trim(), notes: notes(input.caregiverNotes) });
}

function object(value: unknown, field: string): Record<string, unknown> {
  if (typeof value !== "object" || value === null || Array.isArray(value)) fail(field, "The server response is not a record.");
  return value as Record<string, unknown>;
}
function canonical(value: string): string {
  const [integer, fraction = ""] = value.split(".");
  const digits = integer.replace(/^0+(?=\d)/, ""), decimals = fraction.replace(/0+$/, "");
  return decimals ? `${digits}.${decimals}` : digits;
}
function decodeRecord(value: unknown, childId: string): PersistentFeedingRecord {
  const record = object(value, "record"), author = object(record.recordedBy, "recordedBy");
  const actualChild = uuid(record.childId, "childId");
  if (actualChild !== uuid(childId, "childId")) fail("childId", "The response belongs to a different child.");
  if (typeof author.displayName !== "string" || !author.displayName.trim() || author.displayName.length > 80) fail("recordedBy", "The server author label is invalid.");
  if (!Number.isSafeInteger(record.revision) || (record.revision as number) < 1) fail("revision", "The server revision is invalid.");
  if (typeof record.caregiverNotes !== "string" || record.caregiverNotes.length > FEEDING_NOTES_MAX_LENGTH) fail("caregiverNotes", "The server notes are invalid.");
  return Object.freeze({ id: uuid(record.id, "id"), childId: actualChild,
    occurredAt: instant(record.occurredAt, "occurredAt"), timeZone: zone(record.timeZone),
    deliveredVolumeMl: decimal(record.deliveredVolumeMl, "deliveredVolumeMl"),
    programmedVolumeMl: record.programmedVolumeMl === null ? null : decimal(record.programmedVolumeMl, "programmedVolumeMl"),
    pumpRateMlPerHour: record.pumpRateMlPerHour === null ? null : decimal(record.pumpRateMlPerHour, "pumpRateMlPerHour", true),
    caregiverNotes: record.caregiverNotes, revision: record.revision as number, createdAt: instant(record.createdAt, "createdAt"),
    recordedBy: Object.freeze({ caregiverId: uuid(author.caregiverId, "recordedBy"), displayName: author.displayName }),
  });
}

export function decodeFeedingCreation(status: number, value: unknown, submission: PreparedFeedingSubmission): PersistentFeedingRecord {
  if (status !== 201) fail("status", "Only a 201 record response can acknowledge creation; validation booleans are not saves.");
  const record = decodeRecord(value, submission.childId), sent = submission.body;
  if (record.recordedBy.caregiverId !== submission.expectedAuthorId) fail("recordedBy", "The response author does not match this submission's session context.");
  if (record.occurredAt !== sent.occurredAt || record.timeZone !== sent.timeZone || record.caregiverNotes !== sent.caregiverNotes ||
      canonical(record.deliveredVolumeMl) !== canonical(sent.deliveredVolumeMl) ||
      (record.programmedVolumeMl === null ? null : canonical(record.programmedVolumeMl)) !== (sent.programmedVolumeMl === null ? null : canonical(sent.programmedVolumeMl)) ||
      (record.pumpRateMlPerHour === null ? null : canonical(record.pumpRateMlPerHour)) !== (sent.pumpRateMlPerHour === null ? null : canonical(sent.pumpRateMlPerHour))) {
    fail("record", "The acknowledged record does not match the submitted values.");
  }
  return record;
}

export function feedingHistoryPath(childId: string, cursor: string | null = null, limit = 50): string {
  const child = uuid(childId, "childId");
  if (!Number.isInteger(limit) || limit < 1 || limit > 100) fail("limit", "Choose a page size from 1 to 100.");
  const path = `/api/children/${child}/feedings?limit=${limit}`;
  if (cursor === null) return path;
  if (typeof cursor !== "string" || !cursor || cursor.length > 512) fail("cursor", "Invalid history cursor.");
  try { return path + "&cursor=" + encodeURIComponent(cursor); }
  catch { return fail("cursor", "Invalid history cursor."); }
}

export function decodeFeedingHistory(status: number, value: unknown, childId: string): PersistentFeedingPage {
  if (status !== 200) fail("status", "History requires a successful 200 response.");
  const page = object(value, "history");
  if (!Array.isArray(page.items) || page.items.length > 100) fail("items", "The history page is invalid.");
  if (page.nextCursor !== null && (typeof page.nextCursor !== "string" || !page.nextCursor || page.nextCursor.length > 512)) fail("nextCursor", "The history cursor is invalid.");
  const items = page.items.map(item => decodeRecord(item, childId));
  if (new Set(items.map(item => item.id)).size !== items.length) fail("items", "The history page contains duplicate records.");
  return Object.freeze({ items: Object.freeze(items), nextCursor: page.nextCursor as string | null });
}
