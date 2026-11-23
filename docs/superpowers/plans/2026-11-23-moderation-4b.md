# Phase 4B implementation plan — 2026-11-23

Scope authorized: operational moderation only, preserve phases 1–4A and native
visual acceptance limits. No local migration, purge, publication or push.

1. Backend: additive V10, report cursor/filter query with pre-pagination authorization;
   serialize report resolution, recognize exact retries, preserve atomic hiding,
   no resurrection of hidden/deleted content. Reuse V7 memberships/admin policy.
   Test pagination, privacy, concurrency, idempotency and active-session revocation.
2. Client: paginated moderation view, status filter, explicit refresh/conflict message;
   extend isolated TestFX scenarios using actual clicks. Preserve current controls.
3. Document access and retention inventory/proposal, accepted regression evidence,
   local database locale pending, no native visual acceptance. Review changes.
4. Run targeted backend/UI then full backend and root ui-it regression; check cleanup,
   normal tests, commits on existing branch only. Record actual results and gaps.

Ruling: only community ADMIN can suspend/reactivate MEMBER, MODERATOR or ADMIN;
last active administrator protection remains mandatory. MODERATOR cannot change
memberships. This reuses the implemented authorization model.
Ruling: retain existing report-list compatibility while adding opt-in page contract
on the same endpoint. No new preparation endpoints or production test credentials.
Ruling: same actor/action/note retries succeed without extra audit; conflicting
resolutions return 409. Already-hidden/deleted targets can be resolved without
new hide events. Preservation is indefinite in code until team decides retention;
this is not a claim that indefinite retention is an approved policy.

Execution complete: backend targeted5/full32 integration plus3unit passed;
UI targeted1/full13 plus3client unit passed, no skips/failures/errors. Native
visual acceptance and local locale/update remain pending. Review corrected
terminal-history redaction; initial SQL CASE syntax fixed before successful
migration runs. Owned resources cleaned; no push or local database migration.
Code commits:3672b94 backend,7244992 client/regression. Evidence and limitations
in backend/PHASE4B-QUICKSTART.md; implementation restricted to4B.
