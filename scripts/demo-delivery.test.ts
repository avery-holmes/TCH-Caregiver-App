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
