import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { Text, TextInput } from "react-native";
import { BetaApi } from "@/data/api/betaApi";
import { BetaButton } from "./BetaButton";
import { BetaWorkspace } from "./BetaWorkspace";

jest.mock("react-native-safe-area-context", () => ({ SafeAreaView: require("react-native").View }));
jest.mock("./ChildPhoto", () => ({ ChildPhoto: () => null }));
let screen: ReactTestRenderer;
const owner = { id: "fictional-owner", email: "fictional@example.test", displayName: "Fictional caregiver" };
const child = { id: "fictional-child", displayName: "Fictional child", birthDate: null, timeZone: "UTC", careSummary: "", revision: 1, hasPhoto: false, role: "OWNER" as const };
const text = () => screen.root.findAllByType(Text).flatMap(node => [node.props.children].flat(Infinity))
  .filter(value => typeof value === "string" || typeof value === "number").join(" ");
async function press(title: string) {
  await act(async () => screen.root.findAllByType(BetaButton).find(button => button.props.title === title)!.props.onPress());
}
afterEach(async () => { if (screen) await act(async () => screen.unmount()); });

test("does not expose feeding practice before an authenticated child profile is loaded", async () => {
  const api = { me: jest.fn().mockResolvedValue(null) } as unknown as BetaApi;
  await act(async () => { screen = create(<BetaWorkspace api={api} onExit={jest.fn()} />); });
  expect(text()).not.toContain("Open fictional feeding practice");
});

test("sign-out removes practice records and re-entry starts an empty practice session", async () => {
  const api = { me: jest.fn().mockResolvedValue(owner), children: jest.fn().mockResolvedValue([child]),
    logout: jest.fn().mockResolvedValue(undefined), login: jest.fn().mockResolvedValue(owner) };
  await act(async () => { screen = create(<BetaWorkspace api={api as unknown as BetaApi} onExit={jest.fn()} />); });
  await press("Open fictional feeding practice");
  await press("Fill fictional example values");
  await press("Add fictional entry to this screen");
  expect(text()).toContain("FICTIONAL PRACTICE ENTRY");
  await press("Sign out");
  expect(text()).not.toContain("FICTIONAL PRACTICE ENTRY");
  await act(async () => {
    const inputs = screen.root.findAllByType(TextInput);
    inputs.find(input => input.props.accessibilityLabel === "Email")!.props.onChangeText(owner.email);
    inputs.find(input => input.props.accessibilityLabel === "Password")!.props.onChangeText("fictional-passphrase-only");
  });
  await press("Sign in");
  await press("Open fictional feeding practice");
  expect(text()).toContain("No fictional feedings yet.");
});
