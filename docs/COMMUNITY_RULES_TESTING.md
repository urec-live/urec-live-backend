# Testing: community rules acceptance

Branch `feature/community-rules` (backend and app). Google Play's user-generated content policy: members must agree to rules that say what isn't allowed before they can post.

## What changed

- **`users.community_rules_version`** (Integer, null until the member agrees). Migration: `migrations/20261220_community_rules.sql` (`ddl-auto=update` adds the same column).
- **`CommunityRulesService.CURRENT_VERSION = 1`.** It must match `RULES_VERSION` in the app's `privacy-site/build.py`. Bumping both makes every member agree again before their next post.
- **Registration.** `POST /api/auth/register` needs `"acceptedCommunityRulesVersion": 1`; anything else is a 400 `{"error": "Agree to the community rules to create an account."}` and no account is made.
- **Auth responses** (register, login, refresh, Google) carry `communityRulesVersion` (null when not agreed).
- **`GET /api/users/me/community-rules`** → `{acceptedVersion, currentVersion, accepted}`.
- **`POST /api/users/me/community-rules {"version": 1}`** → the same body. Any other version (or none) → 400. Both need a signed-in member (401 without).
- **Enforcement.** Until the member has agreed to the current version:
  - community and DM sends (STOMP, and workout-friend nudges, which send a DM) are refused through the same path as filtered sends: `{clientId, code: "COMMUNITY_RULES_REQUIRED", message}` on `/user/queue/errors`, nothing saved or broadcast;
  - `POST /api/messaging/media` answers **403** `{"code": "COMMUNITY_RULES_REQUIRED", "error": "…"}` and stores nothing.
  - Reading chat (history, conversations), reactions, reports and blocks still work.
- **Google sign-in** creates accounts without a form, so they start with no version and meet the rules sheet in chat.

## Rollout order

App builds from before this change don't send `acceptedCommunityRulesVersion`, so they can't register once this backend is deployed (they get the 400 above). Release the app first, or deploy both together. Existing members aren't affected until they post, when the app's rules sheet asks them to agree. Older app builds without the sheet show those sends as failed.

Run the migration on the production database before (or with) the deploy:

```sql
ALTER TABLE users ADD COLUMN IF NOT EXISTS community_rules_version INTEGER;
```

## 1. Automated tests

Run in a shell that hasn't loaded `.env` (its datasource variables override the H2 test profile):

```bash
mvn test -Dtest='CommunityRules*'
mvn clean test
```

| Test | Covers |
|---|---|
| `CommunityRulesApiIntegrationTest` (8) | Registration without the current version (missing, 0, 2, not a number) is a 400 and makes no account; with it, 201 and the version comes back from register, login and refresh. An old account (null) sees `accepted: false`; only version 1 is accepted (0, 2, -1, missing → 400). The endpoints need a token. Community and DM sends are refused with `COMMUNITY_RULES_REQUIRED` and the sender's clientId, nothing saved, and the same sends work after agreeing. A member on an old version (0) is refused again. Photo uploads are a 403 with the code until they agree, then 201. Reading chat needs no agreement. |
| `CommunityRulesServiceTest` (5) | The version check, the refusal code and status, `accept` saving only the current version, a new Google account starting without a version (and a linked one keeping its own), and `ChatMessageService` checking the rules before anything else. |

`ApiIntegrationTestSupport.tokenFor` now gives test members the current version (as if they ticked the box), so the existing chat tests are unchanged; the rules tests clear it.

**Mutation check.** With the `requireAccepted` calls removed from `ChatMessageService` and `ChatMediaController`, 4 tests fail.

## 2. Manual checks against a local backend

Sign in an existing account that hasn't agreed (any account from before this change), then:

```bash
TOKEN=...   # accessToken from POST /api/auth/login
curl -s http://localhost:8080/api/users/me/community-rules -H "Authorization: Bearer $TOKEN"
# {"acceptedVersion":null,"currentVersion":1,"accepted":false}

curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost:8080/api/messaging/media \
  -H "Authorization: Bearer $TOKEN" -F "file=@photo.jpg;type=image/jpeg"
# 403 (body: {"code":"COMMUNITY_RULES_REQUIRED",...})

curl -s -X POST http://localhost:8080/api/users/me/community-rules -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"version":2}' -o /dev/null -w '%{http_code}\n'
# 400

curl -s -X POST http://localhost:8080/api/users/me/community-rules -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"version":1}'
# {"acceptedVersion":1,"currentVersion":1,"accepted":true}
```

The upload then answers 201. To check a STOMP send, use the app (its chat shows the rules sheet first) or watch `/user/queue/errors` from a STOMP client.

Registration:

```bash
curl -s -X POST http://localhost:8080/api/auth/register -H 'Content-Type: application/json' \
  -d '{"username":"rules_check","email":"rules_check@example.com","password":"a-test-password"}'
# 400 {"error":"Agree to the community rules to create an account."}
```

Add `"acceptedCommunityRulesVersion":1` and it's a 201 with `"communityRulesVersion":1`.
