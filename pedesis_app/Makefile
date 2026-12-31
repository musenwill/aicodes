# pedesis Android app: one-click build.
#
#   make apk       run the unit tests, then build a signed release APK into dist/
#   make test      run the JVM unit tests (core logic; PNG frames go to app/build/reports/frames/)
#   make debug     build a debug APK into dist/
#   make install   install the release APK on a connected phone (adb)
#   make icon      regenerate the launcher icons from tools/IconGen.java
#   make sound     regenerate the hit sounds from tools/make-sound.py
#   make frames    run the tests, then collect the rendered frames into docs/frames/
#   make clean
#
# Needs a JDK (17+) and an Android SDK. The SDK is found through
# ANDROID_HOME / ANDROID_SDK_ROOT or local.properties (Android Studio writes it).

JAVA_HOME ?= $(shell dirname $$(dirname $$(readlink -f $$(command -v java))))
ANDROID_HOME ?= $(HOME)/Android/Sdk
export JAVA_HOME ANDROID_HOME
export PATH := $(ANDROID_HOME)/platform-tools:$(JAVA_HOME)/bin:$(PATH)

VERSION := $(shell grep -oE 'versionName = "[^"]+"' app/build.gradle.kts | cut -d'"' -f2)
APK := dist/pedesis-$(VERSION).apk
GRADLE := ./gradlew --console=plain

.PHONY: all apk test debug install icon sound frames clean

all: apk

apk: test keystore
	$(GRADLE) :app:assembleRelease
	@mkdir -p dist && cp app/build/outputs/apk/release/app-release.apk $(APK)
	@echo "APK: $(APK)"

test:
	$(GRADLE) :app:testDebugUnitTest

debug:
	$(GRADLE) :app:assembleDebug
	@mkdir -p dist && cp app/build/outputs/apk/debug/app-debug.apk dist/pedesis-$(VERSION)-debug.apk
	@echo "APK: dist/pedesis-$(VERSION)-debug.apk"

keystore: keystore.properties

keystore.properties:
	@tools/make-keystore.sh

install: apk
	adb install -r $(APK)

icon:
	java -Djava.awt.headless=true tools/IconGen.java app/src/main/res store

sound:
	python3 tools/make-sound.py app/src/main/res/raw

frames: test
	@mkdir -p docs/frames && rm -f docs/frames/*.png && cp app/build/reports/frames/frame-*.png app/build/reports/frames/app-*.png docs/frames/
	@echo "frames: docs/frames"

clean:
	$(GRADLE) clean
	rm -rf dist
