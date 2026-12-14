# Equipment photo review

The admin Floor Map supports Photo Review on active building floors. Open a level and select Photo Review, or visit `/floor-map?review=2`. Save or discard ordinary floor edits first. Import a ZIP containing `inventory.json` and the JPEG files it references. The survey uses the existing floor's pixels, with x increasing right and y increasing down. The Level 2 venue uses 2480 × 900 at 20 pixels per metre.

Draft changes and reference images live in IndexedDB under the current browser origin, API, gym, admin username and floor. Use one tab at a time. Backup includes the photos. Keep ZIP files private. Clear the draft using Discard or finish publishing. Signing out leaves the local draft available to the same login. Browser site-data removal will erase it.

Use the review state filter to inspect conflicts, match existing machines, remove duplicate sightings and check estimated positions. A catalog edit affects all copies of a type, including other floors. Existing public exercises are linked by name. New exercises require a primary muscle. Confirm each physical pin. Review the change summary before publishing. If the catalog changed, back up the draft and reconcile it against the current floor. This restores current published coordinates on matching copies and clears confirmation flags.

## API and rollout

Apply the numbered placement migration before the photo review migration on PostgreSQL. Run the legacy coordinate backfill only at upgrade. Review old illustrative floors separately. Deploy backend before clients. All import routes are admin-only under `/api/admin/floor-plans/{id}`.

- GET `import-context` returns the current revision, gym, catalog, available movements, saved pins and copy numbers used elsewhere.
- POST `validate-import` checks the proposed types, confirmed pins, explicit removal keys and revision without writes.
- POST `publish-import` repeats validation while holding a floor lock. Catalog creation, exercise links and placement replacement commit together. A stale revision returns 409. Reference images and notes are excluded from both requests.
- Member and admin floor queries return numbered copies, with shared equipment details via typeId. Saved copies have no individual live status.

## Isolated local preview

Run from the backend checkout with JDK 21 and Maven. This starts only the test and map-demo profiles using local file-backed H2.

```sh
bash scripts/run-local-standalone.sh --spring.profiles.active=test,map-demo --server.port=18120 \
  "--spring.datasource.url=jdbc:h2:file:$PWD/tmp/photo-review-v1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1" \
  --spring.jpa.hibernate.ddl-auto=update
```

In the admin checkout run `npm start -- --port 4212 --host localhost`. In the app checkout run `BROWSER=none EXPO_PUBLIC_BACKEND_ORIGIN=http://localhost:18120 npx expo start --web --localhost --port 18121`. Use the map-demo accounts on localhost only.

## Rebuilding the private Level 2 package

The draft inventory and checklist are in `tools/floor2`. To regenerate them and the private ZIP, run `python3 path/to/urec-live-backend/tools/floor2/build.py` from the folder containing the survey workbook with openpyxl installed. The script reads the original Photos-1-001.zip under ~/Downloads/mapreferenceimages/Floor2. Keep the photo archive and browser backups out of source control.
