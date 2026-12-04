# Task 08 implementation status

08.02A — additive V21 foundation. Preserve closed managed draft history and import FKs, add snapshot/seal/distribution tables and reverse index; guard sealed membership and historical draft edits. Managed activation deliberately blocked until validation, rights and public projections ship together. Existing unsealed legacy V2 behavior retained temporarily for compatibility; not a production rights policy. No new API enabled. V21 upgrade test uses synthetic data and existing migration tests now expect V21. No real dataset, no migration run on operator database. CI pending on new head.

Next: 08.02B validation/digest/rights, atomic publish/rollback + public visibility and full draft copy, legacy fixture policy; then 08.03–08.08. Existing draft version created as draft-UUID on first level creation; before publishing define explicit final version assignment on unsealed draft (design clarification needed, no existing version changed here).
