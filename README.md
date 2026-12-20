# CurbSpot

Android app for finding on-street parking and keeping track of where you parked.
Kotlin, Jetpack Compose, Google Maps, MVVM, Room, Hilt, AlarmManager, WorkManager, geofencing.

> **All parking data in this build is simulated.** Availability, curb rules, construction, signage,
> speed limits, speed bumps, school frontage and zone IDs are generated. Street names are real and
> coordinates approximate. Do not park by it: follow posted signs.
>
> The exceptions are Los Angeles meter sensors, which are live (see "Live meters" below), and New
> York curb rules, which are read from the city's sign data (see "Posted rules"). How full a curb is
> remains simulated everywhere else.

## What it does

- **Move-by time:** reads NYC's posted parking signs for the side of the street you chose and shows
  when you must move (street cleaning, timed bans, posted time limits). NYC 311 street-cleaning
  suspensions are taken into account. The time is shown only when every sign on that stretch was read.
- **Park here:** records your spot from GPS, shows the nearest address ("in front of" or "across
  from"), lets you adjust the pin, add a note and photo, and draws your chosen vehicle against the
  curb on the correct side.
- **Reminders:** alerts before you have to move, with your own leave-by time, a temporary-sign
  option, and an "end at a set time" option for when someone else moved the car.
- **Find and share your car:** navigate back to it, share the location with the photo, and browse a
  history of past spots.
- **Search and drive:** find parking near an address, store or landmark, follow your position while
  driving, and save home, work and favorites.
- **Maps:** one-way street arrows, live traffic, and light and dark map styles.

### Data sources

| | |
|---|---|
| **Real** | NYC Open Data (parking signs, fire hydrants, street centerlines and one-way direction, address points); NYC 311 street-cleaning suspensions; live Los Angeles meter sensors (LADOT) |
| **Simulated** | How full a curb is; San Francisco and Los Angeles parking rules; zone IDs |

Always follow the signs posted on the street.

## Setup

1. Install a current Android Studio with the Android SDK Platform 36. Use JDK 17 to 24; Gradle 8.14 does not run on Java 25.
2. In Google Cloud, enable **Maps SDK for Android** and create an API key. Restrict it to package
   `com.curbspot.app` and your signing certificate's SHA-1.
3. Open the project folder, then add to `local.properties` (see `local.properties.example`):
   ```
   MAPS_API_KEY=your_key_here
   ```
   Optional, for snow and emergency street-cleaning suspensions: sign up at
   https://api-portal.nyc.gov/signup/, subscribe to "NYC 311 Public Developers" and add the key:
   ```
   NYC_311_API_KEY=your_311_key
   ```
4. Sync and run on a device or emulator **with Google Play services** (API 26+).

```
./gradlew testDebugUnitTest assembleDebug
```

On macOS or Linux, run `chmod +x gradlew` first if the executable bit was lost on unzip.

### Build status

The Android build has **not** been run: the authoring environment could not reach the Android SDK or
the Maven repositories. What was checked there:

- The Android-free code (domain logic, session manager, mock feeds, street repository) compiled with
  Kotlin 2.2.20, and its 18 unit tests passed.
- All Kotlin files were parsed with no syntax errors. Android and Jetpack API calls and dependency
  version compatibility were reviewed by hand only, so expect the first sync to possibly need fixes.

Versions in `gradle/libs.versions.toml` are a deliberately conservative set, not the newest releases.

## Scripts and CI

- `create-curbspot.bat [folder]` (distributed separately) writes this project, builds it if an SDK
  and Java are present, and can create a private GitHub repository and push.
- `build-android.bat` (wrapper over `build-android.ps1`) builds locally: no argument for a debug
  APK, or any of `release`, `install`, `launch`, `clean`, `test`, `device=<serial>`, `jdk=<path>`.
  `release` needs `CURBSPOT_KEYSTORE`, `CURBSPOT_KEYSTORE_PASSWORD`, `CURBSPOT_KEY_ALIAS` and
  `CURBSPOT_KEY_PASSWORD`. Each build copies the APK to `dist\CurbSpot.v<version>.<build>.apk`
  (release builds to `dist\release\`).
- `push.bat "what changed"` raises the build number, commits, pushes and runs `check-ci.bat`.
- `version.properties` holds the version name (edit by hand) and the build number. Both show
  under Settings in the app.
- `.github/workflows/android.yml` runs the unit tests and builds a debug APK on every push.
- `check-ci.bat` waits for the run for the current commit, then saves the APK to `apk\` or the
  failing log to `ci-failure.log`. Needs git and a signed-in GitHub CLI. `/nowait` only reports.
- For Maps in CI builds, set the `MAPS_API_KEY` repository secret. The key is embedded in the APK,
  so keep it restricted.

## Try it

- **Search:** pick a city, enter an address such as `Valencia Street` with San Francisco selected.
- **Home and Work:** Favorites, "Save an address". They then appear as buttons on Search.
- **Head there:** search an address, tap "Head there", then "Open in Maps" for directions. On an
  emulator, play a route towards the address to see the alerts.
- **Night mode:** the sun/moon icon on Search, or Settings.
- **Reminders:** Park Here with a 15-minute duration and set the expiry warning to 10 minutes.
- **One-mile alert:** save a favorite, grant "Allow all the time", then on an emulator move the
  location more than a mile away and back. Delivery can lag by a few minutes, and repeat alerts for a
  favorite are held for 6 hours.

## Structure

```
app/src/main/java/com/curbspot/app/
  CurbSpotApp.kt, MainActivity.kt
  domain/            no Android imports
    model/           data classes
    logic/           estimator, curb schedule, reminders, history, VIN, money, distance
    repository/      interfaces used by ViewModels and the session manager
    ParkingSessionManager.kt
  data/
    source/          CityDataSources.kt  <-- live feeds plug in here
    source/mock/     simulated feeds
    repository/      street, Room, DataStore, geocoder, fused location
    local/           Room database
  background/        alarms, notifications, boot restore worker, geofences
  di/                Hilt modules (CityDataModule chooses mock or live)
  ui/                navigation, theme, components, permissions, one folder per screen
app/src/test/        unit tests
```

## Connecting real data

Implement an interface in `data/source/CityDataSources.kt` and change its `@Binds` line in
`CityDataModule` (`di/Modules.kt`). Screens don't change.

| Interface | Possible real source | Notes |
|---|---|---|
| `OccupancySource` | A commercial availability provider | Los Angeles meter sensors are already connected, separately, through `LiveParkingRepository`. |
| `CurbRulesSource` | New York signs, hydrants and suspensions are connected (see "Posted rules"). | Add each new year of DOT holidays to `SuspensionCalendar`. |
| | San Francisco: "Street Sweeping Schedule" (`yhqp-riqs`) and "Parking regulations" (`hi6h-neyh`) on data.sfgov.org | |
| | Los Angeles: "LADOT Metered Parking Inventory & Policies" on data.lacity.org | Rates, time limits and meter IDs. |
| `StreetGeometrySource` | City street centerline data | Curb capacity usually has to be derived. |
| `StreetWorksSource` | City street-works or excavation permit data | A permit is not proof a lane is closed. |
| `RoadAttributesSource` | City DOT speed-limit and traffic-calming inventories | |

The last three rows are categories: no specific dataset was verified for them. School frontage rules
come from posted signs. No public feed of pay-by-phone zone IDs was identified; ask the city's meter
operator. Check each dataset's license and freshness before shipping.

`StreetRepositoryImpl` is where caching, timeouts, offline behaviour and a "no data" state belong.
The UI currently assumes a feed always answers. Set `OccupancySource.isSimulated = false` only for
observed data.

## How it behaves

- **Estimate:** open spaces = capacity x (1 - occupancy), zeroed for a side under construction,
  no-standing or cleaning. Chance = 1 - e^(-expected), capped at 97%. It is an uncalibrated heuristic.
- **Posted rules (New York, real data):** "Parking Regulation Locations and Signs" (`nfid-uabd`)
  is read around the searched point, matched to the block by street name and position, and turned
  into stretches of legal and illegal curb (20 ft a car). Signs the app cannot read, including
  seasonal ones, are marked "check the posted signs" and their curb is not counted. Curb within
  15 ft of a hydrant (`5bgh-vtsn`) is taken out. Driveways, temporary signs and construction are not taken out, and the block's far end is assumed
  to be 20 ft past its last sign. Where no block is matched, or the service cannot be reached, the
  rules are the made-up ones and are labelled as demo data.
- **Move by:** where every sign on the parked side was read, the app gives the first time that side
  stops being legal (street cleaning, a timed ban or a posted time limit) and reminds you before
  it. It counts every rule on the side, so it can be earlier than your exact spot needs.
- **Suspensions:** NYC DOT's published 2026 and 2027 holiday dates are built in. With a 311 key,
  announced snow and emergency suspensions are added. They affect street cleaning only.
- **Weak signal:** downloaded signs and hydrants are kept on the phone and reused for 7 days, or up
  to 90 days when the download fails.
- **Street sides:** the direction a street runs comes from looking up a second house number on it,
  falling back to the Manhattan grid. When neither works, the app says the side names are unconfirmed.
- **Guided tour:** on first launch a card walks through Search, a block and Head there, Parking,
  History, Favorites, Vehicle and Settings, each over its own screen. Replay it from Settings.
- **Parking without a search:** the block is found from the car's position and you are asked which
  side you are on. It needs a connection. Cleaning reminders follow only where posted-sign data
  matched.
- **Car position:** Park Here listens to GPS for up to 8 seconds, keeps the most accurate reading and
  lets you move the pin. History keeps each spot with a note and an optional photo.
- **Vehicle picture:** choose one on the Vehicle tab to replace the plain marker. Within 30 degrees of
  up, down, left or right it uses the straight drawing, tilted onto the street; otherwise an angled
  one. There is a drawing for each of the eight directions. "Turn it around" corrects it.
- **Live meters (Los Angeles, real data):** Find parking shows which metered spaces with a sensor are
  vacant within about 300 m, from the LADOT occupancy and inventory datasets on data.lacity.org.
  Readings older than 24 hours are ignored, since many are days old. Where sensors report, their vacant count is the
  headline number and replaces the estimate in "Head there" alerts. The searched or browsed
  location is sent to that service. Other estimates and curb rules are still simulated.
- **Sharing:** "Share location" on the parked car or a history entry sends the address, a Google Maps
  link, the times and your note, with the parking photo attached if you took one. Some apps drop the
  text when a picture is attached.
- **One-way streets (New York City, real data):** zoomed-in maps show faint traffic arrows from the
  NYC Street Centerline on NYC Open Data, and Park Here faces the vehicle with the traffic. The area
  being viewed is sent to that service. Elsewhere two-way traffic is assumed.
- **Destination:** the building pin marks the address. In New York the parking blocks are placed on
  the nearest street from the NYC Street Centerline, so the searched location is sent to NYC Open Data.
- **Head there:** a foreground service follows the drive, alerts within 800 m and 150 m of the address
  (straight-line), and ends on arrival, when a spot is saved, on Stop, or after 2 hours. It needs
  precise location, not background location. Estimates are simulated.
- **Car Bluetooth:** choose your car in Settings to be asked to save the spot when the phone
  disconnects from it.
- **Marker colour:** red at 0 spaces through yellow to green at 6 or more.
- **Reminders:** exact alarms when allowed, otherwise inexact and possibly late. Alarms are restored
  after reboot, app update and clock changes. A force-stopped app gets nothing until reopened.
- **Permissions:** notifications are requested when you start parking or head somewhere; background location only after
  an in-app disclosure.
- **Privacy:** data stays on the device; backup and device transfer are disabled. The database is not
  separately encrypted.

## Limits

- One active session and one vehicle. Vehicle details are stored but not used elsewhere.
- Cleaning reminders need a session started from a spot with rules and a side selected.
- Outside New York, and for New York years after 2027, suspensions cover only Jan 1, Jul 4 and
  Dec 25.
- At most 100 favorites get geofences. Home and Work have no one-mile alert.
- A trip is not restored if Android stops the app. Publishing with the location foreground service
  needs a declaration in the Play Console.
- Android 14+ lets users swipe away the ongoing timer notification.
- UI strings are hardcoded in English. There are no instrumented or UI tests.
- The database is at version 4, with migrations from 1, 2 and 3. None has an instrumented test.

## Before publishing on Google Play

Background location needs a Play Console declaration, a privacy policy and usually a demo video.
If it is rejected, remove `ACCESS_BACKGROUND_LOCATION` and the geofence feature.
