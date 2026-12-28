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
RESKIN_CODE = 610600522  # raise for every new test build, the rollback uses +1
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
    # These shapes contain the old night gray as a literal value. Point them to the shared card color.
    for name, old in ui["drawable_colors"].items():
        replace_once(work / "res/drawable" / name, f'"{old}"', '"@color/night_dark_normal"')
    total = 0
    for path in sorted((work / "res").glob("values*/styles.xml")):
        out, night, day = [], False, False
        for line in path.read_text(encoding="utf-8").splitlines(keepends=True):
            style = re.search(r'<style name="([^"]+)"', line)
            if style:
                night, day = style[1].startswith("Night"), style[1].startswith("Day")
            item = re.search(r'<item name="([^"]+)">', line)
            color = item and (
                ui["attributes"].get(item[1])
                or (night and ui["night_attributes"].get(item[1]))
                or (day and ui["day_attributes"].get(item[1]))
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


def keep_bars_hidden(work):
    """Connect the map window and every Telenav dialog and popup to SystemBars."""
    bars = "Lcom/jamakr4/abettrnav/SystemBars;"
    app = work / "smali_classes2/com/telenav/arp"

    def patch(name, pattern, replacement):
        text, n = re.subn(pattern, replacement, (app / name).read_text(encoding="utf-8"))
        if n != 1:
            sys.exit(f"System bar patch does not fit into {name} ({n} matches).")
        (app / name).write_text(text, encoding="utf-8")

    patch("module/map/MainActivity.smali",
          r"( +invoke-super \{p0\}, Lcom/telenav/arp/component/map/BaseMapActivity;->onResume\(\)V\n)",
          rf"\1\n    invoke-static {{p0}}, {bars}->resume(Landroid/app/Activity;)V\n")
    for name, call in (
        ("app/ac$1.smali", r"Landroid/app/Dialog;->show"),
        ("app/ap.smali", r"Landroid/app/Dialog;->show"),
        ("app/d.smali", r"Landroid/app/Dialog;->show"),
        ("app/d.smali", r"Lcom/telenav/arp/app/u;->show"),
        ("ev/widgets/a.smali", r"Landroid/app/Dialog;->show"),
        ("module/ftueV2/a/a.smali", r"Landroid/app/Dialog;->show"),
        ("app/popup/ProductDialogFragment.smali", r"Landroid/app/DialogFragment;->onStart"),
        ("module/preferences/ToastDialogHandler$ToastDialog.smali", r"Landroid/app/DialogFragment;->onStart"),
    ):
        patch(name, rf"( +invoke-\w+ \{{(\w+)\}}, {call}\(\)V\n)",
              rf"    invoke-static {{\2}}, {bars}->beforeShow(Ljava/lang/Object;)V\n\n\1\n"
              rf"    invoke-static {{\2}}, {bars}->afterShow(Ljava/lang/Object;)V\n")
    for name in "abcd":
        patch(f"app/popup/{name}.smali",
              r"invoke-virtual (\{[^}]*\}), Landroid/widget/PopupWindow;->showAtLocation\(Landroid/view/View;III\)V",
              rf"invoke-static \1, {bars}->showAtLocation(Landroid/widget/PopupWindow;Landroid/view/View;III)V")
    print("System bars: hidden in dialogs and popups too")


def add_own_views(work):
    """Compile the classes in src/ into their own DEX file."""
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



def edit_layout(work, name, pattern, replacement):
    """Apply one regular expression to a layout. It has to match exactly once."""
    path = work / "res" / name
    text, n = re.subn(pattern, replacement, path.read_text(encoding="utf-8"))
    if n != 1:
        sys.exit(f"Patch does not fit into {name} ({n} matches).")
    path.write_text(text, encoding="utf-8")


def add_status_card(work):
    """Place the status card above the map, below all Telenav controls."""
    card = ('<com.jamakr4.abettrnav.StatusCardView android:layout_width="wrap_content" '
            'android:layout_height="wrap_content" android:layout_marginTop="20.0dip" '
            'android:layout_marginEnd="20.0dip" android:layout_alignParentTop="true" '
            'android:layout_alignParentEnd="true" />')
    for folder in ("layout", "layout-sw768dp-w1920dp"):
        edit_layout(work, f"{folder}/glview_frame.xml",
                    r'(<FrameLayout android:id="@id/glMapContainer"[^>]*/>)', rf"\1\n    {card}")
    # Move the traffic bar below the card.
    replace_once(work / "res/values-sw768dp-w1920dp/dimens.xml",
                 '"movingMapRightPaneMarginTop">0.0dip<', '"movingMapRightPaneMarginTop">76.0dip<')
    print("Status card: added")


def group_buttons(work):
    """Put one plate behind search, favorites and more, and remove the gaps between them."""
    plate = ('<com.jamakr4.abettrnav.ButtonGroupView android:layout_width="fill_parent" '
             'android:layout_height="fill_parent" />')
    for folder in ("layout", "layout-sw768dp-w1920dp"):
        edit_layout(work, f"{folder}/glview_frame.xml",
                    r'<LinearLayout (android:gravity="center" android:id="@id/sideBarSwitchButton")',
                    rf'{plate}\n    <LinearLayout android:layout_marginTop="20.0dip" \1')
    edit_layout(work, "layout/map_control_pane_normal.xml",
                r'(android:id="@id/normalMapSettings"[^>]*) android:layout_marginTop="@dimen/commonMapButtonPadding"', r"\1")
    # The buttons used to overlap by their shadows. One pixel is left for the divider.
    replace_once(work / "res/values-sw768dp-land/dimens.xml",
                 '"commonMapButtonMarginOffset">-20.0dip<', '"commonMapButtonMarginOffset">1.0dip<')
    print("Map buttons: grouped")


ARRIVAL_SMALI = """
.method private abnArrival(Lcom/telenav/arp/sdk/vo/navigation/TravelEstimation;)V
    .locals 6

    const-string v0, ""

    invoke-virtual {p1}, Lcom/telenav/arp/sdk/vo/navigation/TravelEstimation;->getEtaCalendar()Ljava/util/Calendar;

    move-result-object v1

    if-eqz v1, :no_arrival

    invoke-static {}, Lcom/telenav/arp/g/b;->a()Lcom/telenav/arp/g/b;

    move-result-object v2

    invoke-virtual {v2}, Lcom/telenav/arp/g/b;->f()Lcom/telenav/arp/sdk/d/c/a;

    move-result-object v2

    invoke-interface {v2, v1}, Lcom/telenav/arp/sdk/d/c/a;->a(Ljava/util/Calendar;)Ljava/lang/String;

    move-result-object v0

    :no_arrival
    invoke-static {}, Lcom/telenav/arp/g/b;->a()Lcom/telenav/arp/g/b;

    move-result-object v1

    invoke-virtual {v1}, Lcom/telenav/arp/g/b;->e()Lcom/telenav/arp/sdk/d/e/a;

    move-result-object v1

    invoke-virtual {p1}, Lcom/telenav/arp/sdk/vo/navigation/TravelEstimation;->getTimeInSecond()J

    move-result-wide v2

    const-wide/16 v4, 0x3e8

    mul-long/2addr v2, v4

    const/4 v4, 0x0

    invoke-interface {v1, v2, v3, v4}, Lcom/telenav/arp/sdk/d/e/a;->a(JZ)Ljava/lang/String;

    move-result-object v1

    iget-object v2, p0, Lcom/telenav/arp/module/DenaliGLViewFrameFragment;->cm:Landroid/widget/TextView;

    iget-object v3, p0, Lcom/telenav/arp/module/DenaliGLViewFrameFragment;->cq:Landroid/widget/ImageView;

    invoke-static {v2, v0, v1, v3}, Lcom/jamakr4/abettrnav/ArrivalCardView;->update(Landroid/widget/TextView;Ljava/lang/String;Ljava/lang/String;Landroid/view/View;)V

    return-void
.end method
"""


def add_arrival_card(work):
    """Show arrival time, travel time and distance together. Telenav only shows one of the two times."""
    layout = "layout/glview_traffic_indicator_info.xml"
    card = ('<com.jamakr4.abettrnav.ArrivalCardView android:layout_width="fill_parent" '
            'android:layout_height="fill_parent" />')
    # The original texts stay as invisible views because Telenav keeps writing to them.
    edit_layout(work, layout, r'(<LinearLayout )(android:layout_gravity="center_horizontal")',
                rf'{card}\n    \1android:visibility="invisible" \2')
    edit_layout(work, layout, r'(android:id="@id/glViewMapTrafficIndicatorInfo")', r'\1 android:visibility="invisible"')
    dimens = work / "res/values-sw768dp-land/dimens.xml"
    replace_once(dimens, '"trafficIndicatorInfoWidth">280.0dip<', '"trafficIndicatorInfoWidth">520.0dip<')
    replace_once(dimens, '"trafficIndicatorInfoHeight">140.0dip<', '"trafficIndicatorInfoHeight">152.0dip<')

    # am(boolean) receives every update of the route estimation. v0 holds it after the null check.
    smali = work / "smali_classes2/com/telenav/arp/module/DenaliGLViewFrameFragment.smali"
    text = smali.read_text(encoding="utf-8")
    pattern = re.compile(r"(\n\.method private am\(Z\)V\n(?:(?!\.end method).)*?if-nez v0, :cond_1\s+goto/16 :goto_2\s+:cond_1\n)", re.S)
    call = ("    invoke-direct {p0, v0}, Lcom/telenav/arp/module/DenaliGLViewFrameFragment;"
            "->abnArrival(Lcom/telenav/arp/sdk/vo/navigation/TravelEstimation;)V\n\n")
    text, n = pattern.subn(lambda m: m.group(1) + call, text)
    if n != 1 or text.count("\n# virtual methods\n") != 1:
        sys.exit(f"Arrival patch does not apply ({n} matches).")
    text = text.replace("\n# virtual methods\n", ARRIVAL_SMALI + "\n\n# virtual methods\n")
    smali.write_text(text, encoding="utf-8")
    print("Arrival card: added")


PLATE = ('<layer-list><item android:left="12.0dip" android:top="{y}" android:right="12.0dip" android:bottom="{y}">'
         '<shape android:shape="rectangle"><corners android:radius="20.0dip" /><solid android:color="?{color}" />'
         "</shape></item></layer-list>")


def style_panels(work):
    """Show the pages next to the map as floating cards with plates for the title, the rows and the routes."""
    edit_layout(work, "layout/main_map.xml",
                r'<LinearLayout ([^>]*android:id="@id/fragment_container"[^>]*/>)',
                r"<com.jamakr4.abettrnav.PanelContainer \1")
    header = '<?xml version="1.0" encoding="utf-8"?>\n'
    space = 'xmlns:android="http://schemas.android.com/apk/res/android"'
    drawable = work / "res/drawable"
    # Item offsets of a layer list do not change the padding, so the title and its buttons stay centered.
    title = PLATE.format(y="10.0dip", color="titleBarBgColor").replace("<layer-list>", f"<layer-list {space}>")
    for name in ("title_bar_bg_with_radius.xml", "title_bar_bg_without_radius.xml"):
        (drawable / name).write_text(header + title, encoding="utf-8")
    active = PLATE.format(y="4.0dip", color="commonButtonBgColorPressed")
    states = "".join(f'<item android:state_{s}="true">{active}</item>' for s in ("selected", "pressed", "focused"))
    (drawable / "route_plan_item_background.xml").write_text(
        f"{header}<selector {space}>{states}<item>{PLATE.format(y='4.0dip', color='titleBarBgColor')}</item></selector>",
        encoding="utf-8")
    print("Side panels: floating cards")


def varint(value):
    out = bytearray()
    while value > 127:
        out.append(value & 127 | 128)
        value >>= 7
    return bytes(out + bytes([value]))


def replace_cursor(work):
    """Use the arrow from theme/cursor with and without guidance. The PNG files are rendered from the SVG files."""
    cursor = ROOT / "theme/cursor"
    # Without guidance: a rotating image with a fixed user picture on top. Keep the image, hide the picture.
    shutil.copy(cursor / "free_drive.png", work / "res/drawable/current_location_icon_arrow.png")
    edit_layout(work, "layout/annotation_cvp.xml",
                r'(android:id="@id/annotationCVP0UserAvatar")', r'\1 android:visibility="invisible"')
    # Telenav hides the rotating image while it offers to resume a trip. It is the whole cursor now.
    replace_once(work / "smali_classes2/com/telenav/arp/widget/map/l.smali",
                 "    iput-boolean p1, p0, Lcom/telenav/arp/widget/map/l;->c:Z\n",
                 "    const/4 p1, 0x1\n\n    iput-boolean p1, p0, Lcom/telenav/arp/widget/map/l;->c:Z\n")
    # With guidance: a flat model, a protobuf message with the image size in field 9 and the PNG in field 10.
    model = work / "assets/mapengine_config/models/arrow.mod"
    data = model.read_bytes()
    start = data.find(b"\x89PNG")
    end = data.find(b"IEND") + 8
    size = varint(end - start)
    header = b"\x48" + size + b"\x52" + size
    if start < 0 or data[start - len(header):start] != header:
        sys.exit("arrow.mod has an unexpected format.")
    png = (cursor / "guidance.png").read_bytes()
    size = varint(len(png))
    model.write_bytes(data[:start - len(header)] + b"\x48" + size + b"\x52" + size + png + data[end:])
    print("Cursor: replaced")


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
        keep_bars_hidden(work)
        add_own_views(work)
        add_status_card(work)
        group_buttons(work)
        add_arrival_card(work)
        replace_cursor(work)
        style_panels(work)
    subprocess.run(java + ["b", "--use-aapt2", str(work), "-o", str(out)], check=True)
    print(f"Done (unsigned): {out}")


if __name__ == "__main__":
    main()
