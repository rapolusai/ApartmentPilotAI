-- Owner decision (2026-12-24): any Admin or Treasurer may approve any maintenance payment, including one they
-- submitted themselves. Such approvals are shown as "Self-approved" (reviewed_by = submitted_by) on the receipt
-- and in the audit log instead of being refused. This drops the V12 defence-in-depth check; V12 stays unedited.
ALTER TABLE ap_payment DROP CONSTRAINT IF EXISTS ap_payment_approver_not_submitter;
