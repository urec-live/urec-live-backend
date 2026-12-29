# Exercise catalog metadata API

`GET /api/exercises` and `GET /api/exercises/{id}` add an optional `catalog` object read from `gym_exercise_catalog.details`. Existing numeric exercise IDs, base names, workout references, access checks and legacy fields remain intact. `catalog.name` is the canonical display name. Catalog names and aliases participate in list search before pagination.

The object contains the stored catalog key, aliases, muscle groups and roles, embedded `muscleDefinitions` (including `description` and `useCase`), equipment evidence, phase-based `formCues`, `tempo`, and anatomy references. A numeric tempo value is a phase duration in seconds; a string is cadence or transition guidance (for example, `"Explosive with control"`). Consumers must append a seconds unit only to numbers. Missing authored guidance stays empty (`[]` per cue phase, `{}` for tempo); the API does not generate instructions. Exercises without metadata return `catalog: null`. Custom exercises never inherit shared catalog metadata.

The active JSON catalog and both databases contain the 381 UREC equipment-based movements. The 84 older shared-library definitions were retired (84 separate rows on Neon, 69 locally because older alias imports differed). Local JSON archives under the workspace's `output/catalog-archive/` retain the retired definitions and affected database rows. Sessions, sets, and plan items referring to retired definitions were removed with explicit user authorization; unrelated records and canonical exercise IDs were preserved. Help requests were retained with their retired exercise reference cleared.

Every viewer receives the same UREC exercise definitions. Only members connected to UREC receive catalog equipment associations; guests, disconnected members, and members of another gym receive `equipment: []`. Custom exercises remain private to their owner. Once imported metadata exists, `CatalogInitializer` skips the old TSV exercise seed so deleted definitions do not reappear on restart.

These are suggested coaching defaults: controlled repetition timings for lifts, brief explosive efforts and controlled resets for power movements, hold durations for isometrics and stretches, and rhythm/recovery guidance for cardio. They are not manufacturer specifications or individualized training prescriptions. Existing Lat Pulldown timings remain 1/2/3/4 seconds. Static stretches use a 30-second hold, consistent with [Mayo Clinic's stretching guidance](https://www.mayoclinic.org/healthy-lifestyle/fitness/in-depth/stretching/art-20546848).

All viewers use definitions from the active public gym named by `app.exercise-catalog.public-gym-name` (default `UREC`), with equipment associations included only for members connected to that gym. List requests batch-load metadata once; detail requests load only the matching exercise metadata.

## Rollout

Apply `migrations/20261222_urec_exercise_catalog.sql` before deploying this backend to databases where the table is absent. The migration is schema only; import catalog data separately. Neon now contains 381 records with cues and tempo guidance, independently read back during this task. API changes are read only and do not rerun that import.

Deploy this backend before releasing the matching app PR. With `EXPO_PUBLIC_UREC_EXERCISE_CATALOG_PREVIEW=0` or unset, the updated app uses its configured backend and renders `catalog` metadata from that backend's database. `=1` remains a development-only bundled JSON preview. A deployed app using an older backend remains usable but cannot show the new metadata.

Rollback the API/app code together if needed; leave catalog records in place. Dropping the metadata table would destroy imported guidance and is not needed for an application rollback.

## Focused manual check

Start this backend against an appropriate development database containing catalog metadata. Fetch `/api/exercises?search=Lat%20Pull-Down` and the returned numeric detail ID. Verify cue arrays, tempo values 1/2/3/4 and muscle descriptions/use cases. In the native app with preview off, search by alias, open Movement guide, select Begin/Concentric, and open a muscle information card. Check an exercise without authored cues: no empty form tabs or invented tempo should appear. Repeat while disconnected or connected to a different gym: exercise definitions and tempos remain available, while equipment associations are empty.
