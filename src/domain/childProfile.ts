export type CaregiverAccount = { id: string; email: string; displayName: string };
export type CareCircleRole = "OWNER" | "CONTRIBUTOR" | "VIEWER";
export type CareCircleMember = { caregiverId: string; displayName: string; role: CareCircleRole };
export type CareCircleInvitation = {
  id: string; recipientEmail: string; role: Exclude<CareCircleRole, "OWNER">;
  expiresAt: string; status: "PENDING" | "ACCEPTED" | "REVOKED" | "EXPIRED";
};
export type IssuedInvitation = { id: string; token: string; expiresAt: string };

export type ChildDetails = {
  displayName: string;
  birthDate: string | null;
  timeZone: string;
  careSummary: string;
};

export type ChildProfile = ChildDetails & {
  id: string;
  revision: number;
  hasPhoto: boolean;
  role: CareCircleRole;
};
