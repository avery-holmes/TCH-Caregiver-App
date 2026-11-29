import type { FictionalFeedingRecord } from "./feedingContract";
import type { FeedingFormValues } from "./feedingDraft";

export const fictionalFormValues: FeedingFormValues = {
  dateLocal: "2026-01-15", timeLocal: "09:30", deliveredVolumeMl: "90",
  includePumpRate: true, pumpRateMlPerHour: "60", programmedVolumeMl: "120",
  caregiverNotes: "Fictional practice only. No care was delivered.",
};

/** Layout fixtures, never loaded from or written to a child/account repository. */
export async function loadFictionalFeedings(): Promise<FictionalFeedingRecord[]> {
  return [
    {
      previewId: "fictional-example-1", source: "fictional-example", caregiverLabel: "Fictional caregiver A",
      request: {
        childId: "fictional-practice-child", occurredAtLocal: "2026-01-15T09:30", timeZone: "America/New_York",
        deliveredVolumeMl: 90, pumpRateMlPerHour: 60, programmedVolumeMl: 120,
        caregiverNotes: "Illustrative example only; these values are not care instructions.",
      },
    },
    {
      previewId: "fictional-example-2", source: "fictional-example", caregiverLabel: "Fictional caregiver B",
      request: {
        childId: "fictional-practice-child", occurredAtLocal: "2026-01-15T07:00", timeZone: "America/New_York",
        deliveredVolumeMl: 45, pumpRateMlPerHour: null, programmedVolumeMl: null,
        caregiverNotes: "Fictional example without a recorded pump rate.",
      },
    },
  ];
}