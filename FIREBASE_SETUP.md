# MEDORA Firebase setup and verification

The Android app uses Firebase project `medora-e42d6` with application ID `com.medora.app`.

## Current integration

- Firebase Authentication uses email and password. Account creation sends an email verification link; MEDORA requires a verified email before syncing medication data.
- Firestore stores the signed-in owner's medications, schedules, and dose occurrences under `users/{uid}/...`.
- The app remains local-first with Room. The first cloud link requires an explicit confirmation. A later network or Firebase failure does not remove the on-device database.
- Firestore rules are in `firestore.rules`. They allow verified owners to read/create/update documents under their own UID only. Deletes and all other paths are denied. Caregiver sharing is not enabled by these rules.
- The Firestore rules were deployed to `medora-e42d6` on 2026-11-29. The database is the `(default)` Native Firestore database in `asia-south1`.

## Firebase Console checks

In Firebase Console, open project `medora-e42d6`:

1. Under **Authentication → Sign-in method**, confirm **Email/Password** is enabled.
2. Under **Authentication → Settings → Authorized domains**, keep the required Firebase domains enabled for email verification links.
3. Under **Firestore Database → Rules**, confirm the deployed rules match `firestore.rules`.
4. In MEDORA, create or sign in to an account, open the verification email, return to the app and refresh verification status.
5. Open **Profile → Link device and back up data**, review the consent prompt, and confirm. Then add or update a medicine and use **Sync now**.
6. Verify the records appear only under that authenticated user's `users/{uid}/medications`, `schedules`, and `occurrences` paths.

Do not manually relax the rules or add client-side caregiver grants. A future caregiver feature needs a trusted backend and separate rules review.

## Build and tests

From the project root, run `gradlew.bat :core:verifyCore :app:assembleDebug`. Core tests cover dose status merge behavior; an actual Authentication sign-in and Firestore write still require a valid verified Firebase account on a device with network access.
