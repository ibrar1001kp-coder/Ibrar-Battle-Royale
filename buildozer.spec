[app]
android.ndk = 25b
p4a.branch = v2024.01.21
title = Ibrar AI
package.name = ibrarai
package.domain = com.ibrar
source.dir = .
source.include_exts = py,png,jpg,kv,atlas
version = 0.1

requirements = python3,kivy==2.3.0,certifi,pyjnius,android

orientation = portrait
icon.filename = %(source.dir)s/icon.png
presplash.filename = %(source.dir)s/presplash.png
android.presplash_color = #16123A
fullscreen = 0

# Phone-control agent needs these. QUERY_ALL_PACKAGES is required on Android 11+
# so open_app can resolve the launch intent of apps it did not list explicitly
# (WhatsApp, TikTok, etc.) -- Google Play scrutinises this permission heavily,
# but it is fine for an APK you install yourself (sideloaded).
android.permissions = INTERNET,RECORD_AUDIO,CAMERA,READ_MEDIA_IMAGES,READ_EXTERNAL_STORAGE,QUERY_ALL_PACKAGES

# Registers IbrarAccessService as a real AccessibilityService: the Java class
# lives under src/com/ibrar/ibrarai/ (below) and tools/hooks/hook.py patches
# the generated AndroidManifest.xml + res/xml after p4a builds the project,
# since buildozer.spec alone has no key for a raw <service> entry.
android.add_src = src
p4a.hook = tools/hooks/hook.py

android.api = 34
android.minapi = 24
android.ndk_api = 24
android.archs = arm64-v8a, armeabi-v7a
android.accept_sdk_license = True

[buildozer]
log_level = 2
warn_on_root = 1
