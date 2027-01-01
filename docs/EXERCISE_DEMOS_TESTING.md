# Testing: 3D exercise demos (backend)

Branch `feature/exercise-demo-views`, with the same name in the app repository. It's stacked on `feature/equipment-map-card`.

Exercises can have a demonstration: one repetition as a small looping picture (animated WebP), from three angles. The app plays it on the exercise page, the machine page and after calling staff. Rendering and publishing happen in the app repository, in `tools/exercise-demos`.

- `src/main/resources/exercise-demos/manifest.json` lists the approved demos. An exercise has a demo when it's in there. **No database change.**
- The pictures are in the same storage as chat photos (`MEDIA_STORAGE`), under `exercise-demos/`.

| Request | Who | What |
| --- | --- | --- |
| `GET /api/exercise-demos/{key}/{file}` | anyone | A picture named in the manifest, `image/webp`, cached for a year. Anything else is a 404, even if it's in storage |

These responses have a new field `demo`, null for an exercise without one: `GET /api/exercises`, `GET /api/exercises/{id}`, `GET /api/machines/{id}/exercises`, `GET /api/machines/code/{code}/exercises`, `GET /api/machines/exercises/muscle/{group}` and each of `demos` on help requests.

```json
{"lead": "side", "loopMs": 7000, "views": [
  {"view": "front", "label": "Front", "url": "/api/exercise-demos/…/front-….webp", "posterUrl": "/api/exercise-demos/…/front-poster-….webp"}]}
```

Which exercise gets which demo (`ExerciseDemoService`):

1. Its key in `gym_exercise_catalog` decides.
2. Without a row there, its name or an alias does. The manifest leaves out names that two exercises share.
3. A member's own exercise never gets one.
4. A real GIF set by an admin wins: then `demo` is null and the app shows the GIF.

Help requests also get the demo's best view as `gifUrl`, with `gifPlaceholder: false`, so older app versions play that.

## Before deploying

Deploy this before the app, and publish the pictures to the storage that server uses (`tools/exercise-demos/README.md` in the app repository). Until then the app shows its "couldn't load" state for these exercises. Production needs `MEDIA_STORAGE=s3` or a permanent disk, or the pictures vanish at the next deploy.

## Automated tests

From a shell that never sourced `.env`:

```bash
mvn test -Dtest='ExerciseDemo*,HelpDemoLinksTest,MachineApiIntegrationTest,ChatMediaServiceTest'
```

Covers the manifest, matching by key, name and alias, members' own exercises, an admin's GIF, reading without signing in, chat photos staying out of reach, the older fields, and the number of queries.

## Manual test

Prerequisites: both repositories next to each other on this branch, and a running backend with `MEDIA_STORAGE=local`. The three pilot demos are committed in the app repository, so nothing has to be rendered.

1. Put the pictures in the backend's local storage:

   ```bash
   mkdir -p ~/.urec-live/chat-media/exercise-demos
   cp -R ../urec-live-app/tools/exercise-demos/pilot/{barbell-back-squat,barbell-bench-press,lat-pulldown} ~/.urec-live/chat-media/exercise-demos/
   ```

2. Find the squat and its pictures:

   ```bash
   API=http://localhost:8080
   curl -s "$API/api/exercises?search=back%20squat" | python3 -m json.tool | grep -A 30 '"demo": {'
   ```

   `lead` is `side`, and there are three views.

3. Open `$API` followed by one of the `url`s in a browser: the figure squats in a loop, without signing in.
4. Change a letter in that address, or try `$API/api/exercise-demos/chat-media/anything.jpg`: 404.
5. In the admin site, give the squat a GIF address (`https://…/something.gif`) and repeat step 2: `demo` is null. Clear it again: the demo is back.
6. Search for an exercise without a demo, such as `leg press`: `demo` is null and everything else is as before.
