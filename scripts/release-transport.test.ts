export {};
const { deliveryConfigurationErrors: errors } = require("./check-release-transport.cjs");
function resolved() {
  return { web: { output: "static" }, _internal: { modResults: {
    ios: { infoPlist: { NSAppTransportSecurity: { NSAllowsArbitraryLoads: false } } },
    android: { manifest: { manifest: { application: [{ $: { "android:usesCleartextTraffic": "false" } }],
      "uses-permission": ["android.permission.CAMERA", "android.permission.RECORD_AUDIO"].map(name => ({ $: { "android:name": name, "tools:node": "remove" } })) } } },
  } } };
}
test("strict resolved delivery configuration is accepted; absent introspection fails closed", () => {
  expect(errors(resolved())).toEqual([]);
  expect(errors({})).not.toHaveLength(0);
});
test("a localhost ATS exception cannot escape into a delivery profile", () => {
  const config = resolved();
  Object.assign(config._internal.modResults.ios.infoPlist.NSAppTransportSecurity, { NSExceptionDomains: { localhost: {} } });
  expect(errors(config)).toContain("Delivery iOS transport must require HTTPS without exceptions.");
});
test.each(["android:usesCleartextTraffic", "android:networkSecurityConfig"])("rejects unsafe or unreviewed Android %s", attribute => {
  const config = resolved();
  Object.assign(config._internal.modResults.android.manifest.manifest.application[0].$, { [attribute]: "true" });
  expect(errors(config)).toContain("Delivery Android transport must disable cleartext without unreviewed overrides.");
});
test("resolved native permissions are checked, not just app.json declarations", () => {
  const config = resolved();
  config._internal.modResults.android.manifest.manifest["uses-permission"] = [];
  Object.assign(config._internal.modResults.ios.infoPlist, { NSCameraUsageDescription: "Unexpected permission" });
  expect(errors(config)).toContain("Resolved demo configuration must keep camera and microphone disabled.");
});
