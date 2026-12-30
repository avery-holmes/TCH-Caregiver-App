import { useEffect, useRef, useState } from "react";
import { Text, TextInput, View } from "react-native";
import { BetaApi } from "@/data/api/betaApi";
import { BetaButton } from "./BetaButton";
import { betaStyles as s } from "./betaStyles";

export function InvitationAcceptance({ api, onAccepted, onFailure }: {
  api: BetaApi; onAccepted: () => Promise<void>; onFailure: (error: unknown) => void;
}) {
  const [token, setToken] = useState("");
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [accepted, setAccepted] = useState(false);
  const active = useRef(true);
  useEffect(() => { active.current = true; return () => { active.current = false; }; }, []);
  async function accept() {
    if (busy || !token.trim()) return;
    setBusy(true); setError(null);
    try {
      await api.acceptInvitation(token.trim());
      if (!active.current) return;
      setToken(""); setAccepted(true);
      await onAccepted();
    } catch (failure) {
      if (!active.current) return;
      setError(failure instanceof Error ? failure.message : "The invitation could not be accepted. Try again."); onFailure(failure);
    } finally { if (active.current) setBusy(false); }
  }
  return <View style={{ gap: 12 }}>
    {!open ? <BetaButton title="Accept a child-sharing invitation" secondary onPress={() => setOpen(true)} /> : <>
      <Text style={s.label}>Join a shared child</Text>
      <Text style={s.body}>For synthetic testing, enter the token shared by the owner. You must be signed into the exact account they invited. Tokens expire after 24 hours.</Text>
      {!accepted && <>
        <Text style={s.label}>Invitation token</Text>
        <TextInput accessibilityLabel="Invitation token" value={token} onChangeText={setToken} autoCapitalize="none"
          autoCorrect={false} editable={!busy} style={s.input} placeholder="Enter the invitation token" />
        <BetaButton title={busy ? "Accepting invitation…" : "Accept invitation"} disabled={busy || !token.trim()} onPress={() => void accept()} />
      </>}
      {accepted && <>
        <Text style={s.body}>Invitation accepted. Reload shared children if the profile has not appeared.</Text>
        <BetaButton title="Reload shared children after accepting" secondary disabled={busy} onPress={() => {
          setBusy(true); setError(null);
          void onAccepted().catch(failure => { if (active.current) { setError("Could not reload shared children. Try again."); onFailure(failure); } })
            .finally(() => { if (active.current) setBusy(false); });
        }} />
      </>}
      {error && <Text accessibilityRole="alert" style={s.error}>{error}</Text>}
      <BetaButton title="Close invitation entry" secondary disabled={busy} onPress={() => { setOpen(false); setToken(""); setError(null); setAccepted(false); }} />
    </>}
  </View>;
}
