import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { Text, TextInput } from "react-native";
import { BetaApi, BetaApiError } from "@/data/api/betaApi";
import { BetaWorkspace } from "./BetaWorkspace";
import { CareCirclePanel } from "./CareCirclePanel";
import { InvitationAcceptance } from "./InvitationAcceptance";
import { ChildPhoto } from "./ChildPhoto";
import { BetaButton } from "./BetaButton";
import type { ChildProfile } from "@/domain/childProfile";

jest.mock("react-native-safe-area-context", () => ({ SafeAreaView: require("react-native").View }));
jest.mock("./PhotoPicker", () => ({ PhotoPicker: () => require("react").createElement(require("react-native").Text, null, "Owner photo picker") }));
let screen: ReactTestRenderer;
// React Native's first lazy platform-module transform is slow on Windows cold caches.
jest.setTimeout(60000);
const child: ChildProfile = { id: "fictional-child", displayName: "Fictional child A", birthDate: null, timeZone: "UTC", careSummary: "", revision: 1, hasPhoto: false, role: "OWNER" };
const owner = { caregiverId: "owner", displayName: "Fictional Owner", role: "OWNER" };
const text = () => screen.root.findAllByType(Text).flatMap(node => [node.props.children].flat(Infinity)).join(" ");
const titles = () => screen.root.findAllByType(BetaButton).map(node => node.props.title);
async function press(title: string) { await act(async () => { screen.root.findAllByType(BetaButton).find(node => node.props.title === title)!.props.onPress(); }); }
async function enter(label: string, value: string) { await act(async () => screen.root.findAllByType(TextInput).find(node => node.props.accessibilityLabel === label)!.props.onChangeText(value)); }
afterEach(async () => { if (screen) await act(async () => screen.unmount()); });

test("switching shared children resets feeding practice and respects server roles", async () => {
  const viewer = { ...child, id: "viewer-child", displayName: "Fictional child B", role: "VIEWER" };
  const api = { me: jest.fn().mockResolvedValue({ id: "owner", displayName: "Fictional caregiver" }), children: jest.fn().mockResolvedValue([child, viewer]) };
  await act(async () => { screen = create(<BetaWorkspace api={api as unknown as BetaApi} onExit={jest.fn()} />); });
  expect(titles()).toContain("Edit child details");
  await press("Open fictional feeding practice"); await press("Fill fictional example values"); await press("Add fictional entry to this screen");
  expect(text()).toContain("FICTIONAL PRACTICE ENTRY");
  await press("Open: Fictional child B (viewer)");
  expect(titles()).not.toContain("Edit child details");
  expect(text()).not.toContain("Owner photo picker");
  expect(text()).not.toContain("FICTIONAL PRACTICE ENTRY");
  expect(text()).toContain("Your access:  viewer");
});

test("access denial removes private views and requires reloading permissions", async () => {
  const api = { me: jest.fn().mockResolvedValue({ id: "owner" }), children: jest.fn().mockResolvedValueOnce([child]).mockRejectedValueOnce(new BetaApiError(404)).mockResolvedValueOnce([]) };
  await act(async () => { screen = create(<BetaWorkspace api={api as unknown as BetaApi} onExit={jest.fn()} />); });
  await press("Reload child profile");
  expect(text()).not.toContain("Fictional child A");
  expect(text()).toContain("Access may have changed.");
  await press("Retry loading child profile");
  expect(screen.root.findAllByType(TextInput).some(node => node.props.accessibilityLabel === "Child display name")).toBe(true);
});

test("invitation acceptance retains a failed token, clears it on acknowledgement and retries list loading separately", async () => {
  const api = { acceptInvitation: jest.fn().mockRejectedValueOnce(new BetaApiError(404)).mockResolvedValueOnce(undefined) };
  const refresh = jest.fn().mockRejectedValueOnce(new Error("Offline")).mockResolvedValueOnce(undefined);
  await act(async () => { screen = create(<InvitationAcceptance api={api as unknown as BetaApi} onAccepted={refresh} onFailure={jest.fn()} />); });
  await press("Accept a child-sharing invitation"); await enter("Invitation token", "fictional-token"); await press("Accept invitation");
  expect(screen.root.findByType(TextInput).props.value).toBe("fictional-token");
  await press("Accept invitation");
  expect(screen.root.findAllByType(TextInput)).toHaveLength(0);
  expect(text()).toContain("Invitation accepted.");
  await press("Reload shared children after accepting");
  expect(api.acceptInvitation).toHaveBeenCalledTimes(2);
  expect(refresh).toHaveBeenCalledTimes(2);
});

test("care-circle loading failure is explicit and retry does not make an invitation", async () => {
  const api = { members: jest.fn().mockRejectedValueOnce(new Error("Offline")).mockResolvedValueOnce([owner]), invitations: jest.fn().mockResolvedValue([]), invite: jest.fn() };
  await act(async () => { screen = create(<CareCirclePanel api={api as unknown as BetaApi} child={child} onChanged={jest.fn()} onFailure={jest.fn()} />); });
  await press("View care circle"); expect(text()).toContain("Offline");
  await press("Reload care circle"); expect(text()).toContain("Fictional Owner");
  expect(api.invite).not.toHaveBeenCalled();
});

test("viewer sees members without invitation or role mutation controls", async () => {
  const api = { members: jest.fn().mockResolvedValue([owner]), invitations: jest.fn() };
  await act(async () => { screen = create(<CareCirclePanel api={api as unknown as BetaApi} child={{ ...child, role: "VIEWER" }} onChanged={jest.fn()} onFailure={jest.fn()} />); });
  await press("View care circle");
  expect(text()).toContain("Only an owner");
  expect(titles().some(title => title.startsWith("Make ") || title.startsWith("Remove "))).toBe(false);
  expect(screen.root.findAllByType(TextInput)).toHaveLength(0);
  expect(api.invitations).not.toHaveBeenCalled();
});

test("owner invitation displays the one-time token in memory and closing clears it", async () => {
  const api = { members: jest.fn().mockResolvedValue([owner]), invitations: jest.fn().mockResolvedValue([]), invite: jest.fn().mockResolvedValue({ id: "invite", token: "fictional-one-time-token", expiresAt: "2026-12-01T00:00:00Z" }) };
  await act(async () => { screen = create(<CareCirclePanel api={api as unknown as BetaApi} child={child} onChanged={jest.fn()} onFailure={jest.fn()} />); });
  await press("View care circle"); await enter("Invitation recipient email", "recipient@example.test"); await press("Create invitation token");
  expect(api.invite).toHaveBeenCalledWith(child.id, "recipient@example.test", "CONTRIBUTOR");
  expect(text()).toContain("fictional-one-time-token");
  await press("Close care circle"); await press("View care circle");
  expect(text()).not.toContain("fictional-one-time-token");
});

test("read-only photo view has no upload/remove controls", async () => {
  await act(async () => { screen = create(<ChildPhoto api={{} as BetaApi} child={{ ...child, role: "VIEWER" }} busy={false} run={jest.fn()} onChanged={jest.fn()} onExpired={jest.fn()} />); });
  expect(text()).not.toContain("Owner photo picker");
  expect(titles()).not.toContain("Remove photo");
});

test("late invitation completion after leaving cannot refresh another account's child view", async () => {
  let resolve!: () => void;
  const api = { acceptInvitation: jest.fn().mockImplementation(() => new Promise<void>(done => { resolve = done; })) };
  const refresh = jest.fn(); const failure = jest.fn();
  await act(async () => { screen = create(<InvitationAcceptance api={api as unknown as BetaApi} onAccepted={refresh} onFailure={failure} />); });
  await press("Accept a child-sharing invitation"); await enter("Invitation token", "fictional-token"); await press("Accept invitation");
  await act(async () => screen.unmount());
  await act(async () => { resolve(); });
  expect(refresh).not.toHaveBeenCalled(); expect(failure).not.toHaveBeenCalled();
});
