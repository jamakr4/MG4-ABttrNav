# A Bettr Nav (MG4)

**A cleaner, full-screen reskin of the factory navigation app in the MG4 EV.**

This project patches the original Telenav navigation app (`com.telenav.app.arp`) so it matches the look of [A Bettr Lnchr](https://github.com/jamakr4/MG4-ABttrLnchr). Routing, map data, traffic and voice guidance remain the original ones.

> [!IMPORTANT]
> **There is no APK to download.** The navigation app belongs to Telenav and SAIC, so this repository contains only patches and build scripts. You supply the original APK from your own car and build the patched version yourself.

> [!WARNING]
> **Early work in progress.** So far it has been tested in one car only, a 2023 MG4 Luxury. Do your first test while parked and build the [rollback APK](#going-back-to-the-original) before you install anything.

## Build

### Requirements

- macOS or Linux (x86-64)
- Python 3
- JDK 17 or 21 (the one bundled with Android Studio works)
- Android SDK Build Tools and at least one SDK Platform

### 1. Get the code

```shell
git clone https://github.com/jamakr4/MG4-ABttrNav.git
cd MG4-ABttrNav
```

### 2. Add the original navigation APK

Copy the APK from your own car, either with an APK extractor app or via ADB:

```shell
adb shell pm path com.telenav.app.arp
adb pull <path printed above, without "package:"> Nav_Map_overseas_eh32.apk
```

Do this **before** you install the patched version. Afterwards the command returns the patched APK.

Save the file as `original/Nav_Map_overseas_eh32.apk` and check it:

```shell
shasum -a 256 original/Nav_Map_overseas_eh32.apk
```

### 3. Add the platform key

Android only accepts the update if it is signed with the same key as the factory app. That is the public AOSP platform test key. Download `platform.pk8` and `platform.x509.pem` from the [Android source code](https://android.googlesource.com/platform/build/+/refs/heads/pie-release/target/product/security/) and place both in `tools/signing/`:

```shell
mkdir -p tools/signing
BASE="https://android.googlesource.com/platform/build/+/refs/heads/pie-release/target/product/security"
for f in platform.pk8 platform.x509.pem; do
  curl -fsSL "$BASE/$f?format=TEXT" | openssl base64 -d -A > "tools/signing/$f"
done
openssl x509 -in tools/signing/platform.x509.pem -noout -fingerprint -sha256
```

The fingerprint must start with `C8:A2:E9:BC` and end with `51:19:2A:B8`.

The key and all APKs are excluded by `.gitignore`. Please do not commit or share them.

### 4. Build and sign

```shell
./tools/build_sign_release.sh              # patched navigation
./tools/build_sign_release.sh --rollback   # original content, higher version number
```

The first run downloads Apktool 2.9.3 and verifies its checksum. The signed APKs end up in `dist/`:

- `MG4-ABttrNav-v<versionCode>-platform.apk`
- `MG4-ABttrNav-rollback-v<versionCode>-platform.apk`

## Installation

Install the patched APK over the existing navigation app. Do not uninstall anything first.

<details>
<summary><strong>Install via USB</strong></summary>

1. Copy both `-platform.apk` files from `dist/` to a USB drive.
2. Plug the drive into the front USB Type-A or Type-C port.
3. Open the **Files** app in the car's Android system and select the drive.
4. Select `MG4-ABttrNav-v<versionCode>-platform.apk` and tap **Install**. If prompted, allow the Files app to install unknown apps.
5. Open the navigation as usual.

</details>

<details>
<summary><strong>Install via ADB</strong></summary>

1. Install the [Android SDK Platform Tools](https://developer.android.com/tools/releases/platform-tools) on your computer.
2. Enable ADB in **Engineering Mode** and also enable **USB debugging** in the Android **Developer options**. Reboot the head unit if ADB does not show up.
3. Connect the computer to the front USB Type-C port and accept the prompt on the head unit.
4. Run `adb devices`. The head unit must be listed as `device`.
5. Install the update:

   ```shell
   adb install -r dist/MG4-ABttrNav-v<versionCode>-platform.apk
   ```

</details>

> [!NOTE]
> MG has restricted access to the Android system in newer software versions. On SWI68, general Android access may require R69 or earlier, and ADB may require R67 or earlier. Check that you still have access before you update the head unit.

### Going back to the original

1. Open the Android settings, go to **Apps**, select the navigation app and choose **Uninstall updates** if that option is available.
2. Otherwise install the rollback APK. It contains the original code and design with a higher version number, because Android refuses to install an older version over a newer one.

Neither way has been tested in the car yet.

> [!NOTE]
> The rollback APK must have a higher versionCode than the installed version. Rebuild it whenever you build a new patched version.

## How it works

`tools/build.py` unpacks the original APK with Apktool, applies the changes, raises the version number and builds the APK again. `tools/sign_apk.sh` then aligns, signs and verifies it.

| Path | Content |
|---|---|
| `theme/map.json` | Map colors, old to new |
| `theme/ui.json` | Interface colors and corner radius |
| `theme/cursor/` | Position arrow (own drawing, SVG source and rendered PNG) |
| `src/` | Status card, button group, arrival card, side panels and hidden system bars (Java) |
| `tools/build.py` | Unpack, patch and rebuild |
| `tools/build_sign_release.sh` | Build and sign in one step |
| `tools/sign_apk.sh` | Align, sign and verify the certificate |

To try your own colors, edit the two files in `theme/` and build with a higher `--version-code`.

## Safety and Disclaimer

> [!WARNING]
> Use at your own risk.
>
> This project modifies a system app of a production vehicle. The author(s) take no responsibility for damage, malfunction, failed or broken installations, an unusable navigation app or head unit, wrong or missing navigation instructions, data loss, voided warranty, or any other consequences. This also applies if you follow the instructions in this repository exactly, and to the rollback APK.
>
> Test carefully and only in safe conditions. Do not install, configure or test it while driving. Always follow the actual traffic signs and rules, not the navigation.

> [!NOTE]
> AI Usage Disclosure.
>
> Parts of the code and documentation in this project were developed with AI assistance (Claude).

This is an independent community project and is **not affiliated with SAIC, MG Motor, Telenav, or any of their subsidiaries**. All trademarks belong to their respective owners.

## License

The patches and scripts in this repository are licensed under the [GNU General Public License v3.0](LICENSE). The license does not cover the original navigation app, which remains the property of its owners and is not part of this repository.
