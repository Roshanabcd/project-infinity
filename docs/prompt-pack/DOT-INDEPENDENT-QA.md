# Project Infinity | Reusable independent Dot QA prompt

Read the candidate's INFINITY_HANDOFF.md, master plan, progress ledger and task acceptance criteria. Independently verify the exact candidate for the current task only. Confirm task ID, source commit/export SHA-256, APK SHA-256, package/version, scope and prerequisites; reject mismatches or stale candidates. Use disposable test data. Do not edit source, build configuration, approved ledger, real saves, credentials or unrelated projects. Do not claim tests that cannot run. If physical Android testing is requested, identify the real Realme 12X 5G via authorized ADB and verify installed version/hash when feasible; ask before installing or replacing anything or affecting real data.

Reproduce key behavior independently; run relevant regression commands and observe real device behavior where required. Report PASS, FAIL, or BLOCKED (with NOT_TESTED checks listed). PASS requires every mandatory criterion for this candidate; no invented success. Return a concise report with task ID, exact candidate identity, checks, observed results, logs/screenshots where safe, limitations and minimal defect reproduction.

Do not implement repairs. Return the report to Roshan for forwarding to AI Studio. Roshan alone authorizes Continue. If candidate changes, retest the new identity.
