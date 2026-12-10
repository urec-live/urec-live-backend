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

The admin Floor Map's **Local layout** switch (non-production admin builds) works like a dress-up game. Every database machine becomes a type in the **Equipment catalog**, and admins place as many numbered copies of it as they like ("Leg Curl Machine 1 #1", "#2", …). The copies are saved only in the backend repo's `venue/equipment-locations.json`, and the database never changes. Saves with the switch off go to the database as before. The file is keyed by machine code, copy number and level (the floor's `floorNumber`), so it works on any database, and it's committed like any other file. Copies aren't real machines: they show "No live status" in a neutral blue-grey, and opening one opens the machine it copies. In the app, only someone who turns on **Settings → Developer → Local map layout** (dev builds) sees them; everyone else keeps the database layout. Both switches send the header `X-Map-Layout: local`.

The file only places machines whose codes exist in the database the backend is using: Neon's real machines and the map demo's 160 have different codes, so a layout made on one doesn't place the other's machines. Running this backend against Neon creates the building floors there on first start, and any level it doesn't have yet on a later one (`VenueFloorsInitializer`).

Automated: `mvn test -Dtest='LocalLayout*'`. Local saves go to the file and leave the database alone. A floor's save replaces that level's copies (an empty list clears it) and needs each copy's number, 1 to 999, once. Only requests with the header see the copies, each with an id that can't match a real machine (`-(machine id × 1000 + copy)`), the machine's id as `typeId`, the name `<machine> #<copy>` and the status "No live status". The catalog (unassigned list) lists every machine. A local remove (DELETE) is refused, so it can't reach the database. Illustrative floors are refused, and the file stays sorted. Tests write `target/test-equipment-locations.json` (set in `application-test.properties`), never the repo file; `application-map-demo.properties` points the map demo back at the repo file.

Manual:

1. Start the backend from `urec-live-backend` (`./runall.sh` for Neon, or `./runall.sh --map-demo`) and the admin. The file path is relative to the backend's working folder; a backend without that folder (prod) answers local saves with 409.
2. Admin **Floor Map**: turn on **Local layout**. Expect the amber banner, and every machine under **Equipment catalog**. The file starts empty, so the floors have no copies.
3. Drag a machine from the catalog onto Level 1, twice. Expect two blue-grey markers, named "<machine> #1" and "#2" on hover, and the machine still in the catalog.
4. Click the machine in the catalog. It's highlighted, and the sidebar says "Click the floor to add … · Esc to stop". Click the floor three times: three more copies (#3 to #5). Drag the map to pan: no copy is added. Press Esc: clicks no longer add copies.
5. Click a copy: it gets a purple outline. Press Ctrl+D (⌘D on a Mac): a copy appears next to it, with the next free number. Press Delete: the selected copy goes. Drag another copy onto the catalog: it goes too. Hover a copy and click its ×: gone.
6. Press Ctrl+Z (⌘Z on a Mac) twice, then click **Undo** in the toolbar once. The last three changes from step 5 come back in reverse order: the × removal, the drag back to the catalog (the copy returns where it was, selected), then the Delete. A drag counts as one step, however far it went. Keep undoing to the start: "Unsaved changes" goes away and **Undo** greys out. Add a few copies again for the next step. Ctrl+Z in the search box undoes typing, not the map.
7. Click **Save changes**. Expect "Changes saved", and `git diff` in the backend shows the copies in `venue/equipment-locations.json` (`code`, `copy`, `level`, `x`, `y`). Reload the page: they're all still there, and **Undo** is greyed out (saving starts a fresh history). Turn the switch off: the database layout, unchanged.
8. Turn the switch back on. Remove a saved copy with Delete. Expect "Unsaved changes". Click another floor: it asks to discard. Click **Discard changes**, then go back: the copy is there again. Remove every copy on a floor and save: the file lists none on that level.
9. Remove copy #2 of a machine and add a new copy of the same machine. It takes the number #2 again.
10. App: Profile → Settings → Developer → **Local map layout** on, then open the Equipment tab. Expect one blue-grey marker per copy where you placed it, the copies by name ("#n") in the list, and no machine you didn't copy. Tap a copy, then **View equipment**: the page of the machine it copies. Turn the switch off and reopen the tab: the database layout again.
11. Move a copy without saving, then flip the switch: it asks to discard first, and **Cancel** leaves the switch as it was.

