# 24 点 Android app: one-click build.
#
#   make apk       run the unit tests, then build a signed release APK into dist/
#   make test      run the JVM unit tests (includes the Robolectric UI tests)
#   make debug     build a debug APK into dist/
#   make install   install the release APK on a connected phone (adb)
#   make icon      regenerate the launcher icons from tools/IconGen.java
#   make golden    regenerate the answer table from the Go solver in ../calc24
#   make clean
#
# Needs a JDK (17+) and an Android SDK. The SDK is found through
# ANDROID_HOME / ANDROID_SDK_ROOT or local.properties (Android Studio writes it).

JAVA_HOME ?= $(shell dirname $$(dirname $$(readlink -f $$(command -v java))))
ANDROID_HOME ?= $(HOME)/Android/Sdk
export JAVA_HOME ANDROID_HOME
export PATH := $(ANDROID_HOME)/platform-tools:$(JAVA_HOME)/bin:$(PATH)

VERSION := $(shell grep -oE 'versionName = "[^"]+"' app/build.gradle.kts | cut -d'"' -f2)
APK := dist/calc24-$(VERSION).apk
GRADLE := ./gradlew --console=plain

# A bold sans font for the icon digits; falls back to the JDK's logical font.
ICON_FONT := $(shell for f in /usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf \
	/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf /usr/share/fonts/TTF/DejaVuSans-Bold.ttf; do \
	[ -f $$f ] && echo $$f && break; done)

.PHONY: all apk test debug install icon golden clean

all: apk

apk: test keystore
	$(GRADLE) :app:assembleRelease
	@mkdir -p dist && cp app/build/outputs/apk/release/app-release.apk $(APK)
	@echo "APK: $(APK)"

test:
	$(GRADLE) :app:testDebugUnitTest

debug:
	$(GRADLE) :app:assembleDebug
	@mkdir -p dist && cp app/build/outputs/apk/debug/app-debug.apk dist/calc24-$(VERSION)-debug.apk
	@echo "APK: dist/calc24-$(VERSION)-debug.apk"

keystore: keystore.properties

keystore.properties:
	@tools/make-keystore.sh

install: apk
	adb install -r $(APK)

icon:
	java tools/IconGen.java app/src/main/res store $(ICON_FONT)

golden:
	$(MAKE) -C ../calc24 golden

clean:
	$(GRADLE) clean
	rm -rf dist
