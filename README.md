# Librarium

An offline book reader for Android (PDF, EPUB, CBZ and plain TXT). Its home screen is a Victorian library, and its controls are the objects in the room. Arabic and English, following the phone's language unless one is chosen in Settings.

- **Room layout:** every coordinate of `room.png` is in `room/RoomGeometry.kt`; replace the picture by editing that file only.
- **Book files:** `data/Vault.kt` is the only code that moves, returns or deletes them. Each step is journalled, so an interrupted move is finished or undone at the next start.
- **Room life:** the sky, the crow, the lamp's flicker, the smoke and the watch hands are in `room/Ambience.kt` and go by the phone's clock.
- **Pictures:** the lamp shade, the pen and the added covers were drawn with the scripts in `tools/art`. They are kept for reference: paths at their top must be set first. `watch.py` (the watch seen close) and `icon.py` (the launcher icon) run as they are; usage is on their second line.
- **Sounds:** made by `tools/make_sounds.py`, mostly from free recordings; sources and licences are in `docs/SOUNDS.md`.
- **Font:** Amiri, under the SIL Open Font License (`docs/Amiri-OFL.txt`).

## Building

`./gradlew :app:assembleRelease` with JDK 17 or later and Android SDK 36. Signing reads `keystore.properties` and the key it names; neither is in the repository. Updates install over an existing copy only when signed with the same key.

`./gradlew :app:testDebugUnitTest` runs the tests; pictures of every screen are left in `app/build/room`.
