# voucher-service

Internal campaign voucher redemption service.

Clients run promotional campaigns; each campaign has a fixed stock of vouchers.
End users redeem a voucher code via the storefront, which calls this service.

## Running

```
./gradlew bootRun
```

H2 in-memory DB, seeded from `src/main/resources/schema.sql` + `data.sql` on startup.

## Endpoints

| Method | Path | Notes |
|---|---|---|
| POST | `/vouchers/{code}/redeem?userId=...` | Redeem a voucher; `userId` required, non-blank, max 80 chars (else 400) |
| POST | `/vouchers/{code}/void` | Mark a voucher void; voiding a redeemed voucher returns its stock unit |
| GET | `/campaigns/{id}/stats` | Stock + redemption counts (404 if unknown) |
| GET | `/campaigns/by-client/{clientCode}/stats` | Same, per client |

## Per-user redemption limit

Each campaign has `max_redemptions_per_user` (default `2`). A redemption is rejected once the
user already holds that many redeemed vouchers in the campaign; vouchers that were later voided
don't count. Rejections return `result: "FAILED"` with `reason: "USER_LIMIT_REACHED"`.

All failure responses carry a machine-readable `reason` alongside `message`:
`VOUCHER_NOT_FOUND`, `VOUCHER_ALREADY_REDEEMED`, `VOUCHER_VOID`, `CAMPAIGN_INACTIVE`,
`CAMPAIGN_NOT_FOUND`, `CAMPAIGN_OUT_OF_STOCK`, `USER_LIMIT_REACHED`.

## Voiding

Voiding a `REDEEMED` voucher reverses the redemption: the campaign's `remaining_stock` goes up
by one (never above `total_stock`), the redemption row is kept as history with `voided_at` set, and the voucher no longer
counts toward the user's limit. Voiding an `ACTIVE` voucher doesn't change stock. Voiding an
already-`VOID` voucher fails with `VOUCHER_VOID`.

`schema.sql` only covers the in-memory H2 DB. For a persistent database, apply:

```sql
ALTER TABLE campaign ADD COLUMN max_redemptions_per_user INT NOT NULL DEFAULT 2;
ALTER TABLE campaign ADD CONSTRAINT chk_campaign_max_redemptions CHECK (max_redemptions_per_user >= 1);
CREATE INDEX idx_redemption_campaign_user ON redemption (campaign_id, user_id);
ALTER TABLE redemption ADD COLUMN voided_at TIMESTAMP;
```

## Sample data

Campaign 1 (`ACME`, "Raya Flash Deal") — vouchers `RAYA-0001` … `RAYA-0006`
Campaign 2 (`NOVA`, "Merdeka Giveaway") — vouchers `MRDK-0001`, `MRDK-0002`
Campaign 3 (`ACME`) — inactive, no stock

`user-99` already has redemption history on campaign 1.

## Tests

```
./gradlew test
```
