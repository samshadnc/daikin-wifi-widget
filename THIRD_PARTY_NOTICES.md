# Third-party notices

Daikin Control's own code is **not** open source (see [LICENSE](LICENSE)). The app includes the following
open-source components, each licensed under the **Apache License, Version 2.0**
([full text](app/src/main/assets/licenses/APACHE-2.0.txt), also shown in the app under
Settings → About → Open-source licenses). None of them ships a NOTICE file.

| Component | Copyright | Project |
|---|---|---|
| AndroidX: Activity, Annotation, Arch Core, Autofill, Collection, Concurrent, Core, CustomView, Emoji2, Graphics, Interpolator, Lifecycle, ProfileInstaller, SavedState, Startup, Tracing, VersionedParcelable | The Android Open Source Project | https://developer.android.com/jetpack/androidx |
| Jetpack Compose: Runtime, UI, Foundation, Animation, Material, Material 3 | The Android Open Source Project | https://developer.android.com/jetpack/compose |
| Kotlin Standard Library | JetBrains s.r.o. and Kotlin Programming Language contributors | https://kotlinlang.org |
| kotlinx.coroutines | JetBrains s.r.o. and Kotlin Programming Language contributors | https://github.com/Kotlin/kotlinx.coroutines |
| JetBrains Java Annotations | JetBrains s.r.o. | https://github.com/JetBrains/java-annotations |
| Guava ListenableFuture | The Guava Authors | https://github.com/google/guava |

The repository also contains the **Gradle Wrapper** (`gradlew`, `gradlew.bat`, `gradle/wrapper/`), Copyright
Gradle Inc., licensed under the Apache License, Version 2.0 (https://gradle.org). It is a build tool and is not
included in the app.

Icons in `app/src/main/res/drawable/ic_*.xml` are drawn from Material Design icon paths by Google, licensed under
the Apache License, Version 2.0 (https://fonts.google.com/icons).
