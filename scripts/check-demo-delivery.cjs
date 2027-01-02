const { readFileSync } = require("node:fs");
const { resolve } = require("node:path");
const { configureDelivery } = require("../config/delivery.cjs");

function inspectDemoDelivery(app, eas, ignored) {
  const errors = [];
  if (app.web?.output !== "static") errors.push("The demo web target must remain static.");
  const picker = app.plugins?.find(value => Array.isArray(value) && value[0] === "expo-image-picker")?.[1];
  const blocked = app.android?.blockedPermissions || [];
  if (picker?.cameraPermission !== false || picker?.microphonePermission !== false ||
      !["android.permission.CAMERA", "android.permission.RECORD_AUDIO"].every(value => blocked.includes(value))) {
    errors.push("Demo configuration must keep camera and microphone permissions disabled.");
  }
  function profile(name, seen = new Set()) {
    if (seen.has(name) || !eas.build?.[name]) throw new Error("Invalid delivery profile inheritance.");
    const value = eas.build[name];
    const parent = value.extends ? profile(value.extends, new Set([...seen, name])) : {};
    return { ...parent, ...value, env: { ...parent.env, ...value.env }, ios: { ...parent.ios, ...value.ios }, android: { ...parent.android, ...value.android } };
  }
  try {
    for (const name of ["preview", "demo-testflight"]) {
      const value = profile(name);
      if (configureDelivery(app, { ...value.env, EAS_BUILD_PROFILE: name }).extra.tchAppMode !== "offline-demo") errors.push("Demo profiles must stay offline.");
      if (value.ios.simulator !== false) errors.push("Demo profiles must target physical iPhones.");
      if (name === "preview" && (value.distribution !== "internal" || value.android.buildType !== "apk")) errors.push("Internal demo must use APK/ad hoc distribution.");
      if (name === "demo-testflight" && (value.distribution !== "store" || value.ios.buildConfiguration !== "Release")) errors.push("Demo TestFlight must use a store Release profile.");
    }
    const connected = profile("testflight");
    if (connected.env.TCH_APP_MODE !== "connected-beta" || connected.env.TCH_BUILD_TARGET !== "testflight") errors.push("Connected beta must keep its own mode/target.");
    try { configureDelivery(app, { ...connected.env, EAS_BUILD_PROFILE: "testflight" }); errors.push("Connected beta must require HTTPS configuration."); } catch { /* missing origin must fail */ }
  } catch { errors.push("Delivery profiles did not pass configuration checks."); }
  for (const rule of ["server/", "infra/", ".tools/", ".aws/", ".env", ".env.*", "*.p12", "*.p8", "*credentials*.json"]) {
    if (!ignored.split(/\r?\n/).includes(rule)) errors.push("Build upload exclusions are incomplete.");
  }
  return { preparationChecksPassed: errors.length === 0, installableBuildCreated: false, cloudActionsPerformed: false,
    easProjectIdConfigured: Boolean(app.extra?.eas?.projectId),
    remaining: ["Verify Apple membership, EAS owner/project and signing", "Approve build, upload and private distribution separately", "Test a signed build on physical devices"], errors: [...new Set(errors)] };
}
module.exports = { inspectDemoDelivery };
if (require.main === module) {
  try {
    const root = resolve(__dirname, "..");
    const report = inspectDemoDelivery(JSON.parse(readFileSync(resolve(root, "app.json"), "utf8")).expo,
      JSON.parse(readFileSync(resolve(root, "eas.json"), "utf8")), readFileSync(resolve(root, ".easignore"), "utf8"));
    process.stdout.write(JSON.stringify(report, null, 2) + "\n"); process.exitCode = report.preparationChecksPassed ? 0 : 1;
  } catch { console.error("Unable to inspect local demo delivery configuration."); process.exitCode = 1; }
}
