# Utunzaji wa data (data care) — BaronixTZ

Owner, 2026-12-07: keep the database small and the Railway bill under control as branches grow.

## What runs by itself
| What | When | Notes |
|---|---|---|
| Housekeeping (`HousekeepingService`) | every night 02:15 | table calls 30 d, table orders 90 d, feedback 180 d, notices 90 d, SMS records 180 d, replay records 30 d, push tokens 60 d, quiz answers 30 d, store movements 400 d. Never business records. |
| Errors / audit (`ErrorLogCleanupJob`) | every night 01:30 | days set in Settings > Config |
| Archive old records (`DataCareService.monthly`) | 1st of the month 03:00 | **only when "auto archive" is on** in Hifadhi; records older than *live months* (default 12) |
| Unpaid branch (`DataCareService.unpaid`) | every night 03:30 | with auto archive on: a branch unpaid N months (default 3) is archived; **a branch that paid again is always restored** |

## The archive
- Goes: paid/closed bills with their lines, reports, payments, voids, transfers, refunds, discounts, offers; staff orders; stock adjustments, stock takes, receipts, cuts; closed shifts; decided spend requests.
- Stays live always: unpaid bills, income/expense pots, cash-ups, commission, staff losses, debts, suppliers, purchases, products, staff, users.
- Order: every row is written to `archive/<branch>/<cutoff>-<id>.jsonl.gz` (S3 when set, else the disk) and counted → day/item/staff totals saved in `archive_day_totals` → rows deleted in one transaction; a count mismatch deletes nothing.
- Restore: Hifadhi > Archive > Rudisha (or automatically when an unpaid branch pays).
- Old periods: Hifadhi > Ripoti za zamani (from `archive_day_totals`).

## Cheap file storage (S3-compatible, e.g. Cloudflare R2)
Set on the backend service, then redeploy:
```
FILES_S3_ENDPOINT=https://<account-id>.r2.cloudflarestorage.com
FILES_S3_BUCKET=baronix-files
FILES_S3_KEY=<access key id>
FILES_S3_SECRET=<secret access key>
FILES_S3_REGION=auto
```
New archive files and staff photos then go there; files already on the disk are still read from the disk.
The owner creates the R2 account and the key; keys are never put in git.

## Moving the database off Railway (when there are thousands of branches)
1. Rent a server (e.g. Hetzner, 16–64 GB RAM) and install PostgreSQL 17; or a managed PostgreSQL.
2. Stop writes for a few minutes (maintenance window at night).
3. `pg_dump -Fc "$OLD_DATABASE_URL" > baronix.dump`
4. `pg_restore --no-owner -d "$NEW_DATABASE_URL" baronix.dump`
5. On the Railway backend set `DB_HOST / DB_PORT / DB_NAME / DB_USER / DB_PASSWORD` (or the datasource URL) to the new database; redeploy.
6. Check sign-in, a sale and a report; keep the old database a week as the way back.
Nothing in the code is tied to Railway: the backend reads its database and folders from environment variables.
