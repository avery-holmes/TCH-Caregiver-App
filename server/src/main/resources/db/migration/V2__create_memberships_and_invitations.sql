-- One care circle per child. owner_id remains the original creation/one-owned-child
-- constraint; authorization comes exclusively from active memberships.
CREATE TABLE care_circle_membership (
    child_id UUID NOT NULL REFERENCES child_profile(id) ON DELETE CASCADE,
    caregiver_id UUID NOT NULL REFERENCES caregiver_account(id),
    role VARCHAR(11) NOT NULL CHECK (role IN ('OWNER', 'CONTRIBUTOR', 'VIEWER')),
    joined_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (child_id, caregiver_id)
);
CREATE INDEX membership_caregiver_idx ON care_circle_membership(caregiver_id);

INSERT INTO care_circle_membership (child_id, caregiver_id, role, joined_at)
SELECT id, owner_id, 'OWNER', updated_at FROM child_profile;

CREATE TABLE care_circle_invitation (
    id UUID PRIMARY KEY,
    child_id UUID NOT NULL REFERENCES child_profile(id) ON DELETE CASCADE,
    recipient_id UUID NOT NULL REFERENCES caregiver_account(id),
    invited_by UUID NOT NULL REFERENCES caregiver_account(id),
    role VARCHAR(11) NOT NULL CHECK (role IN ('CONTRIBUTOR', 'VIEWER')),
    token_hash CHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    accepted_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    CHECK (expires_at > created_at),
    CHECK (accepted_at IS NULL OR revoked_at IS NULL)
);
CREATE INDEX invitation_child_idx ON care_circle_invitation(child_id);
