# FlexibleAdapter (vendored)

Source of `flexible-adapter` from https://github.com/arkon/FlexibleAdapter at
commit `c8013533` ("Fix missing Lifecycle dependency"), a fork of
https://github.com/davideas/FlexibleAdapter by Davide Steduto, licensed under
the Apache License 2.0 (see LICENSE).

Vendored into Multiyomi because the JitPack build of this commit could no
longer be downloaded. Changes from upstream:
- New `build.gradle.kts` using the project's build conventions.
- `package` attribute removed from `AndroidManifest.xml` (the namespace is set in Gradle).
- `BuildConfig.VERSION_NAME` is supplied as a build config field, since library
  modules no longer generate it.

The Java sources are unchanged.
