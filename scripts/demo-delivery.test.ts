export {};
const { inspectDemoDelivery } = require("./check-demo-delivery.cjs");
const app = require("../app.json").expo;
const eas = require("../eas.json");
const ignored = require("node:fs").readFileSync(".easignore", "utf8");

test("demo preflight distinguishes code preparation from a signed installable build", () => {
  expect(inspectDemoDelivery(app, eas, ignored)).toMatchObject({ preparationChecksPassed: true, installableBuildCreated: false, cloudActionsPerformed: false, errors: [] });
});
test("a connected demo variant or missing credential exclusions fail preflight", () => {
  const changed = JSON.parse(JSON.stringify(eas)); changed.build.preview.env.TCH_APP_MODE = "connected-beta";
  expect(inspectDemoDelivery(app, changed, ignored).preparationChecksPassed).toBe(false);
  expect(inspectDemoDelivery(app, eas, ignored.replace("*.p12", "")).preparationChecksPassed).toBe(false);
});

test("an SDK upgrade cannot silently change static web delivery to server output", () => {
  const changed = { ...app, web: { ...app.web, output: "server" } };
  expect(inspectDemoDelivery(changed, eas, ignored).errors).toContain("The demo web target must remain static.");
});

test.each(["camera", "microphone"])("demo preflight catches a newly enabled %s permission", permission => {
  const changed = JSON.parse(JSON.stringify(app));
  changed.plugins.find((value: unknown) => Array.isArray(value) && value[0] === "expo-image-picker")[1][`${permission}Permission`] = "Allow";
  expect(inspectDemoDelivery(changed, eas, ignored).preparationChecksPassed).toBe(false);
});

test("Android camera/audio exclusions remain required alongside picker settings", () => {
  const changed = { ...app, android: { ...app.android, blockedPermissions: [] } };
  expect(inspectDemoDelivery(changed, eas, ignored).preparationChecksPassed).toBe(false);
});
