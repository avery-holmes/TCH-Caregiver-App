import { StyleSheet } from "react-native";

export const feedingStyles = StyleSheet.create({
  section: { gap: 16, paddingTop: 20, borderTopWidth: 1, borderTopColor: "#B7C8BC" },
  title: { color: "#263B31", fontSize: 25, fontWeight: "700" },
  subtitle: { color: "#263B31", fontSize: 21, fontWeight: "700" },
  body: { color: "#43584C", fontSize: 17, lineHeight: 25 },
  notice: { padding: 16, gap: 8, backgroundColor: "#FFF0CF", borderRadius: 12 },
  badge: { color: "#634610", fontSize: 14, fontWeight: "800" },
  field: { gap: 6 },
  label: { color: "#263B31", fontSize: 17, fontWeight: "600" },
  input: { minHeight: 50, padding: 12, borderRadius: 10, borderWidth: 1, borderColor: "#74877B",
    backgroundColor: "#FFFFFF", color: "#263B31", fontSize: 18 },
  invalid: { borderColor: "#9C2929", borderWidth: 2 },
  error: { color: "#9C2929", fontSize: 16, lineHeight: 23 },
  card: { gap: 10, padding: 16, borderWidth: 1, borderColor: "#B7C8BC", borderRadius: 12, backgroundColor: "#FFFFFF" },
  toggle: { flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 12, minHeight: 50 },
  toggleLabel: { color: "#263B31", fontSize: 17, flex: 1 },
});