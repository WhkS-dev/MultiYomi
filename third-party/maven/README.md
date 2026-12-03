# Local Maven repository (vendored binaries)

## io.github.dokar3:quickjs-kt-android:1.0.9-multiyomi

[quickjs-kt](https://github.com/dokar3/quickjs-kt) 1.0.9 by Dokar, Apache License 2.0,
with one change so it can be packaged next to `app.cash.quickjs:quickjs-android`
(which Aniyomi and its anime extensions use). Both libraries ship a native
library called `libquickjs.so` with different JNI code, and Android can only
package one file per name.

Changes, all same-length renames (no code changed):
- `jni/*/libquickjs.so` renamed to `libquickkt.so`, and its ELF SONAME updated to match.
- In `com/dokar/quickjs/QuickJs.class`, the `System.loadLibrary("quickjs")` string
  constant changed to `"quickkt"`.

The POM is the upstream one with the version changed and the Gradle-metadata
marker removed. To update quickjs-kt, repeat the same three edits on the new AAR.
