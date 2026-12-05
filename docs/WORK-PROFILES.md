# Personal and Work profiles

The launcher discovers apps through Android's `LauncherApps` API for the current
user and accessible managed profiles. When a Work profile exists, the drawer
uses an icon-only Personal/Work toggle at the bottom right, alongside the
Frequent and All apps icon buttons at the bottom left. The toggle displays the
current profile as a person or briefcase and describes its destination for
accessibility.
Work icons use Android's system work badge. Personal and Work have separate drawer caches, with profile-specific Frequent
entries even when the same package/activity is installed in both profiles.

## Launching and desktop identity

An app target includes its component, user handle and persistent user serial.
Desktop items and drawer drag payloads retain the serial and display label.
Existing desktop items with no serial are treated as Personal shortcuts. A removed
profile's shortcut remains visibly unavailable and cannot fall back to the
Personal installation. User IDs are not persisted as identity because Android can
reuse an ID after removing a profile.

Work launches and App info target the specific profile using `LauncherApps`.
Uninstall requests include `Intent.EXTRA_USER` and go through Android's confirmation
and policy checks. Successful launches update only that profile's recency entry;
older component-only recency records remain Personal.

## Pausing and lifecycle

The Work drawer exposes **Pause work apps / Resume work apps**. Paused profiles
show a paused state rather than a Personal fallback or a combined app list.
Desktop shortcuts are dimmed while their profile is paused/unavailable. Pausing
requires Sense to be the foreground default Home app; Android can require the
profile's credentials to resume it.

Package callbacks and managed-profile add/remove/available/unavailable/unlocked
broadcasts invalidate the process catalog and update the UI. APK replacement does
not intentionally remove entries mid-update. The normal asynchronous loading,
prewarmed drawer, alphabetical index and touch-following animations remain in use.

## Widgets

Provider discovery queries each accessible profile independently. Provider groups,
labels and picker results retain profile identity, and the picker reloads on Work
pause/resume/removal. Binding and configuration continue using the selected
provider's profile through AppWidgetManager/AppWidgetHost. Android and the Work
administrator decide which providers can be hosted across profiles; they are not
made available by bypassing those restrictions. Existing hosted widgets retain
Android's masking behavior while the profile is paused or locked.

## Data boundaries and scope

Messages, People, Phone and Weather continue reading their own Android user's
providers and private storage. This change does not combine Personal/Work SMS,
contacts, call logs, weather caches or notification data. Installing a companion
app in a Work profile gives it that profile's normal sandbox and permission rules.
Private Space, clone profiles and unrelated full device users are not exposed as
Work apps; this implementation does not request access to hidden profiles.

## Validation

`tools/build_profile_test_fixture.py` builds a local test app that also supplies a
test-only profile owner and widget provider. `tools/test_launcher_profiles.py`
creates a disposable managed profile on an emulator, installs the fixture in both
profiles, permits only its own cross-profile widget, temporarily assigns Sense the
Home role, and runs launcher instrumentation.

The suites check duplicate component identities, visible work badges, separated
drawer entries and recency, persisted desktop targets, correct uninstall user,
actual activity launch in the Work user, pause/resume, picker changes while open,
real Work widget binding, and refusal to launch a removed Work shortcut as the
Personal app. The host removes its profile/fixture and restores the previous Home
app. No SMS, contacts or call-log contents are read or merged by these tests.

```sh
source tools/android-env.sh
./gradlew assembleSharedDebug
python3 tools/build_shared_launcher_tests.py
python3 tools/build_profile_test_fixture.py
python3 tools/test_launcher_profiles.py --serial emulator-5556
```

## Android references

- [LauncherApps: profile discovery, launch and App info](https://developer.android.com/reference/android/content/pm/LauncherApps)
- [LauncherUserInfo and managed-profile type](https://developer.android.com/reference/android/content/pm/LauncherUserInfo)
- [UserManager: stable serials and quiet mode](https://developer.android.com/reference/android/os/UserManager)
- [AppWidgetManager: profile-aware provider discovery and binding](https://developer.android.com/reference/android/appwidget/AppWidgetManager)
- [AOSP Launcher3: profile-targeted uninstall](https://android.googlesource.com/platform/packages/apps/Launcher3/+/refs/heads/main/src/com/android/launcher3/SecondaryDropTarget.java)
