# NFC Vault

Scan NFC tags, save them on your phone, and share a saved tag's content by holding your phone against another one.

Kotlin, Jetpack Compose, Room, Android 14 or newer. No internet permission and no account.

## Install the APK

1. Download `NFC-Vault.apk` on the phone and open it.
2. If Android blocks it, allow installs from the app you opened it with.
3. Turn on NFC in the phone's settings.

## Build it yourself

- **Android Studio:** open this folder, let Gradle sync, then press Run.
- **Command line:** `./gradlew assembleRelease`. The APK is in `app/build/outputs/apk/release/`.
- **GitHub:** pushing to `nfc-vault`, `main` or `master` runs `.github/workflows/build-nfc-vault.yml`, which puts the APK on the `nfc-vault` release.

`sideload.keystore` is a shared key that lets a new build install over an old one. Its password is in the build file, so treat it as public. Make a private key before publishing to Google Play.

## Test between two OnePlus 12 phones

Install the app on both. Both phones need NFC on, be unlocked, and have thick or metal cases removed.

**Phone A (shares)**

1. Tap **Scan a tag**, hold a tag to the back, name it and save it. With no tag handy, go to **My Tags**, tap **+** and make one with a link.
2. Open the tag and tap **Share from this phone**. Leave the app open.

**Phone B (reads)**

1. Tap **Scan a tag**.
2. Hold the phones back to back with the camera areas touching. Keep still for 1 to 2 seconds.
3. The record appears. Phone A shows **Sent once**.

Then check these:

| Test | Expected result |
|---|---|
| On A, choose a different tag in **Emulator**, separate the phones, tap again | B gets the new content |
| Tap **Stop sharing** on A, tap again | B finds no NDEF content |
| Share a link, and tap B while B is on its home screen | Android on B offers to open the link, without NFC Vault |
| Lock A with its screen on, tap again | B finds no content, unless **Share while locked** is on |
| Swap the phones | Works the same way |

### If B sees nothing

- Move the phones slowly. The antennas are small and need to overlap.
- Make sure B is on the **Scan a tag** screen and A shows **Ready**.
- On Android 14, A can't stop looking for tags itself, so both phones may try to be the reader. Separate them for two seconds and try again. On Android 15 and newer the app turns A's reader off while sharing.
- If the Emulator tab says another app handles NDEF tags, keep NFC Vault open while sharing.

## What Android can and can't do

| Tag | Scan and save | Share from the phone |
|---|---|---|
| Type 4 with NDEF | Yes | Content yes. UID no |
| Type 2 (NTAG, Ultralight) with NDEF | Yes | Content only, served as a Type 4 tag |
| Type 5 / NFC-V, FeliCa, MIFARE Classic with NDEF | Yes, if the phone's chip supports it | Content only, served as a Type 4 tag |
| Tag with no NDEF | Technical details only | No |
| Bank, transit and secure access cards | Technical details only | No. Their keys can't be read |

- Android's Host Card Emulation works only on top of ISO-DEP (ISO 14443-4). Type 2, Type 5, FeliCa and MIFARE Classic work below or outside that layer, so an app can't imitate them.
- Android picks the UID during emulation, usually a new random one per tap. Readers that check the UID won't accept the phone.
- A phone can't scan and emulate at the same moment. Scanning pauses sharing, and sharing resumes afterwards.
- The screen must be on.
- The shared tag is read-only and holds up to 32,765 bytes.

## How emulation works

`VaultHceService` registers AID `D2760000850101` and passes each command to `Type4TagEmulator`:

| Reader sends | Phone replies |
|---|---|
| SELECT AID `D2760000850101` | `9000`, or `6A82` when sharing is off |
| SELECT file `E103`, READ BINARY | Capability container, mapping version 2.0 |
| SELECT file `E104`, READ BINARY | 2-byte length, then the NDEF message |
| UPDATE BINARY | `6982`, read-only |
| Anything malformed or unknown | `6700`, `6A86`, `6B00`, `6D00` or `6E00` |

On the scanning side, `TagReader` uses Android's own NDEF result. If Android didn't detect NDEF on an ISO-DEP target, `Type4TagReader` runs the same steps itself.

## Tests

- `./gradlew testDebugUnitTest`: APDU replies, NDEF encoding, malformed input, backups.
- `./gradlew connectedDebugAndroidTest`: database, HCE registration and the screens, on a device or emulator.

The Barlow font is used under the SIL Open Font License (`BARLOW-FONT-LICENSE.txt`).
