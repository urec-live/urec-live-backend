# Machine placement on the building map, and Moved / Missing reports

Admins place machines on the real building's floors in the admin Floor Map and click **Save changes**; the app's building (Mapbox) map then shows them there. Members can report a machine as **Moved** or **Missing** from the report-issue screen.

## Before deploying (Neon and prod)

Run `migrations/20261201_issue_severity_map_reports.sql`. Without it, Moved/Missing reports fail with a 500 (Hibernate's old check constraint only allows the first two severities). To check whether it's needed:

```sql
SELECT conname FROM pg_constraint WHERE conrelid = 'equipment_issue_reports'::regclass AND contype = 'c';
```

On first start after deploy, `VenueFloorsInitializer` creates the five building floors (log line `Created 5 UREC building floors`). A database seeded before Level 2 existed gets just Level 2 on the next start (`Created 1 UREC building floors`). It doesn't move or create machines.

## Automated

```bash
mvn test -Dtest='MapDemo*,EquipmentIssueApiIntegrationTest,FloorLayoutIntegrationTest'
```

`MapDemoIntegrationTest` starts with `test,map-demo`, so it runs the real initializer against the real JSON (each floor passes `FloorLayoutValidator`), checks restarts keep staff edits, and that a deleted floor stays deleted.

## Manual (local map demo)

1. Delete `~/.urec-live/map-demo.mv.db`, then `./runall.sh --map-demo` from the workspace root, and start the admin.
2. Admin: sign in as `mapadmin` / `MapDemo2026!`, open **Floor Map**. Expect Level 1, 3, 4 and 5 with named rooms and 160 machines under **Unassigned Equipment**.
3. On Level 1, drag a machine into **Fitness**, then click **Save changes**. Expect "Changes saved"; reload the page and it's still there.
4. App (emulator, with `EXPO_PUBLIC_MAPBOX_TOKEN`): sign in as `mapmember`, open the Equipment tab (or leave and reopen it). Expect that machine on Level 1 where you dropped it.
5. App: open that machine, **Report a problem** → **Moved — not where the map shows**, write where it is, send. Admin **Equipment Issues** shows it with a **Moved** chip.

## Local layout (try placements without changing the database)

The admin Floor Map's **Local layout** switch (non-production admin builds) loads and saves machine positions in the backend repo's `venue/equipment-locations.json` instead of the database. Saves with it off go to the database as before. The file is keyed by machine code and level (the floor's `floorNumber`), so it works on any database, and it's committed like any other file. In the app, only someone who turns on **Settings → Developer → Local map layout** (dev builds) sees it; everyone else keeps the database layout. Both switches send the header `X-Map-Layout: local`.

The file only places machines whose codes exist in the database the backend is using: Neon's real machines and the map demo's 160 have different codes, so a layout made on one doesn't place the other's machines. Running this backend against Neon creates the building floors there on first start, and any level it doesn't have yet on a later one (`VenueFloorsInitializer`).

Automated: `mvn test -Dtest='LocalLayout*'`. Local saves go to the file and leave the database alone, only requests with the header see them, illustrative floors are refused, removing works, and the file stays sorted. Tests write `target/test-equipment-locations.json` (set in `application-test.properties`), never the repo file; `application-map-demo.properties` points the map demo back at the repo file.

Manual:

1. Start the backend from `urec-live-backend` (`./runall.sh` for Neon, or `./runall.sh --map-demo`) and the admin. The file path is relative to the backend's working folder; a backend without that folder (prod) answers local saves with 409.
2. Admin **Floor Map**: turn on **Local layout**. Expect the amber banner, and every machine not in the file under **Unassigned Equipment** (the file starts empty).
3. Drag a machine onto Level 1 and click **Save changes**. Expect "Changes saved", and `git diff` in the backend shows the machine in `venue/equipment-locations.json`. Turn the switch off: the machine is back where the database has it.
4. App: Profile → Settings → Developer → **Local map layout** on, then open the Equipment tab. Expect the machine where you dropped it. Turn it off and reopen the tab: the database layout again.
5. Move a machine without saving, then flip the switch: it asks to discard first, and **Cancel** leaves the switch as it was.

Known gap: live machine updates (someone checks in) still carry the database position, so with the app switch on, that machine can jump until the tab refetches (reopen it).
