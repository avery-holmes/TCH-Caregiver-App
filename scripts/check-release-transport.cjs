const { execFileSync } = require("node:child_process");
const { dirname, resolve } = require("node:path");

function deliveryConfigurationErrors(config) {
  const errors = [];
  const mods = config._internal?.modResults;
  const plist = mods?.ios?.infoPlist;
  const ats = plist?.NSAppTransportSecurity;
  if (!ats || ats.NSAllowsArbitraryLoads !== false || Object.keys(ats).some(key => key !== "NSAllowsArbitraryLoads")) {
    errors.push("Delivery iOS transport must require HTTPS without exceptions.");
  }
  const manifest = mods?.android?.manifest?.manifest;
  const application = manifest?.application?.[0]?.$;
  if (application?.["android:usesCleartextTraffic"] !== "false" || application?.["android:networkSecurityConfig"]) {
    errors.push("Delivery Android transport must disable cleartext without unreviewed overrides.");
  }
  if (plist?.NSCameraUsageDescription || plist?.NSMicrophoneUsageDescription ||
      !["android.permission.CAMERA", "android.permission.RECORD_AUDIO"].every(name =>
        manifest?.["uses-permission"]?.some(value => value.$?.["android:name"] === name && value.$?.["tools:node"] === "remove"))) {
    errors.push("Resolved demo configuration must keep camera and microphone disabled.");
  }
  if (config.web?.output !== "static") errors.push("Resolved demo web output must stay static.");
  return errors;
}
module.exports = { deliveryConfigurationErrors };

if (require.main === module) {
  try {
    const root = resolve(__dirname, "..");
    const cli = resolve(dirname(require.resolve("expo/package.json")), "bin/cli");
    const verified = [];
    for (const [profile, target, mode] of [["preview", "demo-preview", "offline-demo"],
      ["demo-testflight", "demo-testflight", "offline-demo"], ["testflight", "testflight", "connected-beta"]]) {
      // Introspection runs safe config mods in memory. No native project generation, compilation or service call.
      const config = JSON.parse(execFileSync(process.execPath, [cli, "config", "--type", "introspect", "--json"], {
        cwd: root, encoding: "utf8", timeout: 30000, maxBuffer: 2 * 1024 * 1024,
        stdio: ["ignore", "pipe", "pipe"], env: { ...process.env, CI: "1", EXPO_OFFLINE: "1", EXPO_NO_DOTENV: "1",
          EAS_BUILD_PROFILE: profile, TCH_BUILD_TARGET: target, TCH_APP_MODE: mode,
          EXPO_PUBLIC_BETA_API_URL: mode === "connected-beta" ? "https://api.example.test" : "" },
      }));
      const errors = deliveryConfigurationErrors(config);
      if (config.extra?.tchAppMode !== mode) errors.push("Delivery mode does not match its profile.");
      if (errors.length) throw new Error(`${profile}: ${errors.join(" ")}`);
      verified.push(profile);
    }
    console.log(JSON.stringify({ sourceConfigurationVerified: verified, nativeBuildCreated: false, cloudActionsPerformed: false }, null, 2));
  } catch (error) {
    console.error(error instanceof Error && /^(preview|demo-testflight|testflight):/.test(error.message)
      ? error.message : "Could not verify resolved delivery configuration. No build was started.");
    process.exitCode = 1;
  }
}
