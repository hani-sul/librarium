# Librarium

An offline book reader for Android (PDF and EPUB). Its home screen is a Victorian library, and its controls are the objects in the room. Arabic and English, following the phone's language.

- **Room layout:** every coordinate of `room.png` is in `room/RoomGeometry.kt`; replace the picture by editing that file only.
- **Book files:** `data/Vault.kt` is the only code that moves, returns or deletes them. Each step is journalled, so an interrupted move is finished or undone at the next start.
- **Sounds:** synthesised by `tools/make_sounds.py`; no recordings are used.
- **Font:** Amiri, under the SIL Open Font License (`docs/Amiri-OFL.txt`).

## Building

`./gradlew :app:assembleRelease` with JDK 17 or later and Android SDK 36. Signing reads `keystore.properties` and the key it names; neither is in the repository. Updates install over an existing copy only when signed with the same key.

`./gradlew :app:testDebugUnitTest` runs the tests; pictures of every screen are left in `app/build/room`.
