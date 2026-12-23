# Librarium: start here

An Android book reader (PDF, EPUB, CBZ, TXT) whose home screen is a Victorian library. Kotlin, Jetpack Compose, Room, DataStore, Readium 3.1.2. One module, `app`. The owner writes Arabic and works from a phone: answer in simple Arabic, without technical words.

## Rules that do not change

- **One signing key.** Every release is signed with the owner's `librarium-release.jks`. Never make another: phones would refuse the update. The key and `keystore.properties` are ignored by git; never commit, print or upload them. This repository is public.
- **Books are sacred.** An update must not touch the books, reading places or settings. A change to `data/Db.kt` needs a Room migration, tested. Only `data/Vault.kt` moves, returns or deletes book files, and journals each step.
- **Offline.** Only `data/Updates.kt` uses the internet. Books are kept from it in `reader/EpubReader.kt` and `data/Files.kt`. No accounts, advertising or tracking.
- **Arabic and English together:** every string in `res/values` and `res/values-ar`, every layout in both directions.
- The app's name shows under its icon only, never in the room.
- Do only what the owner asks; when a request conflicts with something here, say so.
- **Commits carry the owner's name only.** Before the first commit: `git config user.name "404 Not Found"` and `git config user.email "141285108+hani-sul@users.noreply.github.com"` (GitHub's hidden address, never the real one). No `Co-Authored-By`, session link or any other mention of an agent in commit messages. Leave older commits as they are; never rewrite history.
- **After every change, update `CHANGELOG.md`, and this file if it is no longer true.**

## Where things are

Under `app/src/main/java/com/hanisul/librarium/`:

| Path | What |
| --- | --- |
| `MainActivity.kt` | The one activity: pickers, permissions, going between room and reader |
| `AppModel.kt` | State and actions; `Sheet` is the paper on screen, `Note` a message |
| `room/RoomScreen.kt`, `room/Ambience.kt` | The room, its shelves and objects; sky, crow, smoke, clock |
| `room/RoomGeometry.kt` | Every coordinate of `room.png` |
| `reader/` | `EpubReader` (EPUB and TXT), `PageReader` (PDF and CBZ) |
| `ui/Paper.kt`, `ui/Sheets.kt` | The paper style and every sheet; `SettingsSheet` is there |
| `data/` | Database, settings, files, backup, updates |

`tools/make_sounds.py` makes the sounds (`docs/SOUNDS.md`). `tools/art/` drew the added pictures. `tools/art/film.py` makes the film and pictures in `docs/media` from `FilmTest`; run it again when the look changes. The player in `README.md` shows a copy the owner uploaded (GitHub plays no film kept in the repository; the copy hangs on the closed issue #1, which must not be deleted): when the film changes, ask the owner to upload the new one and send its `user-attachments` link.

## Building and testing

JDK 17 or later, Android SDK 36.

- `./gradlew :app:testDebugUnitTest`: all tests; pictures of every screen are left in `app/build/room`. Look at them.
- `./gradlew :app:assembleRelease`: signed when `keystore.properties` and the key are in the root folder, unsigned otherwise.
- EPUB pages need a real WebView, so check them on an emulator or phone. Android 9 and older misdraw some Compose blend modes: use colour filters.

## Publishing a version

1. In `app/build.gradle.kts` raise `versionCode` by one, and `versionName` (numbers and dots only).
2. At the top of `CHANGELOG.md` add `## <versionName> — <date>` with `### العربية` and `### English`, each a short list in plain words. This is what readers see in Releases and on the update sheet.
3. Run the tests, commit, push to `main`.
4. The owner presses **Actions → Publish a release → Run workflow**. `.github/workflows/release.yml` tests, builds, signs, checks the certificate and version, and publishes `Librarium.apk` as the release `v<versionName>`.

It stops with a clear message when the version is already published, has no notes, or the secrets are missing or wrong. The secrets are `KEYSTORE_BASE64` (the key file as base64) and `KEYSTORE_PROPERTIES` (the whole text of `keystore.properties`: `storeFile=librarium-release.jks`, `storePassword`, `keyAlias`, `keyPassword`).

The app compares its version with the latest release's tag, downloads the first `.apk` in it, and installs it only if the size, GitHub's SHA-256, the package name, a higher `versionCode` and the signing certificate are all right. So never publish an APK by hand under another key, and never delete the newest release without publishing a newer one.
