import { FEEDING_NOTES_MAX_LENGTH } from "./api/feedingApiContract";
import type { ProvisionalFeedingRequest } from "./feedingContract";

export type FeedingFormValues = {
  dateLocal: string;
  timeLocal: string;
  deliveredVolumeMl: string;
  includePumpRate: boolean;
  pumpRateMlPerHour: string;
  programmedVolumeMl: string;
  caregiverNotes: string;
};
export type FeedingFieldErrors = Partial<Record<keyof FeedingFormValues, string>>;

export const emptyFeedingForm = (): FeedingFormValues => ({
  dateLocal: "", timeLocal: "", deliveredVolumeMl: "", includePumpRate: false,
  pumpRateMlPerHour: "", programmedVolumeMl: "", caregiverNotes: "",
});

function validDate(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const [year, month, day] = value.split("-").map(Number);
  const check = new Date(0);
  check.setUTCFullYear(year, month - 1, day);
  return check.getUTCFullYear() === year && check.getUTCMonth() === month - 1 && check.getUTCDate() === day;
}

function quantity(raw: string): number | null {
  const value = raw.trim();
  if (!/^\d+(?:\.\d+)?$/.test(value)) return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}

/** Syntax/representation checks only: no clinical ranges, relationships or calculations. */
export function parseFeedingDraft(values: FeedingFormValues, timeZone: string):
  { ok: true; request: ProvisionalFeedingRequest } | { ok: false; errors: FeedingFieldErrors } {
  const errors: FeedingFieldErrors = {};
  if (!validDate(values.dateLocal.trim())) errors.dateLocal = "Enter a real calendar date as YYYY-MM-DD.";
  if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(values.timeLocal.trim())) errors.timeLocal = "Enter a 24-hour time as HH:mm.";
  const delivered = quantity(values.deliveredVolumeMl);
  if (delivered === null) errors.deliveredVolumeMl = "Enter delivered volume as a non-negative number in mL.";
  const pump = values.includePumpRate ? quantity(values.pumpRateMlPerHour) : null;
  if (values.includePumpRate && (pump === null || pump <= 0)) errors.pumpRateMlPerHour = "Enter a pump rate greater than zero in mL/hour, or turn this field off.";
  const programmed = values.programmedVolumeMl.trim() ? quantity(values.programmedVolumeMl) : null;
  if (values.programmedVolumeMl.trim() && programmed === null) errors.programmedVolumeMl = "Enter a non-negative programmed volume in mL, or leave it blank.";
  const caregiverNotes = values.caregiverNotes.trim();
  if (caregiverNotes.length > FEEDING_NOTES_MAX_LENGTH) {
    errors.caregiverNotes = `Shorten notes to ${FEEDING_NOTES_MAX_LENGTH} characters or fewer. Some symbols count twice.`;
  }
  if (Object.keys(errors).length) return { ok: false, errors };
  return { ok: true, request: {
    childId: "fictional-practice-child",
    occurredAtLocal: `${values.dateLocal.trim()}T${values.timeLocal.trim()}`,
    timeZone, deliveredVolumeMl: delivered!, pumpRateMlPerHour: pump,
    programmedVolumeMl: programmed, caregiverNotes,
  } };
}
