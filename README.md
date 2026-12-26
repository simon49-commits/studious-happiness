# Location Switcher

An Android app that feeds a location you choose to your own phone, using Android's official mock-location feature. For testing apps, development and privacy. Built for the OnePlus 12 (Android 14 or newer).

## Read this first: what it can't do

- **Not every app accepts it.** Android marks each simulated location as a mock. Apps can check for that and refuse it. This app doesn't hide the mark.
- **Your IP address doesn't change.** Websites and apps can still place you by it.
- **Your Wi-Fi and cell connections don't change.** Apps that look at nearby networks, and your carrier, can still locate you.
- **It doesn't replace every signal.** Apps can also use your SIM country, time zone, account history or Bluetooth beacons.
- **Android keeps the final say.** The app works only while it is selected as the mock location app in Developer options, and only while Location is on.

## Install the APK

1. Copy the APK to the phone, or download it there.
2. Tap it. If Android asks, allow your browser or file manager to install unknown apps.
3. If Play Protect warns about an unknown developer, choose **More details > Install anyway**. The APK isn't from the Play Store.

## Set up a OnePlus 12

Menu names can differ slightly between OxygenOS versions. The app's Settings screen opens each of these pages for you and shows a check mark when a step is done.

1. **Turn on Developer options.** Settings > About device > Version > tap **Build number** 7 times and enter your PIN.
2. **Choose this app.** Settings > System & updates > Developer options > **Select mock location app** > Location Switcher.
3. **Keep Location on** in Quick Settings.
4. **Recommended: stop OxygenOS closing the app.** Settings > Apps > App management > Location Switcher > Battery usage > **Allow background activity**.

### OxygenOS behaviour to know about

- OxygenOS limits background apps more than stock Android. If a simulation stops by itself, do step 4 and lock the app in the Recents screen.
- In deep sleep (screen off, phone still) updates can slow down. The last simulated location stays in place.
- Turning Developer options off, or picking another mock app, ends the simulation. **Press Stop first.** If you don't, Android can keep the last simulated point until you select Location Switcher again and open it, or restart the phone.
- After you press Stop, some apps show the old point until they get a fresh GPS fix. Going outdoors or reopening the app helps.

## Use it

- **Home:** shows the selected location, Start/Stop, live status and quick switching.
- **Saved:** add, edit, delete and search locations. A location saved without a name becomes "Location 1", "Location 2" and so on.
- **Map:** tap to drop a pin and drag to move it. Search by city, address or coordinates such as `49.8951, -97.1384`.
- **Settings:** setup steps, accuracy (1 to 100 m), update interval (0.5 to 10 s), providers and privacy.

Selecting another location while a simulation is running switches to it immediately.

## Privacy

- Saved locations are in a Room database on the phone. Cloud backup and phone-to-phone copy are turned off.
- No account, analytics, ads or background collection.
- The app doesn't ask for location permission, because it never reads your real location.
- It goes online only if you turn on online maps. Then:
  - Map tiles come from OpenFreeMap, which sees your IP address and the area you view.
  - Address searches go to Nominatim when you press Search or Look up address. It sees your IP address and that text or point.
- With online maps off, you still get an outline world map, about 7,300 cities, coordinates, saved locations and the simulation itself.

| Permission | Why |
|---|---|
| ACCESS_MOCK_LOCATION | Lists the app under Select mock location app |
| FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE | Keeps the simulation running while you use other apps |
| POST_NOTIFICATIONS | Shows the "Simulating" notification with a Stop button |
| INTERNET, ACCESS_NETWORK_STATE | Map tiles and address search, only when turned on |

## Map and search services: no API key needed

- **Map:** [MapLibre Native](https://maplibre.org/projects/native/) drawing [OpenFreeMap](https://openfreemap.org/quick_start/) tiles. No key or sign-up. To use a provider that needs a key, change the two style URLs at the top of `ui/MapCanvas.kt`; the key usually goes in the URL.
- **Address search:** [Nominatim](https://nominatim.org/), run by the OpenStreetMap Foundation. No key, but its **[usage policy](https://operations.osmfoundation.org/policies/nominatim/)** is strict: at most 1 request per second across all users of the app, no search-as-you-type, no bulk lookups, a User-Agent that identifies the app, and visible attribution. Don't send it personal or confidential data. The app follows these rules. The public server is fine for personal use. If you give the app to many people, run your own server and set it under Settings > Search server.
- **Offline map and cities:** [Natural Earth](https://www.naturalearthdata.com/), public domain.

## Build it

You need Android Studio Ladybug (2024.2.1) or newer and an internet connection for the first build.

1. Android Studio > **Open** > choose this folder and wait for Gradle to finish.
2. On the phone, turn on USB debugging in Developer options and plug it in.
3. Press **Run**.

Or from a terminal: `./gradlew assembleDebug`. The APK goes to `app/build/outputs/apk/debug/app-debug.apk`.

Street names can be missing from the online map on some emulators ([MapLibre issue 3648](https://github.com/maplibre/maplibre-native/issues/3648)). If so, start the emulator with `-gpu swangle_indirect`.

Tests: `./gradlew testDebugUnitTest` on the computer, `./gradlew connectedDebugAndroidTest` on an emulator or phone. The second one clears the app's saved locations.

`debug.keystore` is a shared debug key so new builds install over old ones. It is public, so create your own key before you distribute the app.

## Where things are

| Path | What |
|---|---|
| `sim/MockEngine.kt` | All mock-location calls (LocationManager test providers) |
| `sim/SimulationService.kt` | Foreground service that sends updates |
| `data/` | Room database and preferences |
| `geo/` | Coordinate reading, offline cities, address search |
| `ui/` | The four screens, map and theme |
