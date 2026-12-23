# Personalized Matt and AI chatbot context

Matt voice and the AI tab’s chatbot use the authenticated member’s selected weekly plan, saved training history, connected gym, and exercise/equipment evidence. Inventory does not provide live occupancy. No new plan or history editing actions are added.

## API contract

- `GET /api/assistant/context?query=...`: authenticated, `Cache-Control: no-store`. Query is optional and limited to 2,000 characters. The server derives the user and connected gym; caller-supplied account/gym identifiers are not accepted.
- Sections have `state` (`ready`, `missing`, `unavailable`, or `not_requested`) and `data`. `checkedAt` is the read time, not an upstream update timestamp.
- `plan` contains the selected weekly plan. Weekday 1 is Monday and 7 is Sunday.
- `recentHistory` covers the previous 28 days. It contains up to 40 saved exercise sessions, newest first, plus counts of all exercise sessions and distinct UTC training dates and summed exercise duration in that window.
- `relevantHistory` contains up to 30 relevant saved exercise sessions. Exercise names resolve to stable IDs; explicit ISO dates, English month names, last week/month and yesterday can narrow the window. When an exercise/date reference is ambiguous, the supplied range/sample remains explicit so the assistant can ask for clarification.
- `baselineHistory` supplies the oldest page when relevant history spans multiple pages, allowing a bounded earlier-versus-recent comparison.
- `GET /api/assistant/history?from=<ISO instant>&to=<ISO instant>&exerciseId=<optional ID>&page=0&size=30`: authenticated, read-only, no-store. The range is `[from,to)`, page is 0–10,000 and size is 1–50. Private exercise IDs belonging to another user return 404. Invalid ranges/pages return 400.
- Session rows represent individual exercise sessions, not whole workouts. `totalElements`, `hasMore`, `trainingDays` and `durationSeconds` describe the selected range. Each session returns at most 20 sets; compare with `totalSets` before claiming complete coverage. Weights are pounds, distances meters, and dates UTC. This is not an exhaustive lifetime PR computation.
- Exercise evidence includes public catalog and the member’s own custom exercises. Gym equipment comes only from the connected active gym; deleted equipment and other users’ private exercises are excluded. Evidence samples are labelled incomplete and use explicit exercise/equipment relationships.
- `POST /api/chat` keeps its existing response contract and accepts optional `currentWorkout` JSON (maximum 16,000 serialized characters). This is member-supplied app state, separate from authoritative saved history. Guests cannot attach private context.

## Integration behavior

The AI chatbot reads fresh context for each request and retains existing passage/evidence validation. Personal training questions do not trigger website search. Official UREC searches send only selected facility terms, never the full personal message or saved training payload.

Matt receives the same context in `workout_context.personal_context` at connection and in existing `get_session_state` and `get_exercise_guidance` results. Contextual updates refresh after plan/session/gym mutations, workout revisions, foregrounding, and user transcripts. Obsolete results are discarded. The native client tells the agent to call `get_session_state` before personal answers. The existing ElevenLabs agent must already have the session-state, exercise-guidance, and workout-action client tools configured; no new provider tool schema is required.

Backend code never serializes the account entity. Email, credentials, roles, biography, authentication provider identifiers and tokens are omitted. Failed individual reads are distinct from empty history. Consent copy identifies the plan/history sharing with Groq and ElevenLabs. Provider credentials stay on the backend.

## Manual verification

Prerequisites: matching backend/member-app changes, a native development build, disposable member accounts, `GROQ_API_KEY` for real text answers, and `ELEVENLABS_API_KEY` plus `ELEVENLABS_AGENT_ID` for real voice. Use an isolated H2 preview or your own development database.

1. Give two members different private plans and workout histories. Ask the AI tab for the selected split and recent training. Each answer should use only the signed-in account’s records.
2. Save an older and recent session for the same exercise. Ask about progress since the older month; compare the answer with the actual dates, reps and loads. An incomplete sample must not become a lifetime PR claim.
3. Edit the plan while retaining the chat, then ask again. The answer should reflect the new plan. Change gyms and verify inventory comes from the newly connected gym without occupancy claims.
4. Start a planned workout and Matt. Ask about the split/history and request an equipment alternative. Change targets manually and log a set through the existing voice flow; current workout actions must still work.
5. Test no-plan, no-history, no-gym and failed-read cases. Advice should use available data, describe relevant gaps, and ask focused questions.
6. Switch accounts or gyms during an outstanding context request. Old results must not appear in the new context.

## Validation recorded for this change

- Java 21 full isolated test-profile verification: 423 tests, zero failures/errors, three skipped, including final query validation and date-range handling.
- App TypeScript, lint (five pre-existing warnings), and 26 focused tests passed.
- Live Groq calls with two synthetic H2 users returned their different splits and muscle groups. A follow-up after editing a plan returned its new name and targets. An older-history question correctly compared a 70 lb August Bench Press with a 100 lb recent session.
- iPhone 17 Pro / iOS 26.1: changed bundle loaded and AI tab reopened. That screen was signed out. Signed-in UI interaction and Android remain pending. The local voice-token endpoint returns 503 because ElevenLabs is unconfigured; real voice/audio remains pending.
- Existing unrelated native sign-in working changes were preserved on both `feat/matt-personal-context` branches. No schema migration or new dependency is required for this feature.
