# Exercise catalog metadata API

`GET /api/exercises` and `GET /api/exercises/{id}` add an optional `catalog` object read from `gym_exercise_catalog.details`. Existing numeric exercise IDs, base names, workout references, access checks and legacy fields remain intact. `catalog.name` is the canonical display name. Catalog names and aliases participate in list search before pagination.

The object contains the stored catalog key, aliases, muscle groups and roles, embedded `muscleDefinitions` (including `description` and `useCase`), equipment evidence, phase-based `formCues`, `tempo` in seconds, and anatomy references. Missing authored guidance stays empty (`[]` per cue phase, `{}` for tempo); the API does not generate instructions. Exercises without metadata return `catalog: null`. Custom exercises never inherit shared catalog metadata.

Connected members receive metadata only for their connected gym. Guests and disconnected members use the active public gym named by `app.exercise-catalog.public-gym-name` (default `UREC`). A member connected to another gym does not fall back to UREC metadata. List requests batch-load metadata once; detail requests load only the matching exercise metadata.

## Rollout

Apply `migrations/20261222_urec_exercise_catalog.sql` before deploying this backend to databases where the table is absent. The migration is schema only; import catalog data separately. Neon already contains the 381 imported records and the latest authored guidance, independently read back during this task. API changes are read only and do not rerun that import.

Deploy this backend before releasing the matching app PR. With `EXPO_PUBLIC_UREC_EXERCISE_CATALOG_PREVIEW=0` or unset, the updated app uses its configured backend and renders `catalog` metadata from that backend's database. `=1` remains a development-only bundled JSON preview. A deployed app using an older backend remains usable but cannot show the new metadata.

Rollback the API/app code together if needed; leave catalog records in place. Dropping the metadata table would destroy imported guidance and is not needed for an application rollback.

## Focused manual check

Start this backend against an appropriate development database containing catalog metadata. Fetch `/api/exercises?search=Lat%20Pull-Down` and the returned numeric detail ID. Verify cue arrays, tempo values 1/2/3/4 and muscle descriptions/use cases. In the native app with preview off, search by alias, open Movement guide, select Begin/Concentric, and open a muscle information card. Check an exercise without authored cues: no empty form tabs or invented tempo should appear. Repeat while connected to a different gym and confirm metadata stays scoped.
