<p align="center"><img src="docs/hero.png" alt="Tap Remote: one tap on your phone, and the app is open on your TV"></p>

<h3 align="center"><a href="https://github.com/omartarif/tap-remote/releases/latest/download/TapRemote.apk">Download the app</a></h3>
<p align="center">For Android 8 or newer. Works with Chromecast with Google TV, Google TV and Android TV.</p>

Most TV remotes make you go home, find the app and open it. Tap Remote puts a button for each of your apps on your phone,
and one tap opens it on the TV. If the TV is asleep, the button wakes it first.

<table>
  <tr>
    <td width="33%"><img src="docs/remote.png" alt="App buttons above arrows, volume and playback keys"></td>
    <td width="33%"><img src="docs/typing.png" alt="Typing in a search box, with the phone's keyboard open"></td>
    <td width="33%"><img src="docs/colors.png" alt="Choosing a color for an app button"></td>
  </tr>
  <tr>
    <td valign="top"><b>Your apps first</b><br>The two you use most get the big buttons. The one on screen has a ring.</td>
    <td valign="top"><b>Type like on your phone</b><br>Your keyboard opens along with the TV's, and the text shows up there as you type.</td>
    <td valign="top"><b>In your colors</b><br>Buttons take the color of the app's icon, or any color you pick.</td>
  </tr>
</table>

## Also in there

- **Without opening the remote:** a home-screen widget, an icon for a single app, and a Quick Settings tile
- **YouTube to the TV:** share a video to Tap Remote and it plays in SmartTube or the YouTube app, from the right second
- **More than one phone:** everyone at home can pair with the same TV
- **Private:** no account, no ads and no server. The phone talks to the TV over your home network.

## Install

1. Download `TapRemote.apk` on your phone and open it. Allow the install if Android asks.
2. With the phone and the TV on the same Wi-Fi, pick your TV.
3. Type the code the TV shows. You only do this once.

### Get every app on the TV

Google TV does not share its list of apps with remotes. Install the same APK on the TV as well and Tap Remote shows them
all, and opens each one directly. In the app, tap Edit and then Show all: it walks you through it.

You can also do without. Pick from the ready-made apps, open an app once on the TV so that it shows up in the list, or
share its Play Store page to Tap Remote.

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

Tap Remote is a personal project. It is not affiliated with Google or with any of the apps named here.
