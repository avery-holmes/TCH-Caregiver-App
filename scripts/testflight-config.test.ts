export {};
const { configureDelivery: configure } = require("../config/delivery.cjs");

test.each([undefined, "http://localhost:8090", "https://localhost:8090", "https://127.0.0.2", "https://[::1]", "https://user:pass@api.example.test", "https://api.example.test/path", "https://api.example.test/?token=fictional", "https://api.example.test/#token"])(
  "TestFlight configuration fails closed for an unapproved or unsafe API configuration: %s", api => {
    expect(() => configure({ name: "Fictional test" }, { TCH_BUILD_TARGET: "testflight", EXPO_PUBLIC_BETA_API_URL: api })).toThrow();
  });

test("a configured HTTPS origin can be resolved without implying deployment approval", () => {
  const config = { name: "Fictional test", extra: { retained: true } };
  expect(configure(config, { TCH_BUILD_TARGET: "testflight", EXPO_PUBLIC_BETA_API_URL: "https://api.example.test" }))
    .toEqual({ ...config, plugins: ["./config/withReleaseTransport.cjs"], extra: { retained: true, tchAppMode: "connected-beta" } });
});

test("existing local previews retain their configuration", () => {
  const config = { name: "TCH Demo" };
  expect(configure(config, {})).toEqual({ ...config, extra: { tchAppMode: "development" } });
});

test.each([["demo-preview", "preview"], ["demo-testflight", "demo-testflight"]])("%s resolves offline without a backend", (target, profile) => {
  expect(configure({ name: "TCH Demo" }, { TCH_BUILD_TARGET: target, EAS_BUILD_PROFILE: profile }).extra.tchAppMode).toBe("offline-demo");
});
test.each([["demo-testflight", "connected-beta"], ["testflight", "offline-demo"], ["demo-preview", "typo"]])("rejects mismatched target %s / mode %s", (target, mode) => {
  expect(() => configure({}, { TCH_BUILD_TARGET: target, TCH_APP_MODE: mode })).toThrow();
});
test("unknown or mismatched remote build profiles cannot expose the development entry screen", () => {
  expect(() => configure({}, { EAS_BUILD_PROFILE: "production" })).toThrow();
  expect(() => configure({}, { EAS_BUILD_PROFILE: "testflight", TCH_BUILD_TARGET: "demo-testflight" })).toThrow();
  expect(() => configure({}, { TCH_BUILD_TARGET: "typo" })).toThrow();
});
