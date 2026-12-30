import { emptyFeedingForm, parseFeedingDraft } from "./feedingDraft";

const valid = () => ({ ...emptyFeedingForm(), dateLocal: "2026-01-15", timeLocal: "09:30", deliveredVolumeMl: "90.5" });

test("keeps quantities separate and optional quantities null without inventing duration or category", () => {
  const result = parseFeedingDraft({ ...valid(), caregiverNotes: " fictional note " }, "UTC");
  expect(result).toEqual({ ok: true, request: {
    childId: "fictional-practice-child", occurredAtLocal: "2026-01-15T09:30", timeZone: "UTC",
    deliveredVolumeMl: 90.5, pumpRateMlPerHour: null, programmedVolumeMl: null, caregiverNotes: "fictional note",
  } });
});

test.each(["", "abc", "-1", "NaN", "Infinity", "1e3", "1,5"])("rejects an unrepresentable volume: %s", value => {
  expect(parseFeedingDraft({ ...valid(), deliveredVolumeMl: value }, "UTC")).toMatchObject({
    ok: false, errors: { deliveredVolumeMl: expect.any(String) },
  });
});

test.each(["2026-02-29", "2026-02-30", "2026-13-01", "2026-00-01", "2026-01-00", "2026-1-01"])(
  "rejects an invalid calendar date: %s", date => {
    expect(parseFeedingDraft({ ...valid(), dateLocal: date }, "UTC")).toMatchObject({ ok: false, errors: { dateLocal: expect.any(String) } });
  });

test.each(["", "24:00", "12:60", "9:30", "09:30:00"])("requires a valid HH:mm time: %s", time => {
  expect(parseFeedingDraft({ ...valid(), timeLocal: time }, "UTC")).toMatchObject({ ok: false, errors: { timeLocal: expect.any(String) } });
});

test("accepts a leap day and zero without adding unagreed clinical limits", () => {
  expect(parseFeedingDraft({ ...valid(), dateLocal: "2024-02-29", deliveredVolumeMl: "0", programmedVolumeMl: "0" }, "UTC"))
    .toMatchObject({ ok: true, request: { deliveredVolumeMl: 0, programmedVolumeMl: 0 } });
});

test("requires a pump rate only when included and ignores hidden pump values", () => {
  expect(parseFeedingDraft({ ...valid(), includePumpRate: true }, "UTC"))
    .toMatchObject({ ok: false, errors: { pumpRateMlPerHour: expect.any(String) } });
  expect(parseFeedingDraft({ ...valid(), includePumpRate: false, pumpRateMlPerHour: "invalid" }, "UTC"))
    .toMatchObject({ ok: true, request: { pumpRateMlPerHour: null } });
});

test("rejects invalid optional volume, but does not impose a delivered-versus-programmed relationship", () => {
  expect(parseFeedingDraft({ ...valid(), programmedVolumeMl: "bad" }, "UTC"))
    .toMatchObject({ ok: false, errors: { programmedVolumeMl: expect.any(String) } });
  expect(parseFeedingDraft({ ...valid(), deliveredVolumeMl: "200", programmedVolumeMl: "100",
    includePumpRate: true, pumpRateMlPerHour: "60" }, "UTC"))
    .toMatchObject({ ok: true, request: { deliveredVolumeMl: 200, programmedVolumeMl: 100, pumpRateMlPerHour: 60 } });
});

test.each(["0", "00.000", " 0.0 "])("rejects an included zero rate: %s", pumpRateMlPerHour => {
  expect(parseFeedingDraft({ ...valid(), includePumpRate: true, pumpRateMlPerHour }, "UTC"))
    .toMatchObject({ ok: false, errors: { pumpRateMlPerHour: expect.any(String) } });
});

test("counts trimmed notes in UTF-16 units without truncating them", () => {
  const notes = "a".repeat(1998) + "🌱";
  expect(parseFeedingDraft({ ...valid(), caregiverNotes: " " + notes + " " }, "UTC"))
    .toMatchObject({ ok: true, request: { caregiverNotes: notes } });
  expect(parseFeedingDraft({ ...valid(), caregiverNotes: notes + "b" }, "UTC"))
    .toMatchObject({ ok: false, errors: { caregiverNotes: expect.any(String) } });
});
