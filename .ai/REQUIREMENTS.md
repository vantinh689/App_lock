# Scope and evidence

The requested collaboration system must preserve repository context across providers, coordinate ownership, record truthful checkpoints and outcomes, support ten local operations, and leave application logic intact. Acceptance is tracked in MEM-001.

## Observed behavior to preserve unless explicitly changed

- AppLockMvp separates temporary Kid Mode restrictions from saved locks (8b29d1b, KidModePolicyTest). Options include TikTok, harmful web, short videos, installs and games (ToggleKidModeUseCase).
- Timed app locks and Kid Mode deadlines are distinct (TimedLockTest and KidModeTimerTest). The latter covers expired restart, cancellation, replacement and option preservation. See 337823d for policy refresh.
- Multi-window and recents handling, URL matching, unlock sessions and anti-tamper logic have dedicated tests under applock-mvp/app/src/test. Device coverage is unknown.
- Root KidGuard has time windows and quotas, domain matching and PIN tests under app/src/test.

These are source-derived expectations, not a complete product specification. Record new approved scope with its source and task ID. Verify conflicts with the owner before changing behavior.
