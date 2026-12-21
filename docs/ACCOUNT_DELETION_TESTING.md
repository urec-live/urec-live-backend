# Testing: account deletion gaps

Branch `fix/account-deletion-gaps`, backend only. No API, schema or client change: the app and admin site call the same endpoints as before.

**1. Body measurements are deleted explicitly.**
- `AccountDeletionService.delete` now runs `delete from member_weigh_ins` and `delete from member_measurements` for the account.
- The 2026-12-16 migration creates both tables with `ON DELETE CASCADE`. A database whose tables were created another way (for example by `ddl-auto=update` before that migration ran) may not have it, and the user delete would then fail.
- The explicit deletes work whichever way the tables were made.

**2. Deleting a user from the admin site deletes all their data.**
- `DELETE /api/admin/users/{id}` (admin Users page, Delete) used to do a plain `userRepository.delete`. For any member with workouts, chat messages or other records that failed on a foreign key, and staff saw "Failed to delete user".
- It now calls `AccountDeletionService.delete`, the same code as deleting from the app (`DELETE /api/auth/account`). So it also queues the member's chat photos for removal from storage and signs out their open WebSocket sessions.
- The delete is still logged as `ADMIN_DELETE_USER`, but under the staff member's username, with "Permanently deleted a member account". It used to store the deleted member's username, after the deletion, so the activity log kept a personal identifier of a deleted account (the privacy policy says activity records are covered).
- Staff need this for deletion requests that arrive by email from the website.

## 1. Automated tests

Run in a Git Bash window that has never loaded `.env` (an exported `SPRING_DATASOURCE_URL` overrides the tests' H2 database):

```bash
mvn test -Dtest='!UrecLiveBackendApplicationTests' -Dsurefire.failIfNoSpecifiedTests=false
```

`controller/AccountDeletionApiTest` (3 tests, on in-memory H2):

| Test | What it covers |
|---|---|
| `deletingFromTheAppRemovesAllOfTheMembersDataAndNoOneElses` | Member A and member B each get a workout session with a set, a plan with a day and an item, measurements and a weigh-in, a badge, a help request, an issue report, an activity-log entry, a community message with a reaction, and an uploaded photo. A and B also DM each other (B sends A a photo), react to and report each other's messages, and block each other. A deletes their account through `DELETE /api/auth/account`. Every one of A's rows is gone. B's own rows are exactly as they were before A joined in. After the media purge job runs, A's photo and the photo B sent A are removed from storage, and B's other photo is kept. A can't sign in. |
| `staffDeletingFromTheAdminSiteRemovesAllOfTheMembersDataAndNoOneElses` | The same, but an admin deletes A through `DELETE /api/admin/users/{id}`. With the old `userRepository.delete` this returned 404. Also checks that no `activity_log` row names A afterwards, and that the delete is logged once under the admin's username. |
| `deletesOnlyTheConfirmedAccountAndRejectsItsOldTokensAfterReregistration` | Unchanged: the confirmation and token checks. |

The H2 test schema gets the measurement cascade from the entity mapping (`@OnDelete`). So these tests pass with or without the explicit measurement deletes. Those deletes are for a Postgres database whose tables don't have the cascade.

## 2. Manual test

Prerequisites: the backend restarted from this branch against a **development** database (not production), the app connected to it, and an admin account for the admin site (`http://localhost:4200`). Health check: `GET http://localhost:8080/api/auth/test`.

1. **Delete from the app.** In the app, register member A. Log a workout, save a plan, enter weight and height in the profile, send a community message and a chat photo. Go to Profile → Settings → Delete account, type `DELETE` and confirm.
   - Expected: the app signs out. Signing in as A fails.
2. **Delete from the admin site.** Set up member B the same way (a workout, a chat message, measurements). In the admin site open Users, find B, press Delete and confirm.
   - Expected: "User deleted", and B is gone from the list. Signing in as B fails. If B was signed in, the app's live connection is closed.
   - The admin Activity page shows your admin username with "Permanently deleted a member account", and no entry names B.
   - Before this fix: "Failed to delete user", and the backend log shows a foreign key error.
3. **Optional, in the database:** for each deleted account's id and username, these return no rows: `workout_sessions`, `workout_plans`, `member_measurements`, `member_weigh_ins` (by `user_id`), `community_messages` (by `sender_username`) and `activity_log` (by `username`). `account_media_deletions` holds their photo keys until the purge job (every minute) removes them from storage.
