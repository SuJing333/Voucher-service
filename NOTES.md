# NOTES

## What I changed and why

**Per-user redemption limit** (`5c405ee`, hardened in `60f630f`)
- New column `campaign.max_redemptions_per_user`, `NOT NULL DEFAULT 2`, `CHECK >= 1`. Existing campaigns get 2 without a data migration.
- A redemption is rejected with `reason: USER_LIMIT_REACHED` once the user already holds that many vouchers in the campaign that are still `REDEEMED`. Vouchers that were voided after redemption don't count, because a void reverses the redemption.
- **Concurrency.** `redeem` had no transaction, so it was check-then-act. Two parallel requests could both pass a "count < limit" check, and this already affected stock and could redeem the same code twice. Redeem now runs in one transaction and takes a pessimistic row lock on the campaign. The voucher is re-read after the lock. The transaction is pinned to READ COMMITTED: under REPEATABLE READ (MySQL's default), the re-reads would see the snapshot from before the lock.
- The audit HTTP call moved to after the commit, so a slow audit server can't hold the lock.
- Every failure now carries a machine-readable `reason` next to `message`. It's still HTTP 200 with `result: "FAILED"`, so the storefront contract doesn't break.
- Added an index on `redemption(campaign_id, user_id)` for the count query.

**Void** (`5c405ee`)
- Voiding a `REDEEMED` voucher left stock consumed and the redemption row unchanged. It now gives the stock unit back (never above `total_stock`), stamps `redemption.voided_at`, and takes the same campaign lock as redeem.
- Voiding a voucher that's already `VOID` is rejected.

**Stats and missing records** (`5c405ee`)
- `findById(...).get()` turned a missing campaign into a 500. Stats now return 404, and redeem/void return `CAMPAIGN_NOT_FOUND`.
- Stats ran one query per voucher. They now run one voucher query per campaign.
- `redeemedCount` no longer includes voided vouchers.

**Input validation** (`efec4e6`)
- `userId` must be non-blank and at most 80 characters (the column size), otherwise the request gets a 400. Before this, a blank ID could redeem, and a long one failed in the DB.

**Tests**
- Existing tests shared one H2 database and didn't roll back, so results depended on run order. All test classes now roll back per test.
- Added tests for the limit, void, stats and validation: 27 tests, all passing.
- I also checked concurrency by hand against the running app: parallel redemptions by one user, and the same code redeemed twice.

## Noticed but deliberately not changed

- **Hardcoded audit API key** (`AuditClient.java`). This is the most serious issue in the repo. It's already in git history, so moving it to config isn't enough: it has to be rotated, and that needs whoever owns the audit service. Out of scope for this task. The audit call also has no timeout.
- **No auth or audit on void.** The service has no auth layer to plug into. `AuditClient` only defines a redemption event, and I don't know the audit API's format for other events.
- **No unique constraint on `voucher.code`, no foreign keys.** Adding them safely means first checking production data for duplicates and orphans.
- **Inconsistent seed stock.** Campaign 1 has `remaining_stock = total_stock` despite past redemptions. I capped the stock restore on void instead of editing the data, because the correct value is a business call. Production data may have the same mismatch.
- **No migration tool.** `schema.sql` drops and recreates the tables. I added the `ALTER` statements to the README rather than bringing in Flyway as part of a feature change.
- **No endpoint to set a campaign's limit.** No other campaign fields are editable through the API either, so the limit is set in the DB like everything else.
- **One campaign lock per redemption.** Redemptions within a campaign now run one at a time. I accepted that for correctness at the current scale.

## Next, with another day

1. Rotate the audit key, load it from config or a secret store, and add timeouts to the audit call.
2. Introduce Flyway and turn the README `ALTER`s into a versioned migration.
3. Audit the data, then add a unique constraint on `voucher.code` and foreign keys.
4. Add auth for `void`. Also look at `redeem`: `userId` is currently whatever the storefront sends.
5. An automated concurrency test with real parallel threads. Today that's only verified by hand.
6. Load-test a busy campaign. If the lock becomes a bottleneck, replace it with a conditional `UPDATE ... WHERE remaining_stock > 0`.
7. Reconcile `remaining_stock` against actual redemptions.

## Reflection

**What did I get wrong first, and how did I notice?**
I was new to Spring Boot, so most of my early mistakes were about running and testing the service rather than the code itself.
- I expected a web page at localhost. When the app started I asked for "the link", thinking I could open it in the browser and click through. It's a REST API, so only the GET stats endpoints work in a browser; redeem and void are POST requests, which I had to send with curl. I was also briefly confused when HTTP/1.1 200 suddenly appeared in the output. That turned out to be the -i flag showing the status line, not a change in the app.
- I thought bootRun was stuck. The terminal showed 80% EXECUTING with the timer passing an hour. That's normal: bootRun keeps running because it is the server. I learned to look for the Started CampaignApplication line and to test from a second terminal.
- I tested against an old server. After adding userId validation, a blank userId still didn't return 400. It came back VOUCHER_ALREADY_REDEEMED. The old bootRun from before the change was still running on port 8080, so I was hitting old code. After restarting, the same request returned 400. Now I restart and check the startup time before trusting a manual test.

**Which AI suggestion did I reject, and why?**
The AI recommended counting all redemptions toward the limit, voided ones included, because it's simpler and harder to abuse. I rejected that: a void reverses the redemption, so the user shouldn't lose a slot over it. That choice is also why void had to be fixed properly (stock restore, `voided_at`). I also didn't take its suggestion to either fix all the pre-existing issues or only flag them. I had them flagged first and then picked which to fix.

**What took longest?**
Getting the project running on my machine. I hadn't used Java or Spring Boot before, and Java wasn't installed. After installing JDK 17 with Homebrew, ./gradlew test still said "Unable to locate a Java Runtime" in my open terminal. The install had added JAVA_HOME to ~/.zshrc, but that terminal was opened before, so it never loaded it. Running source ~/.zshrc fixed the terminal, and I linked the JDK into /Library/Java/JavaVirtualMachines so macOS and IntelliJ could find it too.
After that, learning how to actually exercise the service took time: understanding that it's an API rather than a web page, using curl for the POST endpoints, and getting into the habit of restarting bootRun after each change.