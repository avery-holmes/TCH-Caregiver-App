import { Text, TextInput, View, type TextInputProps } from "react-native";
import { feedingStyles as s } from "./feedingStyles";

type Props = TextInputProps & { label: string; error?: string };
export function FeedingField({ label, error, style, ...input }: Props) {
  return <View style={s.field}>
    <Text style={s.label}>{label}</Text>
    <TextInput {...input} accessibilityLabel={label} accessibilityHint={error}
      style={[s.input, style, error && s.invalid]} />
    {error && <Text accessibilityRole="alert" style={s.error}>{error}</Text>}
  </View>;
}