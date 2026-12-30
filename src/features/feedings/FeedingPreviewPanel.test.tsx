import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { Text } from "react-native";
import AsyncStorage from "@react-native-async-storage/async-storage";
import { BetaButton } from "@/features/beta/BetaButton";
import { FeedingPreviewPanel } from "./FeedingPreviewPanel";
import { loadFictionalFeedings } from "./fictionalFeedings";
import type { FictionalFeedingRecord } from "./feedingContract";

jest.mock("@react-native-async-storage/async-storage", () => ({ getItem: jest.fn(), setItem: jest.fn() }));
let screen: ReactTestRenderer;
const text = () => screen.root.findAllByType(Text).flatMap(node => [node.props.children].flat(Infinity))
  .filter(value => typeof value === "string" || typeof value === "number").join(" ");
afterEach(async () => { if (screen) await act(async () => screen.unmount()); jest.restoreAllMocks(); jest.clearAllMocks(); });
async function press(title: string) {
  await act(async () => screen.root.findAllByType(BetaButton).find(button => button.props.title === title)!.props.onPress());
}
async function render(loadExamples?: () => Promise<FictionalFeedingRecord[]>) {
  await act(async () => { screen = create(<FeedingPreviewPanel timeZone="UTC" loadExamples={loadExamples} />); });
  await press("Open fictional feeding practice");
}

test("practice entries never use network or device storage and are lost when practice closes", async () => {
  const network = jest.spyOn(globalThis, "fetch");
  await render();
  await press("Fill fictional example values");
  await press("Add fictional entry to this screen");
  expect(text()).toContain("FICTIONAL PRACTICE ENTRY");
  expect(text()).toContain("Fictional entry added to this screen only.");
  expect(network).not.toHaveBeenCalled();
  expect(AsyncStorage.setItem).not.toHaveBeenCalled();
  expect(AsyncStorage.getItem).not.toHaveBeenCalled();
  await press("Close feeding practice (resets entries)");
  await press("Open fictional feeding practice");
  expect(text()).not.toContain("FICTIONAL PRACTICE ENTRY");
  expect(text()).toContain("No fictional feedings yet.");
});

test("loading is observable; repeated example loads do not duplicate fixtures or replace practice entries", async () => {
  let resolve!: (records: FictionalFeedingRecord[]) => void;
  const pending = new Promise<FictionalFeedingRecord[]>(done => { resolve = done; });
  const loader = jest.fn().mockReturnValueOnce(pending).mockImplementation(loadFictionalFeedings);
  await render(loader);
  await press("Fill fictional example values");
  await press("Add fictional entry to this screen");
  await press("Load fictional examples");
  expect(text()).toContain("Loading fictional examples…");
  const examples = await loadFictionalFeedings();
  await act(async () => { resolve(examples); });
  await press("Load fictional examples");
  expect(screen.root.findAllByType(Text).filter(node => node.props.children === "FICTIONAL EXAMPLE")).toHaveLength(2);
  expect(text()).toContain("FICTIONAL PRACTICE ENTRY");
  await press("Clear practice history");
  expect(text()).toContain("No fictional feedings yet.");
});

test("a fictional loader failure is actionable and retry works", async () => {
  const loader = jest.fn().mockRejectedValueOnce(new Error("fixture failure")).mockImplementation(loadFictionalFeedings);
  await render(loader);
  await press("Load fictional examples");
  expect(text()).toContain("Fictional examples could not be loaded. Try again.");
  await press("Load fictional examples");
  expect(text()).toContain("FICTIONAL EXAMPLE");
  expect(text()).not.toContain("Fictional examples could not be loaded.");
});

test("a completed example load cannot repopulate a closed and reopened practice session", async () => {
  let resolve!: (records: FictionalFeedingRecord[]) => void;
  await render(() => new Promise(done => { resolve = done; }));
  await press("Load fictional examples");
  await press("Close feeding practice (resets entries)");
  await press("Open fictional feeding practice");
  const examples = await loadFictionalFeedings();
  await act(async () => { resolve(examples); });
  expect(text()).toContain("No fictional feedings yet.");
  expect(text()).not.toContain("FICTIONAL EXAMPLE");
});