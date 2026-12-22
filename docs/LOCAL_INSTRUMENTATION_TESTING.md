# Local Android instrumentation and reports

LOCAL-STREAM uses the AndroidX JUnit runner and a small custom JUnit `RunListener`. It produces a standard JUnit XML file and concise Logcat events. It does not capture screenshots, create HTML, upload reports, or contact Firebase.

## Run from AndroidIDE / Code On The Go

Connect and authorize the intended Android device, then run:

```sh
./gradlew :app:connectedDebugAndroidTest
```

The instrumentation runner is configured with the XML listener in `app/build.gradle.kts`. This task installs/runs the debug and test APKs on the connected device. It does not clear app data or uninstall the app.

## Run directly from aShell / Shizuku

Install the current debug APK and its matching instrumentation test APK first. Then run:

```sh
am instrument -w -r \
  -e listener com.arcane.localstream.testreport.JUnitXmlRunListener \
  -e newRunListenerMode true \
  com.arcane.localstream.test/androidx.test.runner.AndroidJUnitRunner
```

The test package is `com.arcane.localstream.test`; the target app package is `com.arcane.localstream`. The listener is packaged in the test APK, not the production APK.

## Report location

The listener writes the latest run to the app-specific external files directory:

```text
/sdcard/Android/data/com.arcane.localstream/files/test-reports/instrumentation-results.xml
```

It writes through a temporary file before replacing the previous report. If report writing fails, the listener logs the problem but does not change or mask the test result. The report includes test class/method names, pass/fail/skipped counts, durations, failure messages and stack traces, timestamp, app version and device/API metadata.

Retrieve it with aShell/Shizuku:

```sh
cat /sdcard/Android/data/com.arcane.localstream/files/test-reports/instrumentation-results.xml
```

Or from a computer with ADB:

```sh
adb pull /sdcard/Android/data/com.arcane.localstream/files/test-reports/instrumentation-results.xml
```

The file is overwritten on each completed run. Copy it elsewhere before the next run if you need to retain historical reports.

## LogFox

Filter by the tag:

```text
LOCAL_STREAM_TEST
```

Events include `TEST_RUN_STARTED`, `TEST_STARTED`, `TEST_FAILED`, `TEST_SKIPPED`, `TEST_FINISHED`, `TEST_REPORT_WRITTEN` and `TEST_RUN_FINISHED`. Failure events include the exception stack trace. The listener does not log app secrets or file contents.

## Safety scope

The initial smoke tests only inspect the target application context and create/read/delete a uniquely named temporary file inside the app's own cache directory. They do not access user-selected SAF folders, modify preferences, start/stop the server, alter network settings, request broad storage access, or clear application data.

The instrumentation test task is intentionally not executed by the hosted GitHub CI job: that job has no attached physical device. CI compiles/packages the instrumentation APK; run the suite locally when requested or when validating a Phase 1 device change. A successful build alone does not mark device validation as verified.

The current AGP/Kotlin toolchain caused an upstream Compose lint detector crash (`MutableCollectionMutableStateDetector`) during Phase 0 CI. The build temporarily disables only that single detector; all other lint checks remain enabled. Re-enable it after the upstream crash is fixed and confirm the lint task passes.
