import { ActivityIndicator, Text, View } from "react-native";
import type { FictionalFeedingRecord } from "./feedingContract";
import { feedingStyles as s } from "./feedingStyles";

export function FeedingHistory({ records, loading = false }: {
  records: FictionalFeedingRecord[]; loading?: boolean;
}) {
  return <View style={{ gap: 14 }}>
    <Text style={s.subtitle}>Fictional feeding history</Text>
    {loading && <View style={{ gap: 8 }}>
      <ActivityIndicator accessibilityLabel="Loading fictional feeding examples" />
      <Text accessibilityLiveRegion="polite" style={s.body}>Loading fictional examples…</Text>
    </View>}
    {!loading && records.length === 0 && <Text style={s.body}>No fictional feedings yet. Add a practice entry or load fictional examples.</Text>}
    {records.map(record => <View key={record.previewId} style={s.card}>
      <Text style={s.badge}>{record.source === "fictional-example" ? "FICTIONAL EXAMPLE" : "FICTIONAL PRACTICE ENTRY"}</Text>
      <Text style={s.body}>{record.request.occurredAtLocal.replace("T", " at ")} · {record.request.timeZone}</Text>
      <Text style={s.body}>Delivered volume: {record.request.deliveredVolumeMl} mL</Text>
      <Text style={s.body}>Pump rate: {record.request.pumpRateMlPerHour === null ? "Not recorded" : `${record.request.pumpRateMlPerHour} mL/hour`}</Text>
      <Text style={s.body}>Programmed volume: {record.request.programmedVolumeMl === null ? "Not recorded" : `${record.request.programmedVolumeMl} mL`}</Text>
      <Text style={s.body}>Caregiver: {record.caregiverLabel}</Text>
      <Text style={s.body}>{record.request.caregiverNotes || "No fictional notes entered."}</Text>
    </View>)}
    <Text style={s.body}>Practice history only. Nothing here is saved to H2, device storage, or your child's care timeline.</Text>
  </View>;
}