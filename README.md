# Tap Remote

An Android remote for Chromecast with Google TV, Google TV and Android TV, built around one thing: a button for each
app that opens it on the TV in one tap.

- App buttons in the color of the app's icon, or a color you pick
- Home-screen widget, single app icons and a Quick Settings tile
- Arrows, volume, playback and power; app buttons wake the TV first
- The phone's keyboard opens along with the TV's, and both texts stay the same
- Share a YouTube link to Tap Remote and it plays on the TV, in SmartTube or the YouTube app
- Several phones can be paired with the same TV

Needs Android 8 or newer on the phone. No account and no server: the phone talks to the TV over the home network.

## Install

Install `TapRemote.apk`, pick your TV and type the code it shows. The phone and the TV need to be on the same Wi-Fi.

Optional: install the same APK on the TV as well. The remote can then show the full list of apps on the TV and open any
of them directly. In the app: Edit, then Show all.

## Build

On Ubuntu 24.04:

    sudo apt install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 openjdk-21-jdk
    ./build.sh

`build.sh` signs with `key.p12`, and makes a new key if there is none. The key is not in this repository. Put yours next to
`build.sh` before building an update: Android only installs an update over the old version if the key is the same. Raise
`android:versionCode` in `AndroidManifest.xml` each time.

## Code

| Path | What it does |
| --- | --- |
| `src/app/tapremote/core` | Android TV Remote v2 protocol: pairing (port 6467), commands (port 6466), opening apps, typing |
| `src/app/tapremote` | Android side: connection manager, widget, icons, tile, share menu, and the part that runs on the TV |
| `src/app/tapremote/Apps.java` | Ready-made apps and the links that open them |
| `assets/index.html` | The remote's screen |
| `stubs` | Signatures of newer Android classes, for compiling against the Android 6 SDK |

Things learned from real devices:

- A Chromecast closes the connection when nothing on it opens a link, instead of refusing it.
- SmartTube shows "Can't process intent" for a bare `vnd.youtube://`. `vnd.youtube://www.youtube.com` opens it quietly.
- A TV keeps one phone per certificate name, so every install makes a name of its own (`core/Identity`).

## Tests

The simulated TV in `test/mock_tv.py` uses the protocol definitions of
[androidtvremote2](https://github.com/tronikos/androidtvremote2):

    git clone https://github.com/tronikos/androidtvremote2 ref/androidtvremote2
    pip install pyOpenSSL protobuf cryptography playwright pillow
    sudo apt install libandroid-json-org-java

    test/run.sh             # protocol
    test/run_manager.sh     # connection manager and app list
    python3 test/ui_test.py # screen

The font is Commissioner, under the SIL Open Font License (`assets/FONT-LICENSE.txt`).
