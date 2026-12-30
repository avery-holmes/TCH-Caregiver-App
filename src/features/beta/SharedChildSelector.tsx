import { Text, View } from "react-native";
import type { ChildProfile } from "@/domain/childProfile";
import { BetaButton } from "./BetaButton";
import { betaStyles as s } from "./betaStyles";

export function SharedChildSelector({ children, selectedId, disabled, onSelect }: {
  children: ChildProfile[]; selectedId: string | undefined; disabled: boolean; onSelect: (id: string) => void;
}) {
  if (children.length < 2) return null;
  return <View style={{ gap: 10 }}>
    <Text style={s.label}>Your shared children</Text>
    {children.map(child => <BetaButton key={child.id} secondary disabled={disabled || selectedId === child.id}
      title={`${selectedId === child.id ? "Selected: " : "Open: "}${child.displayName} (${child.role.toLowerCase()})`}
      onPress={() => onSelect(child.id)} />)}
  </View>;
}
