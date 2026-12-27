# JavaFX regression implementation plan

Goal: test existing phases 1–4A through real TestFX interactions and a real isolated backend.
Spec: user request in this session, 2026-11-23. No phase 4B features.

Architecture: production module stays unchanged; opt-in ui-it profile compiles
src/ui-test/java and executes Failsafe sequentially. TestFX 4.0.18, Monocle
21.0.2, existing JavaFX 21.0.6, JDK 21. First prove compatibility on this host.
Test-only dependencies must not enter production artifacts.

- [x] 1. Open access view headlessly, interact with empty login and assert message.
      Verify discovery, versions and effective configuration. If incompatible,
      report exact blocking error before changing JavaFX or using alternatives.
- [x] 2. Own disposable PostgreSQL/backend lifecycle, migrate current schema,
      generate per-scenario fixtures and check HTTP readiness. No production
      database, DPAPI, clipboard, port 8080, unknown processes or setup endpoints.
- [x] 3. Add independent conversation, moderation, administration, vote/search,
      profile and resilience tests. Actions under test are clicks/typing;
      fixture provisioning can use SQL/HTTP. Bounded condition waits propagate
      asynchronous errors; failures save sanitized headless evidence.
- [x] 4. Run minimal then full ui-it verify and normal tests, check discovery,
      skipped counts and cleanup. Record Correct/Fail/Pending by test and commit
      only own changes without push.

Native design acceptance, native DPI, Windows installer and delayed responses
remain manual/pending. Limiting to 50 cards does not solve N+1 or virtualization.
Review focus: modal focus, multiple independent cookies/windows, session loss,
destructive cleanup ownership, secret-free screenshots and logs.
