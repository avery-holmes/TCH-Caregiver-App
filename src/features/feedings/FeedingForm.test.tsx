import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { Switch, TextInput } from "react-native";
import { BetaButton } from "@/features/beta/BetaButton";
import { FeedingForm } from "./FeedingForm";

let screen: ReactTestRenderer;
const onAdd = jest.fn();
jest.setTimeout(20000);
beforeEach(async () => {
  onAdd.mockReset();
  await act(async () => { screen = create(<FeedingForm timeZone="UTC" onAdd={onAdd} />); });
});
afterEach(async () => { if (screen) await act(async () => screen.unmount()); });
async function fill(label: string, value: string) {
  await act(async () => screen.root.findAllByType(TextInput).find(input => input.props.accessibilityLabel === label)!.props.onChangeText(value));
}
async function press(title: string) {
  await act(async () => screen.root.findAllByType(BetaButton).find(button => button.props.title === title)!.props.onPress());
}

test("starts blank with distinct units and an optional pump field", () => {
  const inputs = screen.root.findAllByType(TextInput);
  expect(inputs.map(input => input.props.value)).toEqual(["", "", "", "", ""]);
  expect(inputs.map(input => input.props.accessibilityLabel)).toContain("Delivered volume (mL)");
  expect(inputs.map(input => input.props.accessibilityLabel)).toContain("Programmed volume (mL, optional)");
  expect(inputs.map(input => input.props.accessibilityLabel)).not.toContain("Pump rate (mL/hour)");
});

test("invalid submission keeps draft values and presents field errors without adding a record", async () => {
  await fill("Delivered volume (mL)", "not numeric");
  await press("Add fictional entry to this screen");
  expect(onAdd).not.toHaveBeenCalled();
  expect(screen.root.findAllByType(TextInput).find(input => input.props.accessibilityLabel === "Delivered volume (mL)")!.props.value).toBe("not numeric");
  expect(screen.root.findAllByProps({ accessibilityRole: "alert" }).length).toBeGreaterThan(0);
});

test("submits separate entered quantities, preserves notes, then clears the form", async () => {
  await press("Fill fictional example values");
  await fill("Delivered volume (mL)", "75.25");
  await press("Add fictional entry to this screen");
  expect(onAdd).toHaveBeenCalledWith(expect.objectContaining({
    deliveredVolumeMl: 75.25, pumpRateMlPerHour: 60, programmedVolumeMl: 120, timeZone: "UTC",
    caregiverNotes: "Fictional practice only. No care was delivered.",
  }));
  expect(onAdd.mock.calls[0][0]).not.toHaveProperty("duration");
  expect(onAdd.mock.calls[0][0]).not.toHaveProperty("category");
  expect(screen.root.findAllByType(TextInput).every(input => input.props.value === "")).toBe(true);
});

test("turning pump recording off removes its stale value from the request", async () => {
  await press("Fill fictional example values");
  await act(async () => screen.root.findByType(Switch).props.onValueChange(false));
  expect(screen.root.findAllByType(TextInput).some(input => input.props.accessibilityLabel === "Pump rate (mL/hour)")).toBe(false);
  await press("Add fictional entry to this screen");
  expect(onAdd).toHaveBeenCalledWith(expect.objectContaining({ pumpRateMlPerHour: null }));
});

test("keeps long notes editable and accepts the corrected draft once", async () => {
  const label = "Caregiver notes (optional, fictional only)";
  const notes = () => screen.root.findAllByType(TextInput).find(input => input.props.accessibilityLabel === label)!;
  await press("Fill fictional example values");
  await fill(label, "x".repeat(2001));
  await press("Add fictional entry to this screen");
  expect(onAdd).not.toHaveBeenCalled();
  expect(notes().props.value).toHaveLength(2001);
  expect(notes().props.accessibilityHint).toContain("2000");
  await fill(label, "Practice note");
  expect(notes().props.accessibilityHint).toBeUndefined();
  await press("Add fictional entry to this screen");
  expect(onAdd).toHaveBeenCalledTimes(1);
  expect(onAdd.mock.calls[0][0].caregiverNotes).toBe("Practice note");
});
