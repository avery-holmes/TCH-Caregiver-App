import { decodeFeedingHistory, feedingHistoryPath, FeedingContractError } from "../../features/feedings/api/feedingApiAdapter";
import type { PersistentFeedingPage } from "../../features/feedings/api/feedingApiContract";
import type { CaregiverAccount, ChildDetails, ChildProfile, CareCircleMember, CareCircleRole, CareCircleInvitation, IssuedInvitation } from "@/domain/childProfile";

export class BetaApiError extends Error {
  constructor(public readonly status: number) {
    super(status === 401 ? "Your session ended. Sign in again."
      : status === 403 ? "You do not have permission, or the request could not be verified. Reload and try again."
      : status === 404 ? "This child or invitation is unavailable. Access may have changed; reload the shared children."
      : status === 409 ? "These details already exist or the profile changed. Reload before trying again."
      : status === 413 ? "Choose a JPEG or PNG photo smaller than 3 MB."
      : status === 429 ? "Too many sign-in attempts. Please wait 15 minutes."
      : status === 400 ? "Check the entered details. Photos must be JPEG or PNG, under 3 MB and 8 megapixels."
      : "The service could not complete this request. Please try again.");
  }
}

/** Session cookies are managed by the HTTP client; no credentials go into AsyncStorage. */
export class BetaApi {
  private readonly baseUrl: string;
  constructor(baseUrl = process.env.EXPO_PUBLIC_BETA_API_URL || "http://localhost:8090",
    private readonly send: typeof fetch = (input, init) => fetch(input, init)) {
    const url = new URL(baseUrl);
    if (url.username || url.password || url.search || url.hash || url.pathname !== "/" ||
      !(url.protocol === "https:" || (url.protocol === "http:" && ["localhost", "127.0.0.1"].includes(url.hostname)))) {
      throw new Error("The beta service requires HTTPS or a loopback development address.");
    }
    this.baseUrl = url.origin;
  }

  private async request(path: string, init: RequestInit = {}): Promise<Response> {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 20_000);
    try {
      const headers = new Headers(init.headers);
      if (init.method && init.method !== "GET") {
        const csrf = await this.send(`${this.baseUrl}/api/session/csrf`, {
          credentials: "include", cache: "no-store", signal: controller.signal,
        });
        if (!csrf.ok) throw new BetaApiError(csrf.status);
        const token = await csrf.json() as { headerName: string; token: string };
        if (token.headerName !== "X-CSRF-TOKEN" || !token.token) throw new Error("Invalid session response");
        headers.set(token.headerName, token.token);
      }
      const response = await this.send(`${this.baseUrl}${path}`, {
        ...init, headers, credentials: "include", cache: "no-store", signal: controller.signal,
      });
      if (!response.ok) throw new BetaApiError(response.status);
      return response;
    } catch (error) {
      if (error instanceof BetaApiError) throw error;
      throw new Error("Cannot reach the beta service. Check that it is running and try again.");
    } finally { clearTimeout(timeout); }
  }

  async me(): Promise<CaregiverAccount | null> {
    try { return await (await this.request("/api/session/me")).json(); }
    catch (error) { if (error instanceof BetaApiError && error.status === 401) return null; throw error; }
  }

  async register(email: string, displayName: string, password: string): Promise<void> {
    await this.request("/api/session/register", { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email: email.trim(), displayName: displayName.trim(), password }) });
  }

  async login(email: string, password: string): Promise<CaregiverAccount> {
    const body = new URLSearchParams({ email: email.trim(), password }).toString();
    return (await this.request("/api/session/login", { method: "POST", headers: {
      "Content-Type": "application/x-www-form-urlencoded" }, body })).json();
  }

  async logout(): Promise<void> { await this.request("/api/session/logout", { method: "POST" }); }
  async children(): Promise<ChildProfile[]> { return (await this.request("/api/children")).json(); }

  async members(childId: string): Promise<CareCircleMember[]> {
    return (await this.request(`/api/children/${encodeURIComponent(childId)}/members`)).json();
  }
  async invitations(childId: string): Promise<CareCircleInvitation[]> {
    return (await this.request(`/api/children/${encodeURIComponent(childId)}/invitations`)).json();
  }
  async invite(childId: string, recipientEmail: string, role: Exclude<CareCircleRole, "OWNER">): Promise<IssuedInvitation> {
    return (await this.request(`/api/children/${encodeURIComponent(childId)}/invitations`, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ recipientEmail: recipientEmail.trim(), role }),
    })).json();
  }
  async acceptInvitation(token: string): Promise<void> {
    await this.request("/api/invitations/accept", { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ token: token.trim() }) });
  }
  async revokeInvitation(childId: string, invitationId: string): Promise<void> {
    await this.request(`/api/children/${encodeURIComponent(childId)}/invitations/${encodeURIComponent(invitationId)}`, { method: "DELETE" });
  }
  async changeMemberRole(childId: string, caregiverId: string, role: CareCircleRole): Promise<void> {
    await this.request(`/api/children/${encodeURIComponent(childId)}/members/${encodeURIComponent(caregiverId)}`, {
      method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ role }),
    });
  }
  async removeMember(childId: string, caregiverId: string): Promise<void> {
    await this.request(`/api/children/${encodeURIComponent(childId)}/members/${encodeURIComponent(caregiverId)}`, { method: "DELETE" });
  }

  async saveChild(details: ChildDetails, existing?: ChildProfile): Promise<ChildProfile> {
    const path = existing ? `/api/children/${encodeURIComponent(existing.id)}` : "/api/children";
    return (await this.request(path, { method: existing ? "PUT" : "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify(existing ? { details, revision: existing.revision } : details) })).json();
  }

  /** Integration preparation only. Practice history remains local. */
  async feedingHistory(childId: string, cursor: string | null = null, limit = 50): Promise<PersistentFeedingPage> {
    const path = feedingHistoryPath(childId, cursor, limit);
    const response = await this.request(path, { method: "GET" });
    let body: unknown;
    try { body = await response.json(); }
    catch { throw new FeedingContractError("history", "Could not read the feeding history response."); }
    const page = decodeFeedingHistory(response.status, body, childId);
    if (page.items.length > limit || (cursor !== null && page.nextCursor === cursor)) {
      throw new FeedingContractError("history", "Invalid feeding history pagination.");
    }
    return page;
  }

  async photo(id: string): Promise<Blob> {
    return (await this.request(`/api/children/${encodeURIComponent(id)}/photo`)).blob();
  }

  async uploadPhoto(id: string, photo: FormData): Promise<void> {
    await this.request(`/api/children/${encodeURIComponent(id)}/photo`, { method: "PUT", body: photo });
  }

  async removePhoto(id: string): Promise<void> {
    await this.request(`/api/children/${encodeURIComponent(id)}/photo`, { method: "DELETE" });
  }
}
