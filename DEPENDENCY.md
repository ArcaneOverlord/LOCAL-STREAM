# Dependencies — Local Stream

This is the declared build configuration, not a resolved dependency lockfile.

## Platform and build
| Item | Declared value |
|---|---|
| Android Gradle Plugin | 9.3.1 |
| Kotlin | 2.3.21 |
| Compile / target SDK | 36 / 36 |
| Minimum SDK | 26 (Android 8.0) |
| Java compatibility | 17 |
| UI | Jetpack Compose + Material 3 |
| Ktor | 3.0.3 |
| Room | 2.7.0 |
| Namespace / application ID | com.arcane.localstream |

Gradle wrapper distribution is defined in gradle/wrapper/gradle-wrapper.properties.

## Direct app dependencies
| Library | Version declared | Role |
|---|---:|---|
| Compose BOM | 2022.10.00 | Compose alignment |
| AndroidX Core KTX | 1.8.0 | Platform helpers |
| Lifecycle Runtime KTX | 2.3.1 | Lifecycle integration |
| Activity Compose | 1.5.1 | Compose activity |
| Compose UI / graphics | 1.3.0 | UI rendering |
| Material 3 | 1.0.0 | UI components |
| Collection KTX | 1.4.2 | Collection utilities |
| Coroutines Android | 1.9.0 | Async work |
| Kotlinx Serialization JSON | 1.7.3 | JSON support |
| Ktor Server Core / CIO | 3.0.3 | Embedded HTTP server |
| Ktor Partial Content | 3.0.3 | HTTP Range |
| Ktor Auto Head Response | 3.0.3 | HEAD support |
| Ktor Status Pages | 3.0.3 | Error mapping |
| Ktor CORS | 3.0.3 | Cross-origin policy |
| Ktor Content Negotiation | 3.0.3 | JSON negotiation |
| Ktor Kotlinx JSON | 3.0.3 | JSON serialization |
| Room Runtime / KTX | 2.7.0 | Local database |
| AndroidX Security Crypto | 1.1.0-alpha06 | Security helper; confirm call sites |
| ZXing Core | 3.5.3 | QR encoding |
| JUnit | 4.13.2 | Unit test support |
| AndroidX Test JUnit | 1.2.1 | Instrumentation support |
| Espresso Core | 3.6.1 | UI test support |

## Configuration cautions
- Room compiler and KSP plugin/dependency are commented out in app/build.gradle.kts. LocalStreamStore reflectively checks for LocalStreamDatabase_Impl and falls back to SharedPreferences JSON when absent. Verify generated code before relying on Room.
- Kotlin serialization Gradle plugin alias is commented out. The JSON runtime is declared; confirm compiler-plugin needs for any @Serializable models.
- AndroidX versions in libs.versions.toml are old relative to AGP/Kotlin. Validate dependency resolution, Compose compatibility and AndroidIDE/Code On The Go sync before upgrades.
- Release minification is enabled. Check reflection-based Room discovery and serialization under R8; maintain ProGuard rules.
- Release signing is conditional on root release.properties. Never commit signing credentials or keystore files.
- Packaging excludes, pickFirsts and merges exist for Kotlin Multiplatform metadata. Do not remove without reproducing the original packaging issue.

## Dependency policy
Prefer existing/platform APIs; keep all Ktor modules on one version; check API 26 support, Android 14+ foreground-service rules, licensing, APK size and offline IDE resolution. Update this document when direct dependencies or build versions change. A declared dependency is not proof of actual use.
