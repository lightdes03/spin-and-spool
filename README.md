<p align="center">
  <img src="docs/hero_vinyl.png" width="46%" alt="Turntable">
  <img src="docs/hero_cassette.png" width="42%" alt="Cassette">
</p>

<h1 align="center">Spin &amp; Spool</h1>
<p align="center"><b>A retro live wallpaper made especially for the HiBy R4.</b><br>Your music on a spinning record and a turning tape. It plays along with whatever song HiBy Music is playing.</p>

<p align="center">
  <img src="docs/screenshots/lock_vinyl.png" width="23%" alt="Lock screen, vinyl">
  <img src="docs/screenshots/home_vinyl.png" width="23%" alt="Home screen, vinyl">
  <img src="docs/screenshots/cassette_play.png" width="23%" alt="Home screen, cassette">
  <img src="docs/screenshots/cassette_paused.png" width="23%" alt="Paused">
</p>

## Made for the HiBy R4

Spin &amp; Spool was designed, sized and tested on the HiBy R4 digital audio player with HiBy Music. The layout fits the R4 screen, and the dark grille leaves room for its lock-screen clock and music controls. It also runs on other Android 10+ devices, where tall screens get extra grille.

## Features

**Vinyl**
- The album cover becomes the record label and spins at 33⅓ rpm while music plays.
- The tonearm swings onto the record, moves inward as the song goes on, and returns to its rest on pause.
- A red strobe light glows while the platter turns.
- An edge-to-edge speaker grille keeps the clock, date and music controls readable.
- On the home screen, the song title and artist appear on the grille.

**Cassette**
- A clear cassette, rendered in 3D, whose reels turn and whose tape winds from one reel to the other as the song progresses.
- Tape, hubs and label take their colours from the album art.
- A handwritten label with title, artist and album, a doodle and the track number.
- The cover is stuck on with masking tape.
- When paused, the screen dims and a red PAUSED stamp appears.

**Both**
- Pick vinyl or cassette separately for the lock screen and the home screen.
- Animates only while visible and playing, to save battery.
- No internet permission. Notification access is used only to read the song, artist, album, cover and position.

## Install

1. Download `SpinAndSpool.apk` from [Releases](../../releases) and open it on your device. Allow your file manager to install unknown apps if asked.
2. Open **Spin & Spool** and tap the card at the top to allow now-playing access.
3. Choose **Vinyl** or **Cassette** for the lock screen and the home screen.
4. Tap **Apply wallpaper**, then **Set wallpaper**, and choose **Home screen and lock screen**.

The full illustrated guide is in [docs/Spin-and-Spool-User-Guide.pdf](docs/Spin-and-Spool-User-Guide.pdf).

Made for the HiBy R4 with HiBy Music. Other Android 10+ devices and music players that show media controls in the notification shade also work.

## Build from source

The app is built with the plain Android SDK tools, without Gradle:

```bash
export ANDROID_SDK=/path/to/Android/Sdk     # build-tools 36.0.0, platforms/android-34
export JAVA_HOME=/path/to/jdk-17
export KS_PASS=choose-a-password
bash build.sh                               # -> build/SpinAndSpool.apk
```

`app/assets` already contains the rendered images. The models are made in Blender 5.3 with the scripts in `blender/`:

```bash
blender -b --factory-startup -P blender/turntable_scene.py -- tfull 100 220
blender -b --factory-startup -P blender/cassette_scene.py  -- cfull 100 160
blender -b --factory-startup -P blender/turntable_scene.py -- hero_t 100 160 hero
blender -b --factory-startup -P blender/cassette_scene.py  -- hero_c 100 160 hero
```

`build.sh` then rebuilds `app/assets` from those folders through `make_assets.py`.

## Project layout

| Path | What it is |
| --- | --- |
| `app/src/app/clearwalkman/WalkmanService.java` | The live wallpaper: now-playing, lock/home switching, the cassette scene |
| `app/src/app/clearwalkman/Turntable.java` | The vinyl scene: spinning label, tonearm, strobe, song text |
| `app/src/app/clearwalkman/MainActivity.java` | The settings screen |
| `app/src/app/clearwalkman/Colors.java`, `Doodles.java` | Album-art palette and hand-drawn label doodles |
| `blender/` | Blender scripts that model and render both decks |
| `make_assets.py` | Turns the renders into the app's assets |

Screenshots show album covers from the owner's own music library; the covers belong to their respective artists and labels.
