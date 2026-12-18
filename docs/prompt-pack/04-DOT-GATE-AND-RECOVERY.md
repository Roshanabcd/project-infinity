# Project Infinity | Part 04: Enforce implementation, QA and owner approval

Use the persistent approved ledger before any action. For the one eligible micro-task, establish baseline, bound file scope, implement minimal changes, run relevant tests, build candidate APK where runtime changes warrant it, record exact commit or immutable source export hash and APK SHA-256, and write INFINITY_HANDOFF.md. Generate a concise Dot prompt containing task ID, exact artifacts, acceptance steps, regression checks, known limitations and physical test requirements. Doc-only tasks need a revision/hash, not a new APK.

Stop at CANDIDATE_READY. Dot must independently test the exact candidate; AI Studio self-tests are not Dot approval. On FAIL, repair only the cited defect then issue a new candidate; prior PASS cannot transfer to altered bytes. BLOCKED/NOT_TESTED is not PASS. Physical checks stay pending until genuinely observed. Record Dot's returned evidence and verdict. Only exact PASS plus Roshan's explicit Continue changes status to OWNER_ACCEPTED and unlocks the next task. If Continue arrives without current PASS, request the report, do not implement.

If context is lost, reload ledger and artifacts, reconcile candidate hashes and resume; never restart completed work. Test this protocol using simulated records clearly labeled fixtures. Stop for Dot.
