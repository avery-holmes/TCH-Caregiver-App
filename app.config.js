// Build preparation only: no endpoint or EAS project is invented here.
module.exports = ({ config }) => {
  if (process.env.TCH_BUILD_TARGET === "testflight") {
    const configured = process.env.EXPO_PUBLIC_BETA_API_URL;
    let url;
    try { url = new URL(configured); } catch { throw new Error("TestFlight requires an approved EXPO_PUBLIC_BETA_API_URL."); }
    if (url.protocol !== "https:" || url.username || url.password || url.search || url.hash || url.pathname !== "/" ||
        ["localhost", "127.0.0.1", "::1", "[::1]"].includes(url.hostname)) {
      throw new Error("TestFlight requires an approved HTTPS API origin without credentials, a path, or query parameters.");
    }
  }
  return config;
};
