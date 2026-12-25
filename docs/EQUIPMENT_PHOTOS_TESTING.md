# Testing: pictures of machines (backend)

Branch `feature/equipment-map-card`, with the same name in the app and admin repositories.

Staff give a machine a picture in the admin site, and the app shows it in the bubble that opens when a member taps the machine on the map.

| Request | Who | What |
| --- | --- | --- |
| `POST /api/admin/equipment/{id}/photo` (multipart `file`) | admin of the machine's gym | A JPEG of at most 5 MB, replacing any earlier one. 413 too big, 415 not a JPEG, 400 unreadable, 404 unknown or deleted machine |
| `DELETE /api/admin/equipment/{id}/photo` | same | Back to no picture |
| `GET /api/machines/{id}/photo` | anyone | The picture, cached for a long time. 404 when there's none |

- The upload goes through the same checks as chat photos (`ChatMediaService.readJpeg`): decoded and saved again, which drops location and camera data, turns it upright and caps it at 2048 px.
- Reading needs no sign-in, because image loaders don't send the sign-in header. Only machine pictures can be read this way.
- The machine's `image_url` column holds `/api/machines/{id}/photo?v=<version>`. Each upload gets a new version, so phones drop their saved copy. **No database change.**
- Files go where chat photos go (`MEDIA_STORAGE`), under `equipment-photos/`. Replacing or removing a picture deletes the old file.

## Before deploying

Pictures must survive a redeploy: use `MEDIA_STORAGE=s3` (Cloudflare R2), or point `MEDIA_LOCAL_DIR` at a permanent disk. With the default folder on a container host, they vanish at the next deploy and the app goes back to its drawings.

## Automated tests

From a shell that never sourced `.env`:

```bash
mvn test -Dtest='EquipmentPhotoApiIntegrationTest,MediaStorageTest,ChatPhotosApiIntegrationTest'
```

Covers upload, replace, remove, the wrong file type, too large, a member and another gym's admin refused, the public read, and the address on floor-plan copies.

## Manual test

Prerequisites: a running backend, an admin account, a JPEG. The admin site is the easier way (`docs/EQUIPMENT_PHOTOS_TESTING.md` in the admin repository); this checks the API alone.

```bash
API=http://localhost:8080
TOKEN=<accessToken from POST $API/api/auth/login>
curl -s -H "Authorization: Bearer $TOKEN" -F file=@photo.jpg $API/api/admin/equipment/1/photo   # 200, imageUrl ends in /photo?v=...
curl -s -o got.jpg -w "%{http_code} %{content_type}\n" $API/api/machines/1/photo                   # 200 image/jpeg, no sign-in
curl -s -X DELETE -H "Authorization: Bearer $TOKEN" $API/api/admin/equipment/1/photo               # 200, imageUrl null
curl -s -o /dev/null -w "%{http_code}\n" $API/api/machines/1/photo                                 # 404
```

Try the upload without the header (401) and with a PNG (415).
