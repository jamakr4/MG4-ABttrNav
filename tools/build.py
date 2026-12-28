#!/usr/bin/env python3
"""Build the unsigned reskin or rollback APK from the original Telenav APK.

Called by tools/build_sign_release.sh, which also signs the result.
--rollback builds the original content with a higher versionCode.
"""
import argparse, hashlib, json, os, re, shutil, subprocess, sys, urllib.request, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_APK = ROOT / "original/Nav_Map_overseas_eh32.apk"
APK_SHA = "8b39a6822cfee5a7c3af4253161dc1a3258e8046ee6c5f14e1d177df3914f0e4"
BASE_CODE = 610600507
RESKIN_CODE = 610600512  # raise for every new test build, the rollback uses +1
APKTOOL_VERSION = "2.9.3"
APKTOOL_SHA = "7956eb04194300ce0d0a84ad18771eebc94b89fb8d1ddcce8ea4c056818646f4"
APKTOOL_URL = f"https://github.com/iBotPeaches/Apktool/releases/download/v{APKTOOL_VERSION}/apktool_{APKTOOL_VERSION}.jar"


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def replace_once(path, old, new):
    text = path.read_text(encoding="utf-8")
    if text.count(old) != 1:
        sys.exit(f"Patch does not apply: expected 1 match in {path.name}, found {text.count(old)}.")
    path.write_text(text.replace(old, new), encoding="utf-8")


def apktool_jar():
    jar = ROOT / f"tools/apktool_{APKTOOL_VERSION}.jar"
    if not jar.exists():
        print("Downloading Apktool", APKTOOL_VERSION)
        urllib.request.urlretrieve(APKTOOL_URL, jar)
    if sha256(jar) != APKTOOL_SHA:
        sys.exit(f"Checksum mismatch: {jar}")
    return jar


def keep_original_dex(work, apk):
    """Only classes2.dex is patched. Keep all other DEX files byte-identical to the original."""
    with zipfile.ZipFile(apk) as z:
        for folder, dex in (("smali", "classes.dex"), ("smali_classes3", "classes3.dex"), ("smali_classes4", "classes4.dex")):
            shutil.rmtree(work / folder)
            z.extract(dex, work)


def set_version(work, code, label):
    yml = work / "apktool.yml"
    text, n = re.subn(rf"versionCode: '?{BASE_CODE}'?", f"versionCode: {code}", yml.read_text())
    if n != 1:
        sys.exit("versionCode not found in apktool.yml.")
    yml.write_text(text)
    # Telenav only copies its map styles to storage again when this version changes.
    props = work / "assets/version.properties"
    text, n = re.subn(r"(?m)^(version=\S+)", rf"\1-{label}{code}", props.read_text())
    if n != 1:
        sys.exit("version.properties has an unexpected format.")
    props.write_text(text)


def patch_map(work):
    theme = json.loads((ROOT / "theme/map.json").read_text())
    hex_color = re.compile(r"#([0-9a-fA-F]{6})([0-9a-fA-F]{2})")
    total = 0

    def recolor(node, table):
        nonlocal total
        if isinstance(node, dict):
            return {k: recolor(v, table) for k, v in node.items()}
        if isinstance(node, list):
            return [recolor(v, table) for v in node]
        m = hex_color.fullmatch(node) if isinstance(node, str) else None
        if m and m[1].lower() in table:
            total += 1
            return f"#{table[m[1].lower()]}{m[2]}"
        return node

    for base in ("assets/mapengine_config/config", "assets/eu/mapengine_config/config"):
        for mode in ("day", "night"):
            for variant in ("", "_AGV", "_IGV"):
                path = work / base / f"config_{mode}{variant}.json"
                data = json.loads(path.read_text(encoding="utf-8"))
                for section, table in theme[mode].items():
                    if section in data:
                        data[section] = recolor(data[section], table)
                path.write_text(json.dumps(data, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"Map: {total} color values changed")


def patch_ui(work):
    ui = json.loads((ROOT / "theme/ui.json").read_text())
    lines = "".join(f'    <color name="{k}">{v}</color>\n' for k, v in ui["colors"].items())
    replace_once(work / "res/values/colors.xml", "</resources>", lines + "</resources>")
    for kind, tag, file in (("override_colors", "color", "colors.xml"), ("override_dimens", "dimen", "dimens.xml")):
        path = work / "res/values" / file
        text = path.read_text(encoding="utf-8")
        for name, value in ui[kind].items():
            text, n = re.subn(rf'(<{tag} name="{name}">)[^<]*', rf"\g<1>{value}", text)
            if n != 1:
                sys.exit(f"Expected 1 definition of {name} in {file}, found {n}.")
        path.write_text(text, encoding="utf-8")
    total = 0
    for path in sorted((work / "res").glob("values*/styles.xml")):
        out, night = [], False
        for line in path.read_text(encoding="utf-8").splitlines(keepends=True):
            style = re.search(r'<style name="([^"]+)"', line)
            if style:
                night = style[1].startswith("Night")
            item = re.search(r'<item name="([^"]+)">', line)
            color = item and (
                ui["attributes"].get(item[1])
                or (night and ui["night_attributes"].get(item[1]))
                # The default theme is dark. Light surfaces are only set by DayTheme.
                or ("@color/day_dark_normal<" in line and ui["default_attributes"].get(item[1]))
            )
            if color:
                line = re.sub(r">[^<]*</item>", f">@color/{color}</item>", line)
                total += 1
            out.append(line)
        path.write_text("".join(out), encoding="utf-8")
    print(f"UI: {total} style entries changed")


def patch_fullscreen(work):
    """Telenav supports immersive sticky (0x1006), but the MG4 build disables it. Always enable it."""
    smali = work / "smali_classes2/com/telenav/arp/component/flow/b.smali"
    text = smali.read_text(encoding="utf-8")
    pattern = re.compile(r"(const/16 p2, 0x1006\s+goto :goto_1\s+:cond_2\s+:goto_0\s+)const/4 p2, 0x0")
    text, n = pattern.subn(r"\1const/16 p2, 0x1006", text)
    if n != 1:
        sys.exit(f"Full-screen patch does not apply ({n} matches).")
    smali.write_text(text, encoding="utf-8")
    print("Full screen: enabled")


def add_status_card(work):
    """Compile the status card into its own DEX file and place it above the map, below all Telenav controls."""
    tools = Path(os.environ.get("MG4_BUILD_TOOLS_DIR", ""))
    platforms = [p for p in tools.parent.parent.glob("platforms/android-*/android.jar")
                 if re.fullmatch(r"android-\d+(\.\d+)?", p.parent.name)]
    if not (tools / "d8").is_file() or not platforms:
        sys.exit("Android SDK Build Tools (d8) or an SDK Platform is missing. Use tools/build_sign_release.sh.")
    android = str(max(platforms, key=lambda p: tuple(map(int, p.parent.name[8:].split(".")))))
    out = ROOT / "build/classes"
    shutil.rmtree(out, ignore_errors=True)
    (out / "java").mkdir(parents=True)
    (out / "dex").mkdir()
    sources = [str(p) for p in sorted((ROOT / "src").rglob("*.java"))]
    subprocess.run(["javac", "-nowarn", "-encoding", "UTF-8", "-source", "8", "-target", "8", "-Xlint:-options",
                    "-bootclasspath", android, "-d", str(out / "java"), *sources], check=True)
    classes = [str(p) for p in sorted((out / "java").rglob("*.class"))]
    subprocess.run([str(tools / "d8"), "--release", "--min-api", "28", "--lib", android,
                    "--output", str(out / "dex"), *classes], check=True)
    target = work / "classes5.dex"
    if target.exists():
        sys.exit("classes5.dex already exists in the original APK.")
    shutil.copy(out / "dex/classes.dex", target)

    card = ('<com.jamakr4.abettrnav.StatusCardView android:layout_width="wrap_content" '
            'android:layout_height="wrap_content" android:layout_marginTop="20.0dip" '
            'android:layout_marginEnd="20.0dip" android:layout_alignParentTop="true" '
            'android:layout_alignParentEnd="true" />')
    for folder in ("layout", "layout-sw768dp-w1920dp"):
        path = work / "res" / folder / "glview_frame.xml"
        text, n = re.subn(r'(<FrameLayout android:id="@id/glMapContainer"[^>]*/>)', rf"\1\n    {card}",
                          path.read_text(encoding="utf-8"))
        if n != 1:
            sys.exit(f"Status card does not fit into {folder}/glview_frame.xml ({n} matches).")
        path.write_text(text, encoding="utf-8")
    # Move the traffic bar below the card.
    replace_once(work / "res/values-sw768dp-w1920dp/dimens.xml",
                 '"movingMapRightPaneMarginTop">0.0dip<', '"movingMapRightPaneMarginTop">76.0dip<')
    print("Status card: added")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--apk", type=Path, default=DEFAULT_APK)
    ap.add_argument("--rollback", action="store_true")
    ap.add_argument("--version-code", type=int)
    ap.add_argument("--out", type=Path)
    args = ap.parse_args()
    code = args.version_code or RESKIN_CODE + (1 if args.rollback else 0)
    if code <= BASE_CODE:
        sys.exit(f"versionCode must be higher than {BASE_CODE}.")
    if not args.apk.exists():
        sys.exit(f"Original APK is missing: {args.apk}")
    if sha256(args.apk) != APK_SHA:
        sys.exit("This is not the supported original APK 6.2.60.1.46507-P.")
    jar = apktool_jar()
    kind = "rollback" if args.rollback else "reskin"
    work = ROOT / "build" / kind
    out = args.out or ROOT / "build" / f"MG4-ABttrNav-{kind}-{code}-unsigned.apk"
    shutil.rmtree(work, ignore_errors=True)
    out.parent.mkdir(parents=True, exist_ok=True)
    java = ["java", "-Xmx3g", "-jar", str(jar)]
    decode = ["d", "-f", "-o", str(work)] + (["-s"] if args.rollback else [])
    subprocess.run(java + decode + [str(args.apk)], check=True)
    set_version(work, code, "orig" if args.rollback else "abn")
    if not args.rollback:
        keep_original_dex(work, args.apk)
        patch_map(work)
        patch_ui(work)
        patch_fullscreen(work)
        add_status_card(work)
    subprocess.run(java + ["b", "--use-aapt2", str(work), "-o", str(out)], check=True)
    print(f"Done (unsigned): {out}")


if __name__ == "__main__":
    main()
