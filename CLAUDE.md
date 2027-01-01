## Shared team workflow

Read `docs/TEAM_WORKFLOW.md` before making changes. It defines the shared setup, task ownership, verification, and handoff rules for Codex and Claude Code. Verify architecture notes against source and stay within the current task. Work priorities come from current task instructions.

# CLAUDE.md — UREC Live Backend

## Project Overview

UREC Live is a cross-platform gym management and fitness tracking platform targeting university recreation centers, built by a solo founder with the goal of scaling to commercial gyms as a B2B SaaS product.

**This repo** is the Spring Boot backend API that powers the mobile app and admin dashboard.

---

## Business Context

- **Solo founder** (CS student) building this into a real company
- **Revenue model**: B2B SaaS — gyms pay monthly, users use for free
- **First customer target**: University rec center (free pilot to prove value)
- **Competitive moat**: Real-time equipment availability via QR scanning
- **Current source scope**: Core member/admin APIs plus help requests, equipment issues, plans, progress, floor maps, social profiles, badges, leagues, and messaging. Source presence is not proof of deployed or end-to-end client support.

---

## Architecture

| Layer | Technology |
|-------|-----------|
| Backend | Spring Boot 3.3.3, Java 21 |
| Security | Spring Security + JWT (HS512), BCrypt passwords |
| Database | PostgreSQL (Neon cloud) |
| Real-time | STOMP over SockJS (WebSocket) |
| Build | Maven |
| ORM | Spring Data JPA / Hibernate |

### Database Schema

Core tables include `users`, `roles`, `user_roles`, `equipment`, `exercise`, `equipment_exercise`, `workout_sessions`, `workout_sets`, `workout_plans`, `day_plans`, `day_plan_items`, `floor_plans`, `equipment_placements`, `activity_log`, `equipment_issue_reports`, `help_requests`, `user_badges`, `user_league_scores`, `community_messages`, `direct_messages`, `chat_message_reactions`, `chat_message_reports`, and `chat_media`.

- Schema auto-managed via `spring.jpa.hibernate.ddl-auto=update`
- `DataInitializer` seeds 40+ exercises across all muscle groups on first startup
- `Equipment` has a `deleted` flag for soft deletes

### Entities

- **User** — username, email, password (BCrypt), roles (M2M), bio, and profile visibility
- **Equipment** — name, code (QR), status (Available/In Use/Reserved/Out of Order — constants in `EquipmentStatuses`, compare case-insensitively), exercises (M2M), deleted flag. Only admins set Out of Order; it blocks check-ins.
- **Exercise** — name, muscleGroup, gifUrl, equipment (M2M)
- **Role** — ROLE_ADMIN, ROLE_USER
- **WorkoutSession** — user, machine, exercise, muscleGroup, startedAt, endedAt, durationSeconds, notes
- **WorkoutSet** — setNumber, reps, weightLbs (per-set tracking within a session)
- **ActivityLog** — eventType (CHECK_IN/CHECK_OUT, … ISSUE_REPORTED/ISSUE_STATUS_CHANGED/ISSUE_WITHDRAWN, HELP_REQUESTED/HELP_STATUS_CHANGED/HELP_CLOSED), username, description, equipmentName, timestamp
- **EquipmentIssueReport** — equipment, reporter (User), severity (`IssueSeverity`, worst first: OUT_OF_ORDER/DAMAGED, then MISSING/MOVED for a machine the floor map shows in the wrong place; adding a value needs a migration that drops Hibernate's `severity` check constraint, see `migrations/20261201_issue_severity_map_reports.sql`), description (10–1000 chars), status (`IssueStatus`: REPORTED → ACKNOWLEDGED → IN_PROGRESS → RESOLVED), reportedAt, updatedAt, resolvedAt, withdrawnAt (set when the member withdrew it as a mistake; it's then RESOLVED for good). One open report per member per machine (409 otherwise). Reports don't change `Equipment.status`, except that resolving the last open report on an Out of Order machine puts it back to Available.
- **HelpRequest** — a member's "Call staff" at a machine: member, equipment, optional exercise, status (`HelpRequestStatus`: open REQUEST_RECEIVED/ON_THE_WAY/TOO_BUSY, closed RESOLVED/CANCELLED/EXPIRED), staff (who last responded), createdAt, updatedAt, firstResponseAt, closedAt, closedBy (`HelpRequestClosedBy`: STAFF/MEMBER/SYSTEM), `@Version`. One open request per member (409 otherwise). `HelpRequestExpiryJob` expires requests idle for 30 min.
- **WorkoutPlan / DayPlan / DayPlanItem** — reusable weekly plans and ordered muscle-group targets
- **FloorPlan** — floor metadata and rooms (`layout`)
- **EquipmentPlacement** — one numbered copy of a machine on a floor map (`equipment_id`, `copy_number`, `floor_plan_id`, `floor_x`, `floor_y`, `floor_size`: the marker's width in floor pixels, null for the admin's default; plain ids, no relations). `(equipment_id, copy_number)` is unique across floors
- **UserBadge / UserLeagueScore** — achievement and leaderboard state
- **CommunityMessage / DirectMessage** — persisted community and one-to-one chat messages; shared columns in `ChatMessageBase` (`kind` TEXT/GIF/STICKER/IMAGE, embedded `MessageMedia` (KLIPY URLs, or `media_upload_id` for a photo), `clientId`, `deletedAt`, `removedByStaff`). Enums on these tables use `EnumStringConverter` subclasses instead of `@Enumerated`, so adding a value never trips a check constraint that ddl-auto=update can't widen; a name the running build doesn't know (from a newer deploy) reads as the converter's null default instead of failing the query. `(sender_username, client_id)` is unique
- **MessageReaction** — one emoji per member per message (channel + message id, no FK, since messages live in two tables)
- **ChatMessageReport** — a member's report of a message (reason, note, OPEN/DISMISSED/ACTIONED), `@Version`
- **ChatMedia** — an uploaded chat photo (uploader, `storageKey` in `MediaStorage`, size, `attached`). A send claims it with one conditional update (`markAttached`) in the transaction that saves the message, so it goes on at most one message. Kept after the message is deleted, for moderation

---

## API Endpoints

### Public / User Endpoints

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/auth/register` | Register new user |
| POST | `/api/auth/login` | Login → JWT tokens |
| POST | `/api/auth/refresh` | Refresh access token |
| GET | `/api/auth/test` | Health check |
| GET | `/api/machines` | List all equipment. Every machine response (here, by id/code, by exercise, floor plans, status updates) includes `exerciseNames` and `muscleGroups` (sorted), so clients don't need `/{id}/exercises` per machine |
| GET | `/api/machines/{id}` | Single machine |
| GET | `/api/machines/code/{code}` | Machine by QR code |
| GET | `/api/machines/{id}/exercises` | Exercises for a machine |
| GET | `/api/machines/code/{code}/exercises` | Exercises by machine code |
| PUT | `/api/machines/{id}/status` | Update machine status (broadcasts WS). Out of Order rules: requesting it → 403; checking in to one → 409; other changes return 200 but it stays Out of Order |
| PUT | `/api/machines/code/{code}/status` | Update status by QR code (broadcasts WS); same Out of Order rules |
| GET | `/api/machines/{id}/photo` | The machine's picture (JPEG, cached long-term). No sign-in, since image loaders don't send the header; 404 when it has none. `imageUrl` on machine responses is this path with a `?v=` that changes on every upload |
| GET | `/api/machines/muscle-groups` | All unique muscle groups |
| GET | `/api/machines/exercises/muscle/{group}` | Exercises by muscle group |
| GET | `/api/machines/exercise/{name}` | Machines for an exercise |
| GET | `/api/exercise-demos/{key}/{file}` | A picture of a 3D exercise demo (WebP, cached for good). No sign-in; only files named in the manifest, see below |

**3D exercise demos** (`ExerciseDemoService`): `src/main/resources/exercise-demos/manifest.json` lists the approved ones, each with the exercise's catalog key and names, its `lead` view and three looping WebP pictures. An exercise's `demo` (`ExerciseDemo`, null without one) is on `/api/exercises`, the three machine-exercise lists (`MachineExerciseResponse`: every `Exercise` field plus `demo`) and each of a help request's `demos`. The catalog key decides; only an exercise without a catalog row is matched by name. Never on a member's own exercise, nor when an admin set a real GIF. For a list use `forExercises`, which looks up all keys in one query.

The pictures are in `MediaStorage` under `exercise-demos/`, next to members' chat photos, and the endpoint is public: it may only ever serve files the manifest names. The app repository's `tools/exercise-demos` renders them and its `publish.py` stores them and edits the manifest. Testing: `docs/EXERCISE_DEMOS_TESTING.md`.

### Session Endpoints (Authenticated)

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/sessions` | Save a completed workout session |
| GET | `/api/sessions/me` | User's session history (paginated, default 20/page) |
| GET | `/api/sessions/me/stats` | Aggregated stats (total sessions, duration, top exercises, sessions/week) |
| GET | `/api/sessions/me/prs` | Personal records |
| GET | `/api/sessions/me/prs/{exercise}/history` | Weight progression for one exercise |
| GET | `/api/sessions/me/calendar` | Calendar activity |

### Workout Plan Endpoints (Authenticated)

`/api/plans` supports create, current-user listing, update, delete, today's plan, public-plan discovery, copying, and visibility changes. See `WorkoutPlanController` for the exact request contract.

The app calls plans **splits**. A member keeps up to 10 (`WorkoutPlanService.MAX_SPLITS`) on its Workout Splits page, and one of them is current (`active`), which is what their week shows.
- `GET /api/plans/splits?since=<epoch ms>` → `{limit, splits, switches}`: the splits oldest first, and each change of the current split since `since` (default 8 days, at most 31) as `{fromPlanId, toPlanId, at}`. The app shows days before a switch with the split that was current then. An empty `fromPlanId` means there was no split before; an empty `toPlanId` means the current split was deleted.
- `POST /api/plans` makes the new split current, and the old current one stays in the list, switched off. With `?makeCurrent=false` (Finalize on the Workout Splits page) the current split stays, unless there is none. `POST /api/plans/{id}/activate` switches to one of the member's splits.
- An 11th split (new, copied, or a guest import) is a 409 `{code: "SPLIT_LIMIT", limit, message}`; the guest import's other 409 (an active plan already exists) has no code. A new or copied split whose name another split has gets the first free number ("Push Pull Legs 2"); a rename through PUT keeps the name as typed.
- Another member's plan, or one already deleted, is a 404 for PUT, DELETE and activate. Deleting the current split leaves the member with none (`GET /me` → 204) until they pick one.
- Plans from before the page (the ones older apps switched off with every new plan) have `listed = false`: they aren't shown, counted or switchable, unless they're current. Switches live in `plan_switches` (plain ids, no relations, so a deleted split's switches stay). Shared databases need `migrations/20261224_workout_splits.sql`. Tests: `WorkoutSplitsIntegrationTest`.

### Equipment Issue Endpoints (Authenticated)

Deliberately outside `/api/machines/**`, which is `permitAll`.

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/equipment-issues` | Report a problem `{equipmentId, severity, description}` → 201; 409 if already open; 404 if machine missing/removed |
| GET | `/api/equipment-issues/me` | Caller's reports, newest first |
| POST | `/api/equipment-issues/{id}/withdraw` | Take back your own open report (filed by mistake) → closed as RESOLVED with `withdrawnAt` set; 404 if not yours; 409 if already closed. The machine's status is left alone |
| GET | `/api/equipment-issues/equipment/{id}` | Open-issue summary for the machine page (counts/status only — no reporter details) |

### Help Request Endpoints (Authenticated)

Members only ever see their own requests (someone else's id → 404), and the member view never names the staff member.

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/help-requests` | Call staff `{equipmentId \| equipmentCode, exerciseName?}` → 201 with `demos`; 409 if one is already open; 404 if the machine is missing/removed |
| GET | `/api/help-requests/me/active` | The open request, or 204 |
| GET | `/api/help-requests/{id}` | One of the caller's requests, open or closed (the app polls this) |
| POST | `/api/help-requests/{id}/received` | "Received help": closes it as RESOLVED by the member; 409 if already closed |
| POST | `/api/help-requests/{id}/cancel` | Cancels it; 409 if already closed |

`demos` (`HelpDemoLinks`): one entry per exercise (the member's, else up to 3 of the machine's, those with a 3D demo first, else the machine itself), each with `videoUrl`/`gifUrl`, `videoPlaceholder`/`gifPlaceholder` flags and the exercise's 3D `demo`. Every demo gets the placeholder video until real ones exist. The GIF is the one an admin set, else the 3D demo's lead view (a full address, for app versions that don't know `demo`), else the placeholder (see Configuration).

### Social, Achievement, and Messaging Endpoints

- `/api/social/*` — public profiles, user search, and authenticated profile updates. The current `GET /api/social/users/*` security matcher also permits `/users/search`; narrow it if search should require authentication.
- `/api/badges/me` — the authenticated user's badges.
- `/api/league/me` and `/api/league/leaderboard` — league and leaderboard views.
- `GET /api/messaging/community/history?before={id}&limit=50` and `GET /api/messaging/dm/{username}?before=&limit=` — the newest page before `before` (default 50, max 100), oldest first within the page. `GET /api/messaging/dm/conversations` (inbox; `lastMessage` is the text or "GIF" / "Sticker" / "Photo" / "Message deleted" / "Message removed", plus `lastKind`) and `PATCH /api/messaging/dm/{username}/read`.
- `PUT|DELETE /api/messaging/{community|dm}/messages/{id}/reaction` (`{emoji}`, one of 👍 ❤️ 😂 🔥 💪 😮; one per member), `DELETE /api/messaging/{community|dm}/messages/{id}` (sender only; soft delete, the row stays for moderation), `POST .../{id}/report` (`{reason, note?}`; 400 own message, 409 duplicate or already removed). A DM someone isn't part of is a 404.
- `POST /api/messaging/media` (multipart `file`) — a chat photo: JPEG only (415), at most 5 MB (413), unreadable 400, at most 20 unsent per member per hour (429). `ChatImageProcessor` re-encodes it with ImageIO (no EXIF/GPS; EXIF orientation applied; long edge ≤ 2048). Returns `{mediaId, width, height}`. `GET /api/messaging/media/{id}/raw?exp=&sig=` serves it in local storage mode: public, HMAC-signed and expiring, like a presigned R2 URL.
- Photo URLs are made per response (`ChatMediaService.viewUrls`, one query per page) and expire (`media.url-ttl-minutes`, default 120), so the app caches by `media.mediaId`. Hidden photos get none. The admin queue gets one even for deleted photos, made absolute for the dashboard's origin.
- `GET /api/media/{gifs|stickers}/{trending|search}?q=&page=` — KLIPY proxy for the app's picker (`KlipyClient`); 503 until `KLIPY_API_KEY` is set, 429 when KLIPY rate-limits.
- STOMP sends use `/app/chat.community.send` and `/app/chat.dm.send` with `SendChatMessageRequest` (`clientId`, `kind`, `content` ≤ 500, `media`; recipient for DMs). GIF/sticker URLs must be https on `klipy.media-hosts`. IMAGE sends carry `media.mediaId` (the sender's own, unsent upload; `INVALID_MEDIA` / `MEDIA_IN_USE`) and an optional caption in `content`. The `clientId` lookup runs before validation, so a retried photo send re-broadcasts instead of failing on the attached photo. A retry with a saved `clientId` re-broadcasts instead of saving twice (the unique constraint catches two retries racing). Rejections go to the sender's `/user/queue/errors` as `{clientId, code, message}`, including frames whose JSON doesn't fit the request (`INVALID_MESSAGE`, via `@MessageExceptionHandler`; `clientId` is null when the JSON has none).
- Every change (send, reaction, delete, staff removal) re-broadcasts the whole `ChatMessageResponse` on `/topic/chat.community` or both people's `/user/queue/messages`; clients replace by id. Hidden messages keep their place with empty content, no media and no reactions.

The app's community chat and DMs (`app/chat/`) use these. The app also calls `POST /api/chat` for an AI chatbot, but this backend has no matching endpoint.

### Admin Endpoints (ROLE_ADMIN only, `@PreAuthorize`)

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/admin/equipment` | Paginated list with optional `name` filter |
| POST | `/api/admin/equipment` | Create equipment |
| PUT | `/api/admin/equipment/{id}` | Update equipment |
| DELETE | `/api/admin/equipment/{id}` | Soft delete equipment |
| POST | `/api/admin/equipment/{id}/qr` | Generate/assign QR code |
| POST | `/api/admin/equipment/{id}/photo` | The machine's picture: multipart `file`, a JPEG of at most 5 MB, replacing any earlier one (`EquipmentPhotoService`) |
| DELETE | `/api/admin/equipment/{id}/photo` | Remove the picture and its file |
| GET | `/api/admin/exercises` | List all exercises |
| POST | `/api/admin/exercises` | Create exercise |
| PUT | `/api/admin/exercises/{id}` | Update exercise |
| DELETE | `/api/admin/exercises/{id}` | Hard delete exercise |
| POST | `/api/admin/exercises/{id}/equipment` | Link equipment IDs to exercise |
| DELETE | `/api/admin/exercises/{id}/equipment/{equipmentId}` | Unlink equipment from exercise |
| GET | `/api/admin/analytics/live` | Current gym snapshot (counts by status) |
| GET | `/api/admin/analytics/usage?period=week\|month` | Top 10 most/least used, session counts, avg duration |
| GET | `/api/admin/analytics/peak-hours?period=week\|month` | Sessions by hour (0–23) |
| GET | `/api/admin/analytics/users?period=week\|month` | User activity metrics |
| GET | `/api/admin/activity-log?page=0&size=20` | Recent activity feed |
| GET | `/api/admin/users` | List all users (paginated) |
| POST | `/api/admin/users` | Create user |
| PUT | `/api/admin/users/{id}/roles` | Change user roles |
| DELETE | `/api/admin/users/{id}` | Delete user |
| GET | `/api/admin/equipment-issues?includeResolved=false` | Reports grouped by machine (not-working first) |
| GET | `/api/admin/equipment-issues/summary` | Counts: reported, acknowledged, inProgress, affectedMachines |
| PUT | `/api/admin/equipment-issues/{id}/status` | Set one report's status; 409 if the member withdrew it |
| PUT | `/api/admin/equipment-issues/equipment/{id}/status` | Set status on all of a machine's open reports |
| PUT | `/api/admin/equipment-issues/equipment/{id}/out-of-order` | `{outOfOrder}` — take a machine out of service or put it back (never turns In Use into Available) |
| GET | `/api/admin/help-requests` | Open help requests, longest waiting first |
| GET | `/api/admin/help-requests/history?limit=50` | Recently closed requests, newest first |
| PUT | `/api/admin/help-requests/{id}/status` | `{status: ON_THE_WAY \| TOO_BUSY}`; other statuses → 400; closed → 409 |
| POST | `/api/admin/help-requests/{id}/done` | "Done helping": closes it as RESOLVED by staff |
| GET | `/api/admin/chat-reports?includeResolved=false` | Reported chat messages grouped by message, open first; shows the original content even if the sender deleted it |
| GET | `/api/admin/chat-reports/summary` | Counts: openMessages, openReports |
| PUT | `/api/admin/chat-reports/{community\|dm}/{messageId}/dismiss` | Close the open reports, keep the message; 409 if none open, or if another admin resolved them at the same moment |
| PUT | `/api/admin/chat-reports/{community\|dm}/{messageId}/remove` | "Removed by staff" for members (broadcast live), reports ACTIONED; 404 if never reported; 409 if already removed, or if another admin resolved the reports at the same moment |

`/api/admin/floor-plans` supports floor-plan CRUD, the equipment catalog (`/unassigned-equipment`, every machine) and saving a floor's copies. `PUT /api/admin/equipment/{id}/position` still sets the old per-machine position columns, which the maps no longer read.

`VenueFloorsInitializer` gives the UREC gym the real building's floors (Levels 1 to 5) from `venue/urec-floors.json` on startup: each level the gym has never had a real (non-illustrative) floor for, deleted ones included, so a level added to the file later reaches an existing database and a floor an admin deleted stays deleted. Rooms are in pixels at 20 per metre, the frame the app's Mapbox map uses, so positions admins save line up there. The JSON is generated by the app's `scripts/export-venue-floors.ts`; regenerate it when the app's trace changes. It doesn't run under the `test` profile (only with `map-demo`).

The floor maps place numbered **copies** of machines (`EquipmentPlacements`, table `equipment_placements`): each machine row is a type, and admins place any number of copies of it. A copy's number is unique for its machine across floors.
- `GET /api/machines/floor-plans` (and `/floor-plan`) and the admin floor-plan responses list each floor's copies as `MachineDTO`s. A copy's id is `-(machine id × 1000 + copy)`, so it never matches a real machine; it also carries `typeId`, `copy`, `floorSize`, the name `<name> #<copy>` and the status `EquipmentPlacements.COPY_STATUS` ("No live status"). Copies of deleted machines are left out. With no floors at all, `/floor-plans` still returns one virtual "Gym Floor" with every machine.
- `PUT /api/admin/floor-plans/{id}/equipment` takes the floor's whole list (`{equipmentId, copy, floorX, floorY, floorSize}`, `copy` 1–999 and once each, `floorSize` from `EquipmentPlacements.MIN_SIZE` to `MAX_SIZE` (20–160) or null) and replaces its copies, so an empty list clears the floor. A number the machine uses on another floor is a 409 naming it. The old rows are removed with a bulk delete first: Hibernate flushes inserts before entity deletes, which would break the unique key when a copy is saved again.
- Resizing a floor can't strand a copy outside it (400), and deleting a floor deletes its copies.

`GET /api/machines` lists the machines themselves. The admin Floor Map keeps unsaved changes as a draft in the browser until Save. Testing: `docs/MAP_PLACEMENT_TESTING.md`.

Admin-made status changes (the out-of-order endpoint, `PUT /api/admin/equipment/{id}`, and the automatic return to service) go through `MachineStatusService`, which broadcasts to `/topic/machines` (after the same `CvAvailabilityService` pass as the machine endpoints) and logs `EQUIPMENT_OUT_OF_ORDER` / `EQUIPMENT_BACK_IN_SERVICE`.

Role names are stored verbatim (the admin UI assigns `ADMIN`), so `hasRole('ADMIN')` only matches `ROLE_ADMIN`. `AdminUserController`, `AdminEquipmentIssueController`, `AdminHelpRequestController` and `AdminChatReportController` accept both via `hasAuthority('ADMIN') or hasAuthority('ROLE_ADMIN')`. Clients poll the help request endpoints (every 5 s) rather than use the WebSocket.

### WebSocket

- STOMP broker over SockJS at `/ws`; `/topic` and `/queue` are broker prefixes.
- Machine changes publish to `/topic/machines`, one `MachineDTO` per change (same shape as a `GET /api/machines` entry); community messages publish to `/topic/chat.community`; direct messages use user queues (`/user/queue/messages`), and rejected chat sends go to `/user/queue/errors`.
- The HTTP handshake is public. A Bearer token on the STOMP `CONNECT` frame is validated by `StompAuthChannelInterceptor` and establishes the messaging principal.

---

## Project Structure

```
src/main/java/com/ureclive/urec_live_backend/
├── controller/
│   ├── AuthController.java
│   ├── MachineController.java
│   ├── WorkoutSessionController.java
│   ├── WorkoutPlanController.java
│   ├── AdminEquipmentController.java
│   ├── AdminExerciseController.java
│   ├── AdminAnalyticsController.java
│   ├── AdminUserController.java
│   ├── EquipmentIssueController.java       # member issue reporting
│   ├── AdminEquipmentIssueController.java  # admin Equipment Issues view
│   ├── HelpRequestController.java          # member "Call staff"
│   ├── AdminHelpRequestController.java     # staff queue
│   ├── AdminFloorPlanController.java
│   ├── ExerciseDemoController.java      # the 3D demos' pictures (public)
│   ├── SocialController.java, BadgeController.java, LeagueController.java
│   ├── ChatMessagingController.java     # chat STOMP sends + history, reactions, delete, report
│   ├── AdminChatReportController.java   # admin Reported Messages queue
│   └── MediaSearchController.java       # KLIPY GIF/sticker search proxy
├── service/
│   ├── AuthService.java
│   ├── AdminEquipmentService.java
│   ├── AdminExerciseService.java
│   ├── AdminAnalyticsService.java
│   ├── WorkoutSessionService.java
│   ├── ActivityLogService.java
│   ├── EquipmentIssueService.java
│   ├── AdminEquipmentIssueService.java
│   ├── MachineStatusService.java   # admin status changes: save + broadcast + log
│   ├── HelpRequestService.java, AdminHelpRequestService.java
│   ├── HelpDemoLinks.java          # demo media after calling staff
│   ├── ExerciseDemoService.java    # which exercise has which 3D demo
│   ├── HelpRequestExpiryJob.java   # @Scheduled: expires idle requests
│   ├── WorkoutPlanService.java, BadgeService.java, LeagueService.java
│   ├── ChatMessageService.java, AdminChatReportService.java
│   ├── KlipyClient.java            # KLIPY API (key stays server-side)
│   └── CvAvailabilityService.java
├── entity/
│   ├── User.java, Equipment.java, Exercise.java, Role.java
│   ├── WorkoutSession.java, WorkoutSet.java, ActivityLog.java
│   ├── EquipmentIssueReport.java, IssueSeverity.java, IssueStatus.java
│   ├── EquipmentStatuses.java      # Equipment.status values, isOutOfOrder()
│   ├── HelpRequest.java, HelpRequestStatus.java, HelpRequestClosedBy.java
│   ├── WorkoutPlan.java, DayPlan.java, DayPlanItem.java, FloorPlan.java
│   ├── UserBadge.java, UserLeagueScore.java
│   ├── ChatMessageBase.java, CommunityMessage.java, DirectMessage.java, MessageMedia.java
│   ├── MessageReaction.java, ChatMessageReport.java, ChatChannel.java, MessageKind.java
│   └── EnumStringConverter.java    # enum columns without check constraints
├── repository/
│   ├── UserRepository.java, EquipmentRepository.java
│   ├── ExerciseRepository.java, RoleRepository.java
│   ├── WorkoutSessionRepository.java, WorkoutSetRepository.java
│   ├── ActivityLogRepository.java
│   ├── EquipmentIssueReportRepository.java
│   ├── HelpRequestRepository.java
│   └── plan, floor-plan, badge, league, and messaging repositories
├── dto/              # Request + response objects for every endpoint
├── security/
│   ├── JwtUtil.java, JwtAuthenticationFilter.java
│   └── CustomUserDetailsService.java
├── config/
│   ├── WebSocketConfig.java, SecurityConfig.java, CorsConfig.java
│   ├── StompAuthChannelInterceptor.java
│   └── SchedulingConfig.java   # @EnableScheduling
└── DataInitializer.java
```

---

## Coding Conventions

- Follow existing controller → service → repository layering
- Use DTOs for all API request/response — never expose entities directly
- All new endpoints need proper error handling with meaningful HTTP status codes
- Use `@Valid` and Bean Validation annotations on request DTOs
- Keep controllers thin — business logic belongs in service classes
- All `/api/admin/**` endpoints must use `@PreAuthorize` with an admin check (see the role-name note under Admin Endpoints)

## Testing

- Unit tests: Mockito, no Spring context (e.g. `service/EquipmentIssueServiceTest`, `service/HelpRequestServiceTest`)
- Integration tests run the whole app on in-memory H2: the `test` profile (`src/test/resources/application-test.properties`), so no database or `.env` is needed. Two base classes, both `@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")` (one shared, cached context), mint real JWTs (`tokenFor(username, role)`) and have request helpers:
  - `controller/ApiIntegrationTestSupport` (equipment issues, out of order): `machine(...)` resets a machine to Available
  - `controller/HelpRequestApiTestSupport` (help requests): `machine(...)` finds or creates a test machine
  - Test data outlives each test and is shared across classes, so give a test that changes shared data its own machine/exercise.
- Suites: `mvn test -Dtest='*EquipmentIssue*,*OutOfOrder*,MachineStatusServiceTest'` (equipment issues / out of order) and `mvn test -Dtest='HelpRequest*,HelpDemoLinksTest,AdminHelpRequestServiceTest'` (help requests). `UrecLiveBackendApplicationTests.contextLoads` still needs the real DB env vars.
- API smoke tests against a running server: `scripts/smoke-test-equipment-issues.sh` (see `EQUIPMENT_ISSUES_TESTING.md`) and `scripts/smoke-test-help-requests.sh` (see `HELP_REQUESTS_TESTING.md`)
- Chat: `mvn test -Dtest='ChatMessagingApiIntegrationTest,KlipyClientTest,ChatEntitiesTest'`. The integration test calls the STOMP handlers on the controller and captures what reaches `brokerChannel` (plus one send through the real `clientInboundChannel`); `KlipyClientTest` runs against a local JDK `HttpServer` standing in for KLIPY. Testing guide: `CHAT_MEDIA_TESTING.md`
- Chat photos: `mvn test -Dtest='ChatPhotosApiIntegrationTest,ChatImageProcessorTest,ChatMediaServiceTest,ChatPhotoSendTest,MediaStorageTest'`. The test profile uses local storage in a temp folder; `ChatPhotoFixtures` builds JPEGs with EXIF orientation and GPS blocks. Testing guide: `CHAT_PHOTOS_TESTING.md`
- 3D exercise demos: `mvn test -Dtest='ExerciseDemo*,HelpDemoLinksTest,MachineApiIntegrationTest'`. Testing guide: `docs/EXERCISE_DEMOS_TESTING.md`
- Pictures of machines: `mvn test -Dtest='EquipmentPhotoApiIntegrationTest,MediaStorageTest'`. Testing guide: `docs/EQUIPMENT_PHOTOS_TESTING.md`
- `controller/MachineApiIntegrationTest` covers the machine endpoints as a member of the seeded UREC gym, including the SQL statement count per request (Hibernate statistics, switched on inside the test). Testing guide: `MINOR_FIXES_TESTING.md`

---

## How to Run Locally

```bash
# Requires: Java 21, Maven
mvn spring-boot:run
# Or with a specific profile
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

Connects through the configured PostgreSQL environment values. `DataInitializer` seeds exercise data on first run. Do not point local startup at production.

---

## Configuration

`src/main/resources/application.properties` expects database and JWT values from the environment, binds to `0.0.0.0:8080` by default, and configures 24-hour access tokens plus seven-day refresh tokens. Check `.env.example` for variable names; never document or print values.

Chat photos, pictures of machines (`equipment-photos/` in the same place) and the 3D exercise demos (`exercise-demos/`): `MEDIA_STORAGE` (`local`, the default, keeps them in `MEDIA_LOCAL_DIR`, default `~/.urec-live/chat-media`; `s3` uses a private Cloudflare R2 bucket and needs `MEDIA_S3_ENDPOINT`, `MEDIA_S3_BUCKET`, `MEDIA_S3_ACCESS_KEY` and `MEDIA_S3_SECRET_KEY`, or startup fails naming the missing ones), `MEDIA_URL_TTL_MINUTES` (default 120) and `MEDIA_MAX_PENDING_UPLOADS` (default 20). Production should use `s3` unless `MEDIA_LOCAL_DIR` is on a disk that survives redeploys (most container hosts wipe it on every deploy). The S3 client uses the SDK's `url-connection-client`, because its default Apache 5 client needs a newer httpclient5 than Spring Boot 3.3 manages.

Chat GIFs and stickers: `KLIPY_API_KEY` (empty turns the picker off with a 503), `KLIPY_RATING` (default `pg-13`), `KLIPY_MEDIA_HOSTS` (hosts, subdomains included, that sends may use; default `klipy.com`) and `KLIPY_BASE_URL`. If KLIPY serves media from another host, `KlipyClient` logs a warning naming it.

The CV adapter is controlled by `APP_CV_SECONDARY_ENABLED`, `APP_CV_SECONDARY_BASE_URL`, `APP_CV_SECONDARY_CONFIDENCE_THRESHOLD`, and `APP_CV_SECONDARY_CACHE_TTL_MS`.

`spring.jpa.properties.hibernate.default_batch_fetch_size=100`: lazy collections (each machine's exercises) load for up to 100 parents in one query. Without it, listing machines ran one database round trip per machine (~1.7 s for 95 on Neon). `MachineApiIntegrationTest` fails if that comes back. For the same reason, filter a list by gym with `GymAccessService.visibleFilter()` (one member lookup), not `visible()` per item (one per item).

Help requests (defaults live in the `@Value` annotations, so nothing is needed in `application.properties`):
- `app.help-requests.expire-after-minutes` (30) and `app.help-requests.expiry-check-ms` (60000)
- `app.help-requests.placeholder-video-url` and `app.help-requests.placeholder-gif-url`: the placeholder demo media (an MDN sample MP4 and a "Coming soon" GIF). A blank value switches that placeholder off. As environment variables: `APP_HELPREQUESTS_PLACEHOLDERVIDEOURL`, `APP_HELPREQUESTS_PLACEHOLDERGIFURL`.
