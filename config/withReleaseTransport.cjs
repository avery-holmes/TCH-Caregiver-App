const { AndroidConfig, withAndroidManifest, withInfoPlist } = require("expo/config-plugins");

// Only registered by reviewed delivery targets. Local Metro/API development keeps its existing policy.
module.exports = function withReleaseTransport(config) {
  config = withInfoPlist(config, value => {
    value.modResults.NSAppTransportSecurity = { NSAllowsArbitraryLoads: false };
    return value;
  });
  return withAndroidManifest(config, value => {
    const app = AndroidConfig.Manifest.getMainApplicationOrThrow(value.modResults);
    if (app.$["android:networkSecurityConfig"]) throw new Error("Delivery network-security overrides require review.");
    app.$["android:usesCleartextTraffic"] = "false";
    return value;
  });
};
