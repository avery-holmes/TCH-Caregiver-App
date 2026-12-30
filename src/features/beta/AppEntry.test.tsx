import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { Text } from "react-native";
import { BetaApi } from "@/data/api/betaApi";
import { getDeliveryMode } from "@/config/deliveryMode";
import { BetaButton } from "./BetaButton";
import { AppEntry } from "./AppEntry";

jest.mock("react-native-safe-area-context", () => ({ SafeAreaView: require("react-native").View }));
jest.mock("@/config/deliveryMode", () => ({ getDeliveryMode: jest.fn() }));
jest.mock("@/data/api/betaApi", () => ({ BetaApi: jest.fn() }));
jest.mock("./BetaWorkspace", () => ({ BetaWorkspace: () => null }));
let screen: ReactTestRenderer;
beforeEach(() => jest.clearAllMocks());
afterEach(async () => { if (screen) await act(async () => screen.unmount()); });

test("offline delivery renders the local flow and fiction notice without constructing an account client", async () => {
  jest.mocked(getDeliveryMode).mockReturnValue("offline-demo");
  await act(async () => { screen = create(<AppEntry><Text>Local walkthrough</Text></AppEntry>); });
  expect(JSON.stringify(screen.toJSON())).toContain("FICTIONAL DEMO");
  expect(JSON.stringify(screen.toJSON())).toContain("not shared between devices");
  expect(JSON.stringify(screen.toJSON())).toContain("Local walkthrough");
  expect(screen.root.findAllByType(BetaButton)).toHaveLength(0);
  expect(BetaApi).not.toHaveBeenCalled();
});
test.each(["development", "connected-beta"] as const)("%s keeps the existing account/demo choice", async mode => {
  jest.mocked(getDeliveryMode).mockReturnValue(mode);
  await act(async () => { screen = create(<AppEntry><Text>Local walkthrough</Text></AppEntry>); });
  expect(screen.root.findAllByType(BetaButton).map(button => button.props.title)).toContain("Caregiver account preview");
  expect(BetaApi).toHaveBeenCalledTimes(1);
});
