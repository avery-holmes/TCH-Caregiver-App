import { useEffect, useRef, useState } from "react";
import { ActivityIndicator, Text, TextInput, View } from "react-native";
import { BetaApi } from "@/data/api/betaApi";
import type { CareCircleMember, CareCircleInvitation, ChildProfile, IssuedInvitation } from "@/domain/childProfile";
import { BetaButton } from "./BetaButton";
import { betaStyles as s } from "./betaStyles";

type Props = { api: BetaApi; child: ChildProfile; onChanged: () => Promise<void>; onFailure: (error: unknown) => void };
export function CareCirclePanel(props: Props) {
  const [open, setOpen] = useState(false);
  return <View style={{ gap: 12 }}>
    <BetaButton title={open ? "Close care circle" : "View care circle"} secondary onPress={() => setOpen(!open)} />
    {open && <CareCircleContents {...props} />}
  </View>;
}

function CareCircleContents({ api, child, onChanged, onFailure }: Props) {
  const [members, setMembers] = useState<CareCircleMember[] | null>(null);
  const [invitations, setInvitations] = useState<CareCircleInvitation[]>([]);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [email, setEmail] = useState("");
  const [role, setRole] = useState<"CONTRIBUTOR" | "VIEWER">("CONTRIBUTOR");
  const [issued, setIssued] = useState<IssuedInvitation | null>(null);
  const owner = child.role === "OWNER";
  const activeMutation = useRef(true);
  useEffect(() => { activeMutation.current = true; return () => { activeMutation.current = false; }; }, []);
  useEffect(() => {
    let active = true;
    setLoading(true); setError(null); setMembers(null); setIssued(null);
    void Promise.all([api.members(child.id), owner ? api.invitations(child.id) : Promise.resolve([])])
      .then(([people, invites]) => { if (active) { setMembers(people); setInvitations(invites); } })
      .catch(failure => { if (active) { setError(failure.message); onFailure(failure); } })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [api, child.id, owner, attempt, onFailure]);

  async function mutate(task: () => Promise<void>) {
    if (busy) return;
    setBusy(true); setError(null);
    try { await task(); if (!activeMutation.current) return; await onChanged(); if (activeMutation.current) setAttempt(value => value + 1); }
    catch (failure) { if (activeMutation.current) { setError(failure instanceof Error ? failure.message : "Sharing could not be updated. Reload and try again."); onFailure(failure); } }
    finally { if (activeMutation.current) setBusy(false); }
  }
  async function issue() {
    if (busy || !email.trim()) return;
    setBusy(true); setError(null); setIssued(null);
    try {
      const invitation = await api.invite(child.id, email, role);
      if (!activeMutation.current) return;
      setIssued(invitation); setEmail("");
      const updatedInvitations = await api.invitations(child.id);
      if (activeMutation.current) setInvitations(updatedInvitations);
    } catch (failure) { if (activeMutation.current) { setError(failure instanceof Error ? failure.message : "Invitation failed. Try again."); onFailure(failure); } }
    finally { if (activeMutation.current) setBusy(false); }
  }
  return <View style={{ gap: 12 }}>
    <Text style={s.label}>Care circle</Text>
    {loading && <ActivityIndicator accessibilityLabel="Loading care circle" />}
    {error && <><Text accessibilityRole="alert" style={s.error}>{error}</Text>
      <BetaButton title="Reload care circle" secondary disabled={busy || loading} onPress={() => setAttempt(value => value + 1)} /></>}
    {!owner && <Text style={s.body}>Your role is {child.role.toLowerCase()}. Only an owner can change this profile, photo or care circle.</Text>}
    {members?.map(member => <View key={member.caregiverId} style={{ gap: 8 }}>
      <Text style={s.body}>{member.displayName} · {member.role.toLowerCase()}</Text>
      {owner && <>
        {(["VIEWER", "CONTRIBUTOR", "OWNER"] as const).filter(next => next !== member.role).map(next =>
          <BetaButton key={next} title={`Make ${member.displayName} ${next.toLowerCase()}`} secondary disabled={busy || loading}
            onPress={() => void mutate(() => api.changeMemberRole(child.id, member.caregiverId, next))} />)}
        <BetaButton title={`Remove ${member.displayName} from care circle`} secondary disabled={busy || loading}
          onPress={() => void mutate(() => api.removeMember(child.id, member.caregiverId))} />
      </>}
    </View>)}
    {owner && members && <>
      <Text style={s.label}>Invite an existing test account</Text>
      <Text style={s.body}>Use fictional accounts only. Confirm the registered recipient account before sharing a token. Account binding does not verify their email or legal authority.</Text>
      <TextInput accessibilityLabel="Invitation recipient email" value={email} onChangeText={setEmail} autoCapitalize="none"
        autoCorrect={false} keyboardType="email-address" editable={!busy} style={s.input} placeholder="Fictional recipient email" />
      <Text style={s.body}>Invitation role: {role.toLowerCase()}</Text>
      <BetaButton title="Invite as contributor" secondary disabled={busy || role === "CONTRIBUTOR"} onPress={() => setRole("CONTRIBUTOR")} />
      <BetaButton title="Invite as viewer" secondary disabled={busy || role === "VIEWER"} onPress={() => setRole("VIEWER")} />
      <BetaButton title={busy ? "Updating sharing…" : "Create invitation token"} disabled={busy || !email.trim()} onPress={() => void issue()} />
      {issued && <View style={s.notice}>
        <Text style={s.label}>Invitation token — shown once</Text>
        <Text selectable style={s.body}>{issued.token}</Text>
        <Text style={s.body}>Expires: {issued.expiresAt}. Deliver privately to the invited test account. Closing this panel clears the displayed token.</Text>
        <BetaButton title="Hide invitation token" secondary onPress={() => setIssued(null)} />
      </View>}
      {invitations.map(invitation => <View key={invitation.id} style={{ gap: 8 }}>
        <Text style={s.body}>{invitation.recipientEmail} · {invitation.role.toLowerCase()} · {invitation.status.toLowerCase()}</Text>
        {invitation.status === "PENDING" && <BetaButton title={`Revoke invitation for ${invitation.recipientEmail}`} secondary disabled={busy}
          onPress={() => void mutate(() => api.revokeInvitation(child.id, invitation.id))} />}
      </View>)}
    </>}
  </View>;
}
