import { useState } from "react";
import { Switch, Text, View } from "react-native";
import { BetaButton } from "@/features/beta/BetaButton";
import type { ProvisionalFeedingRequest } from "./feedingContract";
import { emptyFeedingForm, parseFeedingDraft, type FeedingFormValues, type FeedingFieldErrors } from "./feedingDraft";
import { fictionalFormValues } from "./fictionalFeedings";
import { FeedingField } from "./FeedingField";
import { feedingStyles as s } from "./feedingStyles";

export function FeedingForm({ timeZone, onAdd }: {
  timeZone: string; onAdd: (request: ProvisionalFeedingRequest) => void;
}) {
  const [values, setValues] = useState(emptyFeedingForm);
  const [errors, setErrors] = useState<FeedingFieldErrors>({});
  function change<K extends keyof FeedingFormValues>(field: K, value: FeedingFormValues[K]) {
    setValues(current => ({ ...current, [field]: value }));
    setErrors(current => ({ ...current, [field]: undefined }));
  }
  function submit() {
    const result = parseFeedingDraft(values, timeZone);
    if (!result.ok) { setErrors(result.errors); return; }
    onAdd(result.request);
    setValues(emptyFeedingForm()); setErrors({});
  }
  return <View style={{ gap: 16 }}>
    <Text style={s.subtitle}>Practice feeding entry</Text>
    <Text style={s.body}>Enter fictional values only. Date and time use {timeZone}; no automatic timezone conversion is applied.</Text>
    <FeedingField label="Feeding date (YYYY-MM-DD)" value={values.dateLocal}
      onChangeText={value => change("dateLocal", value)} autoCorrect={false} placeholder="YYYY-MM-DD" error={errors.dateLocal} />
    <FeedingField label="Feeding time (24-hour HH:mm)" value={values.timeLocal}
      onChangeText={value => change("timeLocal", value)} autoCorrect={false} placeholder="HH:mm" error={errors.timeLocal} />
    <FeedingField label="Delivered volume (mL)" value={values.deliveredVolumeMl}
      onChangeText={value => change("deliveredVolumeMl", value)} keyboardType="decimal-pad" placeholder="Enter amount delivered" error={errors.deliveredVolumeMl} />
    <View style={s.toggle}>
      <Text style={s.toggleLabel}>Include a recorded pump rate</Text>
      <Switch accessibilityLabel="Include a recorded pump rate" value={values.includePumpRate}
        onValueChange={value => { change("includePumpRate", value); if (!value) change("pumpRateMlPerHour", ""); }} />
    </View>
    {values.includePumpRate && <FeedingField label="Pump rate (mL/hour)" value={values.pumpRateMlPerHour}
      onChangeText={value => change("pumpRateMlPerHour", value)} keyboardType="decimal-pad"
      placeholder="Enter recorded pump setting" error={errors.pumpRateMlPerHour} />}
    <FeedingField label="Programmed volume (mL, optional)" value={values.programmedVolumeMl}
      onChangeText={value => change("programmedVolumeMl", value)} keyboardType="decimal-pad"
      placeholder="Leave blank if not recorded" error={errors.programmedVolumeMl} />
    <Text style={s.body}>Programmed volume is a separate pump setting. It does not replace the amount delivered.</Text>
    <FeedingField label="Caregiver notes (optional, fictional only)" value={values.caregiverNotes} error={errors.caregiverNotes}
      onChangeText={value => change("caregiverNotes", value)} multiline
      style={{ minHeight: 100, textAlignVertical: "top" }} placeholder="Fictional observations for this practice entry" />
    <BetaButton title="Add fictional entry to this screen" onPress={submit} />
    <BetaButton title="Fill fictional example values" secondary onPress={() => { setValues({ ...fictionalFormValues }); setErrors({}); }} />
  </View>;
}
