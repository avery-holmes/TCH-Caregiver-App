import type { ReactNode } from "react";
import { Text, View } from "react-native";
import { SafeAreaView } from "react-native-safe-area-context";

/** Milestone A: the existing local walkthrough, without account/network entry points. */
export function OfflineDemoEntry({ children }: { children: ReactNode }) {
  return <SafeAreaView edges={["top"]} style={{ flex: 1, backgroundColor: "#F5F2EA" }}>
    <View style={{ paddingHorizontal: 16, paddingVertical: 8, backgroundColor: "#E7EEE8", gap: 3 }}>
      <Text style={{ color: "#1F6D55", fontWeight: "700", fontSize: 14 }}>FICTIONAL DEMO · ON THIS DEVICE</Text>
      <Text style={{ color: "#43584C", fontSize: 14 }}>Use fictional information only. Records are not shared between devices.</Text>
    </View>
    <View style={{ flex: 1 }}>{children}</View>
  </SafeAreaView>;
}
