import { Text, View } from "react-native";

/** Matches the existing care-dashboard wordmark without changing dashboard behavior. */
export function TchBrand() {
  return <View style={{ flexDirection: "row", alignItems: "center", gap: 12, marginBottom: 6 }}>
    <View accessibilityElementsHidden importantForAccessibility="no-hide-descendants"
      style={{ width: 44, height: 44, borderRadius: 15, backgroundColor: "#173D30", alignItems: "center", justifyContent: "center" }}>
      <Text style={{ color: "white", fontSize: 27 }}>♡</Text>
      <View style={{ position: "absolute", right: 5, top: 5, width: 9, height: 9, borderRadius: 5, backgroundColor: "#B8A7E5" }} />
    </View>
    <View style={{ flex: 1 }}>
      <Text accessibilityRole="header" style={{ color: "#173D30", fontSize: 25, fontWeight: "900", letterSpacing: -0.7 }}>TCH</Text>
      <Text style={{ color: "#68736C", fontSize: 13, lineHeight: 18 }}>Technology for Caregivers at Home</Text>
    </View>
  </View>;
}
