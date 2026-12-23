import { BetaApi } from "./betaApi";
import { FeedingContractError } from "../../features/feedings/api/feedingApiAdapter";

const origin = "https://example.test";
const child = "11111111-1111-4111-8111-111111111111";
const other = "22222222-2222-4222-8222-222222222222";
const record = {
  childId: child, id: "33333333-3333-4333-8333-333333333333",
  recordedBy: { caregiverId: other, displayName: "Example" },
  occurredAt: "2026-01-15T14:30:00.000Z", createdAt: "2026-01-15T14:31:00.000Z",
  deliveredVolumeMl: "90.10", programmedVolumeMl: "120", pumpRateMlPerHour: null,
  caregiverNotes: "", timeZone: "UTC", revision: 1,
};
const reply = (body: unknown, status = 200) => ({ status, ok: status < 300, json: async () => body });

test("reads authenticated history and passes the server cursor unchanged as a single query value", async () => {
  const cursor = "a+b/=&limit=99#";
  const send = jest.fn().mockResolvedValueOnce(reply({ items: [record], nextCursor: cursor }))
    .mockResolvedValueOnce(reply({ items: [], nextCursor: null }));
  const api = new BetaApi(origin, send);
  const page = await api.feedingHistory(child);
  expect(page.items).toEqual([record]);
  expect(await api.feedingHistory(child, page.nextCursor, 10)).toEqual({ items: [], nextCursor: null });
  const path = origin + "/api/children/" + child + "/feedings?limit=";
  expect(send.mock.calls[0][0]).toBe(path + "50");
  expect(send.mock.calls[1][0]).toBe(path + "10&cursor=a%2Bb%2F%3D%26limit%3D99%23");
  expect(send).toHaveBeenCalledTimes(2);
  for (const [, init] of send.mock.calls) {
    expect(init).toMatchObject({ method: "GET", credentials: "include", cache: "no-store" });
    expect(init.body).toBeUndefined();
  }
});

test("rejects practice IDs and invalid pagination before sending", async () => {
  const send = jest.fn();
  const api = new BetaApi(origin, send);
  await expect(api.feedingHistory("fictional-practice-child")).rejects.toThrow(FeedingContractError);
  for (const limit of [0, 1.5, 101, NaN]) {
    await expect(api.feedingHistory(child, null, limit)).rejects.toThrow(FeedingContractError);
  }
  for (const cursor of ["", "a".repeat(513), "\ud800"]) {
    await expect(api.feedingHistory(child, cursor)).rejects.toThrow(FeedingContractError);
  }
  expect(send).not.toHaveBeenCalled();
});

test.each([401, 403, 404, 503])("preserves HTTP %i without reading sensitive error bodies", async status => {
  const json = jest.fn();
  const api = new BetaApi(origin, jest.fn().mockResolvedValue({ ok: false, status, json }));
  await expect(api.feedingHistory(child)).rejects.toMatchObject({ status });
  expect(json).not.toHaveBeenCalled();
});

test("never presents malformed, mismatched or stalled pages as a successful read", async () => {
  const send = jest.fn()
    .mockResolvedValueOnce({ ok: true, status: 200, json: async () => { throw new Error("private"); } })
    .mockResolvedValueOnce(reply(true))
    .mockResolvedValueOnce(reply({ items: [{ ...record, childId: other }], nextCursor: null }))
    .mockResolvedValueOnce(reply({ items: [], nextCursor: "same" }))
    .mockResolvedValueOnce(reply({ items: [record, { ...record, id: other }], nextCursor: null }));
  const api = new BetaApi(origin, send);
  for (let i = 0; i < 5; i++) {
    await expect(api.feedingHistory(child, "same", 1)).rejects.toThrow(FeedingContractError);
  }
});
