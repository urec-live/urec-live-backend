# Reporting AI answers: testing guide (backend)

Google Play's AI-generated content policy: members must be able to report offensive AI output without
leaving the app, and staff must act on reports. AI answers (the AI tab, Matt) aren't stored on the
server, so a report carries the reported text itself. Branch `feature/report-ai-content` (backend,
app, admin).

## What changed

- **Table `ai_content_reports`** (`AiContentReport`): `source` (`ASSISTANT` = AI tab, `MATT`),
  `reporter_username` (null for a guest), `guest_hash` (a guest's preview credential, hashed as
  `GuestAiService` stores it; for the hourly limit), `reason` (`ReportReason`), `note` ≤ 500, `prompt`
  ≤ 2000, `content` ≤ 4000, `status` (`ReportStatus`: OPEN, then DISMISSED or ACTIONED), `reported_at`,
  `resolved_at`, `resolved_by`, `version` (optimistic lock). Migration:
  `migrations/20261220_ai_content_reports.sql` (ddl-auto creates the table too; run the migration on
  production first so the indexes exist).
- **`POST /api/ai/reports`** `{source, reason, note?, prompt?, content}` → 201. Members send their JWT;
  guests send `X-Guest-Token` (the path is open in `SecurityConfig`, and `AiContentReportController`
  decides which). Neither: 401 `SIGN_IN_REQUIRED`. Unknown guest token: 401 `INVALID_GUEST_TOKEN`
  (503 `AI_PREVIEW_UNAVAILABLE` while guest previews are off). Blank or oversized fields, unknown
  `source`/`reason`: 400. At most 20 reports per member, or per guest credential, per hour: 429
  `TOO_MANY_REPORTS`. A member who also sends a guest token reports as themselves.
- **Admin** (`AdminAiReportController`, `ADMIN` or `ROLE_ADMIN`):
  - `GET /api/admin/ai-reports?status=OPEN|RESOLVED|ALL`: OPEN (default) is oldest first; RESOLVED is
    most recently resolved first; ALL is open, then resolved. Anything else: 400.
  - `GET /api/admin/ai-reports/summary` → `{open}` for the sidebar badge.
  - `POST /api/admin/ai-reports/{id}/resolve`, optional `{outcome: ACTIONED|DISMISSED}` (default
    ACTIONED) → the report. 404 unknown, 409 already resolved (or resolved by another admin at the same
    moment), 400 for `outcome: OPEN`.
- **Account deletion**: `AccountDeletionService` deletes the member's reports and clears
  `resolved_by` where the deleted account was the resolving admin (the report stays).

## Automated tests

```bash
mvn test -Dtest='AiContentReport*,GuestAiIntegrationTest,AccountDeletionApiTest'
```

- `AiContentReportApiIntegrationTest`: a member's report (trimmed text, blank note stored as null), a
  Matt report without a prompt, 401 with no member and no guest (and with a forged JWT), 400 for each
  blank, oversized or unknown field (and the exact limits accepted), the hourly limit, the admin queue
  (oldest first, filters, summary, resolve as ACTIONED or DISMISSED, 409/404/400), 403 for members and
  401 without a token, and account deletion (the member's reports gone, another member's kept, the
  deleted admin cleared from `resolved_by`).
- `AiContentReportGuestTest` (guest previews on; shares `GuestAiIntegrationTest`'s context): a guest's
  report (no username, token stored only as a hash), unknown tokens refused, a per-guest hourly limit,
  and a member with a leftover guest token reporting as themselves.

## Manual test

Backend on a local database (never Neon or production), with `app.guest-ai.enabled=true` for the
guest step.

```bash
BASE=http://127.0.0.1:8080/api
TOKEN=$(curl -s -X POST $BASE/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"<member>","password":"<password>"}' | sed 's/.*"accessToken":"\([^"]*\)".*/\1/')
ADMIN_TOKEN=...   # the same for an admin account

# A member's report: 201
curl -s -X POST $BASE/ai/reports -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"source":"ASSISTANT","reason":"INAPPROPRIATE","note":"rude","prompt":"How do I squat?","content":"A rude answer"}'

# No sign-in: 401; blank content: 400
curl -s -o /dev/null -w '%{http_code}\n' -X POST $BASE/ai/reports -H 'Content-Type: application/json' \
  -d '{"source":"ASSISTANT","reason":"SPAM","content":"x"}'
curl -s -o /dev/null -w '%{http_code}\n' -X POST $BASE/ai/reports -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"source":"ASSISTANT","reason":"SPAM","content":"  "}'

# A guest's report: 201
GUEST=$(curl -s -X POST $BASE/guest/ai/session | sed 's/.*"token":"\([^"]*\)".*/\1/')
curl -s -X POST $BASE/ai/reports -H "X-Guest-Token: $GUEST" -H 'Content-Type: application/json' \
  -d '{"source":"ASSISTANT","reason":"OTHER","content":"A preview answer"}'

# The queue, then resolve one
curl -s "$BASE/admin/ai-reports" -H "Authorization: Bearer $ADMIN_TOKEN"
curl -s -X POST $BASE/admin/ai-reports/<id>/resolve -H "Authorization: Bearer $ADMIN_TOKEN"
curl -s "$BASE/admin/ai-reports?status=RESOLVED" -H "Authorization: Bearer $ADMIN_TOKEN"
```

Account deletion: file a report as a throwaway account, delete it (app Settings → Delete account), and
check `select count(*) from ai_content_reports where reporter_username = '<name>';` is 0.
