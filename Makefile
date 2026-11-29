LOCAL_ANDROID_TOOLING ?= /private/tmp/event-register-tooling

# Reuse the local emulator's build tools when available.
ifneq ($(wildcard $(LOCAL_ANDROID_TOOLING)/verified-sdk),)
export ANDROID_HOME ?= $(LOCAL_ANDROID_TOOLING)/verified-sdk
export ANDROID_USER_HOME ?= $(LOCAL_ANDROID_TOOLING)/android-user
export GRADLE_USER_HOME ?= $(LOCAL_ANDROID_TOOLING)/gradle
ADB_PORT ?= 15037
LOCAL_GRADLE_FLAGS := --no-watch-fs -Duser.home="$(LOCAL_ANDROID_TOOLING)/jvm-home"
ifneq ($(wildcard /usr/libexec/java_home),)
LOCAL_JAVA_HOME := $(shell /usr/libexec/java_home -v 25 2>/dev/null)
ifneq ($(LOCAL_JAVA_HOME),)
export JAVA_HOME := $(LOCAL_JAVA_HOME)
endif
endif
endif

ADB ?= $(if $(wildcard $(ANDROID_HOME)/platform-tools/adb),$(ANDROID_HOME)/platform-tools/adb,adb)
APK_PATH := app/build/outputs/apk/debug/app-debug.apk

.PHONY: apk install
apk:
	./gradlew $(LOCAL_GRADLE_FLAGS) :app:assembleDebug

install: apk
	"$(ADB)" $(if $(ADB_PORT),-P "$(ADB_PORT)") $(if $(ANDROID_SERIAL),-s "$(ANDROID_SERIAL)",-d) install -r "$(APK_PATH)"
