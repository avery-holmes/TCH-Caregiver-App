import { useEffect, useRef, useState } from "react";
import { Text, View } from "react-native";
import { BetaButton } from "@/features/beta/BetaButton";
import { FeedingForm } from "./FeedingForm";
import { FeedingHistory } from "./FeedingHistory";
import { loadFictionalFeedings } from "./fictionalFeedings";
import type { FictionalFeedingRecord, ProvisionalFeedingRequest } from "./feedingContract";
import { feedingStyles as s } from "./feedingStyles";

type Props = { loadExamples?: () => Promise<FictionalFeedingRecord[]>; timeZone?: string };
export function FeedingPreviewPanel(props: Props) {
  const [open, setOpen] = useState(false);
  return <View style={s.section}>
    <Text style={s.title}>Feeding practice</Text>
    <Text style={s.body}>Try the new form with a fictional practice child. This is separate from the signed-in child's records.</Text>
    {open ? <FeedingPractice {...props} onClose={() => setOpen(false)} />
      : <BetaButton title="Open fictional feeding practice" secondary onPress={() => setOpen(true)} />}
  </View>;
}

function FeedingPractice({ loadExamples = loadFictionalFeedings,
  timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC", onClose }: Props & { onClose: () => void }) {
  const [records, setRecords] = useState<FictionalFeedingRecord[]>([]);
  const [loading, setLoading] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const sequence = useRef(0);
  const loadGeneration = useRef(0);
  const loadingRef = useRef(false);
  useEffect(() => () => { ++loadGeneration.current; }, []);

  function add(request: ProvisionalFeedingRequest) {
    const entry: FictionalFeedingRecord = { previewId: `fictional-entry-${++sequence.current}`,
      source: "fictional-entry", caregiverLabel: "Fictional practice caregiver", request };
    setRecords(current => [entry, ...current]);
    setMessage("Fictional entry added to this screen only."); setError(null);
  }
  async function showExamples() {
    if (loadingRef.current) return;
    const generation = ++loadGeneration.current;
    loadingRef.current = true; setLoading(true); setError(null); setMessage(null);
    try {
      const examples = await loadExamples();
      if (generation !== loadGeneration.current) return;
      setRecords(current => [...current, ...examples.filter(example => !current.some(record => record.previewId === example.previewId))]);
    } catch {
      if (generation === loadGeneration.current) setError("Fictional examples could not be loaded. Try again.");
    } finally {
      if (generation === loadGeneration.current) { loadingRef.current = false; setLoading(false); }
    }
  }
  return <View style={{ gap: 20 }}>
    <View style={s.notice}>
      <Text style={s.badge}>FICTIONAL PRACTICE · NOT CONNECTED</Text>
      <Text style={s.body}>Use fictional dates, values and notes only. Entries stay in memory and reset when you close practice, leave the profile, or sign out. No care was delivered by these examples.</Text>
    </View>
    <FeedingForm timeZone={timeZone} onAdd={add} />
    {message && <Text accessibilityLiveRegion="polite" style={s.body}>{message}</Text>}
    {error && <Text accessibilityRole="alert" style={s.error}>{error}</Text>}
    <BetaButton title={loading ? "Loading fictional examples…" : "Load fictional examples"} secondary disabled={loading}
      onPress={() => void showExamples()} />
    <BetaButton title="Clear practice history" secondary disabled={loading} onPress={() => {
      setRecords([]); setMessage("Fictional practice history cleared."); setError(null);
    }} />
    <FeedingHistory records={records} loading={loading} />
    <BetaButton title="Close feeding practice (resets entries)" secondary onPress={onClose} />
  </View>;
}