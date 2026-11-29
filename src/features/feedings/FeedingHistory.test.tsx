import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { Text } from "react-native";
import { FeedingHistory } from "./FeedingHistory";
import { loadFictionalFeedings } from "./fictionalFeedings";

let screen: ReactTestRenderer;
const text = () => screen.root.findAllByType(Text).flatMap(node => [node.props.children].flat(Infinity))
  .filter(value => typeof value === "string" || typeof value === "number").join(" ");
afterEach(async () => { if (screen) await act(async () => screen.unmount()); });

test("shows an explicit empty state with a non-persistence explanation", async () => {
  await act(async () => { screen = create(<FeedingHistory records={[]} />); });
  expect(text()).toContain("No fictional feedings yet.");
  expect(text()).toContain("Nothing here is saved to H2");
});

test("shows loading instead of suggesting that an incomplete read is empty", async () => {
  await act(async () => { screen = create(<FeedingHistory records={[]} loading />); });
  expect(screen.root.findAllByProps({ accessibilityLabel: "Loading fictional feeding examples" }).length).toBeGreaterThan(0);
  expect(text()).not.toContain("No fictional feedings yet.");
});

test("labels every example, retains units and distinguishes absent settings from zero", async () => {
  const examples = await loadFictionalFeedings();
  examples[0].request.programmedVolumeMl = 0;
  await act(async () => { screen = create(<FeedingHistory records={examples} />); });
  expect(screen.root.findAllByType(Text).filter(node => node.props.children === "FICTIONAL EXAMPLE")).toHaveLength(2);
  expect(text()).toContain("60 mL/hour");
  expect(text()).toContain("0 mL");
  expect(text()).toContain("Not recorded");
  expect(text()).toContain("America/New_York");
});