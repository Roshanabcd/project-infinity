# Project Infinity | Part 01: Inventory every existing file and capability

Read all project documentation, source directories, build scripts, native modules, tests, manifests, assets, configuration, save schemas, integrations, and version history available to you. Capture exact revision/version and dirty workspace status. Use the actual project tree, not guessed paths.

Generate INFINITY_FILE_INVENTORY.md or extend the equivalent existing document: list every tracked source/config/test/asset/document file by relative path, purpose, module, dependency, feature IDs and status. Register generated/cache/vendor directories separately (manifest or deterministic listing where feasible), and record inaccessible paths and coverage gaps. Do not expose secrets or credential values.

Generate INFINITY_CAPABILITIES.md mapping observable player actions and supporting subsystems to files, entry points, tests and evidence. Mark each implemented-unverified, verified, partial, missing, broken, blocked, or unknown. Inventory all existing roadmap items including the 11 integrations. Detect stubs, disconnected UI and fake success behavior. Do not edit runtime code.

Acceptance: all accessible paths are classified, unknowns are explicit, and Dot can rerun the inventory and sample mappings. Stop for Dot.
