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

The suite currently contains smoke, hosted-server, revocation and SAF-inspector instrumentation checks:

- Safe smoke checks inspect the target application context and create/read/delete a uniquely named temporary file inside the app's own cache directory.
- Hosted-server checks start an isolated loopback Ktor server on an ephemeral port, verify the hosted page contains the browser/download controls, verify private tree requests are rejected without credentials, verify query-string keys are not accepted, and create/remove uniquely named temporary share/key records while checking quota persistence and enforcement.
- Folder-revocation checks verify exact-URI cleanup removes every duplicate Local Stream registration, associated path rules and share-scoped keys while preserving unrelated folders and global keys; they also verify that an absent persisted SAF grant is handled without error. The hosted-page script test also checks that a revoked/missing share clears its cached listing and stale file actions. The SAF helper verifies that Android no longer reports the exact persisted tree grant after release; a real provider-issued grant still requires manual device validation.

The suite does not access the user's selected SAF folders, change network settings, request broad storage access, clear application data, or stop the app's foreground server service.

## SAF permission inspector — manual device check

In a **debug build**, open **Settings → SAF permission inspector**. This temporary diagnostic is hidden from release builds. The screen refreshes its snapshot when opened; tap **Refresh permissions** after adding or revoking a folder. It displays each persisted tree URI plus Android's read/write permission flags and the time of the last refresh. The inspector is read-only: it does not take or release grants, and it does not show temporary URI grants or guarantee that a document provider will successfully open a file.

For a real revocation check:

1. Add a folder using Android's system folder picker.
2. Confirm its exact tree URI appears with `Read: GRANTED`; note whether `Write: GRANTED` is also present.
3. Revoke that folder from Shares.
4. Return to Settings and tap **Refresh permissions**.
5. Confirm the exact tree URI no longer appears. If it remains, capture the displayed URI and flags and do not treat revocation as verified.
6. Confirm unrelated selected folders remain listed with unchanged flags.
7. With an old hosted page still open, attempt a refresh and verify that a revoked share clears its cached rows. Also test an already-running transfer separately; this inspector does not test transfer cancellation.

The inspector's URI values are local diagnostic information. Do not paste them into public issues or hosted-page content. The hosted-server tests exercise HTTP routing and authentication; they do not substitute for a real SAF provider test. The revocation tests use isolated synthetic content URIs and test persisted-grant absence; successful release of a real provider-issued persisted grant still requires manual validation with a folder selected through the system picker.

The SAF inspector instrumentation test compares its snapshot with Android ContentResolver's persistedUriPermissions before and after inspection; it deliberately does not create or release real grants. Disabled-share and bundle-authentication tests exercise fail-closed route behavior. The instrumentation test task is intentionally not executed by the hosted GitHub CI job: that job has no attached physical device. CI compiles/packages the instrumentation APK; run the suite locally when validating Phase 1–3 changes. A successful build alone does not mark device validation as verified. Record the exact commit SHA, device model/API, XML counts and relevant Logcat events in ROADMAP.md.

The current AGP/Kotlin toolchain caused an upstream Compose lint detector crash (`MutableCollectionMutableStateDetector`) during Phase 0 CI. The build temporarily disables only that single detector; all other lint checks remain enabled. Re-enable it after the upstream crash is fixed and confirm the lint task passes.
