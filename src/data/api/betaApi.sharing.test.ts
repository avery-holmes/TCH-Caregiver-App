import { BetaApi } from "./betaApi";
const response = (body: unknown, status = 200) => ({ ok: status < 400, status, json: async () => body }) as Response;
const csrf = () => response({ headerName: "X-CSRF-TOKEN", token: "fictional-csrf" });

test("accepts a token only in a CSRF-protected POST body, never in a URL or client identity", async () => {
  const send = jest.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(response(null, 204));
  await new BetaApi("https://api.example.test", send).acceptInvitation(" fictional-token ");
  const [url, init] = send.mock.calls[1];
  expect(url).toBe("https://api.example.test/api/invitations/accept");
  expect(init.method).toBe("POST"); expect(init.credentials).toBe("include");
  expect(init.headers.get("X-CSRF-TOKEN")).toBe("fictional-csrf");
  expect(JSON.parse(init.body)).toEqual({ token: "fictional-token" });
});

test("sharing mutations encode child/member scope and submit only the requested role", async () => {
  const send = jest.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(response(null, 204));
  await new BetaApi("https://api.example.test", send).changeMemberRole("child/a", "member/b", "VIEWER");
  expect(send.mock.calls[1][0]).toBe("https://api.example.test/api/children/child%2Fa/members/member%2Fb");
  expect(JSON.parse(send.mock.calls[1][1].body)).toEqual({ role: "VIEWER" });
});

test("invites with explicit units of access and never makes a feeding request", async () => {
  const send = jest.fn().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(response({ id: "invite", token: "fictional-token" }, 201));
  await new BetaApi("https://api.example.test", send).invite("child", " recipient@example.test ", "CONTRIBUTOR");
  expect(JSON.parse(send.mock.calls[1][1].body)).toEqual({ recipientEmail: "recipient@example.test", role: "CONTRIBUTOR" });
  expect(send.mock.calls.map(call => call[0]).join(" ")).not.toContain("feeding");
});
