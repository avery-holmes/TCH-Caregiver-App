export {};
const configure = require("../app.config.js");
const original = { target: process.env.TCH_BUILD_TARGET, api: process.env.EXPO_PUBLIC_BETA_API_URL };
afterEach(() => {
  if (original.target === undefined) delete process.env.TCH_BUILD_TARGET; else process.env.TCH_BUILD_TARGET = original.target;
  if (original.api === undefined) delete process.env.EXPO_PUBLIC_BETA_API_URL; else process.env.EXPO_PUBLIC_BETA_API_URL = original.api;
});

test.each([undefined, "http://localhost:8090", "https://localhost:8090", "https://user:pass@api.example.test", "https://api.example.test/path", "https://api.example.test/?token=fictional"])(
  "TestFlight configuration fails closed for an unapproved or unsafe API configuration: %s", api => {
    process.env.TCH_BUILD_TARGET = "testflight";
    if (api === undefined) delete process.env.EXPO_PUBLIC_BETA_API_URL; else process.env.EXPO_PUBLIC_BETA_API_URL = api;
    expect(() => configure({ config: { name: "Fictional test" } })).toThrow();
  });

test("a configured HTTPS origin can be resolved without implying deployment approval", () => {
  process.env.TCH_BUILD_TARGET = "testflight"; process.env.EXPO_PUBLIC_BETA_API_URL = "https://api.example.test";
  const config = { name: "Fictional test" };
  expect(configure({ config })).toBe(config);
});

test("existing local previews retain their configuration", () => {
  delete process.env.TCH_BUILD_TARGET; delete process.env.EXPO_PUBLIC_BETA_API_URL;
  const config = { name: "TCH Demo" };
  expect(configure({ config })).toBe(config);
});
