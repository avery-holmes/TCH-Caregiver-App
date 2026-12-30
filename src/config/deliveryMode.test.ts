import { deliveryModeFromExtra } from "./deliveryMode";

test.each([undefined, null, {}, { tchAppMode: "typo" }, { tchAppMode: "offline-demo" }])("missing/invalid delivery metadata stays offline: %p", extra => {
  expect(deliveryModeFromExtra(extra)).toBe("offline-demo");
});
test.each(["development", "connected-beta"])("explicit %s metadata is retained", mode => {
  expect(deliveryModeFromExtra({ tchAppMode: mode })).toBe(mode);
});
