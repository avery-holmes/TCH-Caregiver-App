const targets = { "demo-preview": "offline-demo", "demo-testflight": "offline-demo", testflight: "connected-beta" };
const profiles = { preview: "demo-preview", "demo-testflight": "demo-testflight", testflight: "testflight" };

function configureDelivery(config, env) {
  const target = env.TCH_BUILD_TARGET;
  if (target && !Object.hasOwn(targets, target)) throw new Error("Unknown TCH build target.");
  if (env.EAS_BUILD_PROFILE && (!Object.hasOwn(profiles, env.EAS_BUILD_PROFILE) || profiles[env.EAS_BUILD_PROFILE] !== target)) {
    throw new Error("Select a reviewed TCH delivery profile and matching target.");
  }
  const mode = env.TCH_APP_MODE || targets[target] || "development";
  if (!["development", "offline-demo", "connected-beta"].includes(mode) || target && targets[target] !== mode) {
    throw new Error("TCH delivery mode does not match its build target.");
  }
  if (mode === "connected-beta") {
    let url;
    try { url = new URL(env.EXPO_PUBLIC_BETA_API_URL); } catch { throw new Error("Connected beta requires an approved HTTPS API origin."); }
    if (url.protocol !== "https:" || url.username || url.password || url.search || url.hash || url.pathname !== "/" ||
        ["localhost", "::1", "[::1]"].includes(url.hostname) || /^127\./.test(url.hostname)) {
      throw new Error("Connected beta requires an approved HTTPS API origin without credentials, path or query.");
    }
  }
  return { ...config, ...(target ? { plugins: [...(config.plugins || []), "./config/withReleaseTransport.cjs"] } : {}),
    extra: { ...config.extra, tchAppMode: mode } };
}
module.exports = { configureDelivery };
