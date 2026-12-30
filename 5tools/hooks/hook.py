# Buildozer/python-for-android build hook.
# Runs once the APK's Android project has been generated but before it is
# packaged, and patches AndroidManifest.xml to register IbrarAccessService
# as a real Android AccessibilityService (something buildozer.spec alone
# cannot declare). It also drops the service's required XML config file
# into the generated res/xml/ folder.
#
# Referenced from buildozer.spec as:
#   p4a.hook = tools/hooks/hook.py

import os

SERVICE_NAME = "com.ibrar.ibrarai.IbrarAccessService"

SERVICE_BLOCK = """
        <service
            android:name="{service}"
            android:exported="true"
            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
            <intent-filter>
                <action android:name="android.accessibilityservice.AccessibilityService" />
            </intent-filter>
            <meta-data
                android:name="android.accessibilityservice"
                android:resource="@xml/ibrar_access_config" />
        </service>
""".format(service=SERVICE_NAME)

ACCESS_CONFIG_XML = """<?xml version="1.0" encoding="utf-8"?>
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeAllMask"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:accessibilityFlags="flagDefault|flagRetrieveInteractiveWindows|flagReportViewIds"
    android:canRetrieveWindowContent="true"
    android:canPerformGestures="true"
    android:notificationTimeout="100"
    android:description="@string/ibrar_access_desc" />
"""

STRINGS_LINE = (
    '<string name="ibrar_access_desc">Lets Ibrar AI see on-screen buttons '
    "and text so it can carry out the tasks you type or say, in any "
    "app.</string>"
)


def _find_manifest(dist_dir):
    for root, _dirs, files in os.walk(dist_dir):
        if "AndroidManifest.xml" in files and os.path.basename(root) != "build":
            return os.path.join(root, "AndroidManifest.xml")
    for root, _dirs, files in os.walk(dist_dir):
        if "AndroidManifest.xml" in files:
            return os.path.join(root, "AndroidManifest.xml")
    return None


def _dist_dir(toolchain):
    for attr_chain in (("_dist", "dist_dir"), ("dist_dir",)):
        obj = toolchain
        ok = True
        for attr in attr_chain:
            if not hasattr(obj, attr):
                ok = False
                break
            obj = getattr(obj, attr)
        if ok and obj:
            return obj
    raise RuntimeError("Ibrar hook: could not find the dist directory on the toolchain object")


def after_apk_build(toolchain):
    dist_dir = _dist_dir(toolchain)
    manifest_path = _find_manifest(dist_dir)
    if not manifest_path:
        raise RuntimeError("Ibrar hook: AndroidManifest.xml not found under %s" % dist_dir)

    with open(manifest_path, encoding="utf-8") as f:
        manifest = f.read()

    if SERVICE_NAME not in manifest:
        idx = manifest.rfind("</application>")
        if idx == -1:
            raise RuntimeError("Ibrar hook: </application> not found in AndroidManifest.xml")
        manifest = manifest[:idx] + SERVICE_BLOCK + manifest[idx:]
        with open(manifest_path, "w", encoding="utf-8") as f:
            f.write(manifest)
        print("Ibrar hook: added IbrarAccessService to AndroidManifest.xml")
    else:
        print("Ibrar hook: IbrarAccessService already present in AndroidManifest.xml")

    app_dir = os.path.dirname(manifest_path)
    res_dir = os.path.join(app_dir, "res")
    xml_dir = os.path.join(res_dir, "xml")
    os.makedirs(xml_dir, exist_ok=True)
    with open(os.path.join(xml_dir, "ibrar_access_config.xml"), "w", encoding="utf-8") as f:
        f.write(ACCESS_CONFIG_XML)

    values_dir = os.path.join(res_dir, "values")
    os.makedirs(values_dir, exist_ok=True)
    strings_path = os.path.join(values_dir, "strings.xml")
    if os.path.exists(strings_path):
        with open(strings_path, encoding="utf-8") as f:
            strings = f.read()
        if "ibrar_access_desc" not in strings:
            strings = strings.replace("</resources>", STRINGS_LINE + "\n</resources>")
            with open(strings_path, "w", encoding="utf-8") as f:
                f.write(strings)
    else:
        with open(strings_path, "w", encoding="utf-8") as f:
            f.write('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    %s\n</resources>\n' % STRINGS_LINE)

    print("Ibrar hook: wrote res/xml/ibrar_access_config.xml and the accessibility description string")
