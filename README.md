> **Note:** This project is no longer actively developed. The code and releases stay available.

# permblame

[![CI](https://github.com/z00mggwp/permblame/actions/workflows/ci.yml/badge.svg)](https://github.com/z00mggwp/permblame/actions/workflows/ci.yml)

Your app asks for `READ_PHONE_STATE`, but it is not in your manifest. Some library added it, and you notice when Google Play sends the update back, or when a user asks why.

permblame is a Gradle plugin that shows **which library brought each permission** into your Android app, and through which dependency. It can also **fail the build when an update adds a new one**.

```
$ ./gradlew permissions

Permissions in the release app

  ACCESS_NETWORK_STATE
      androidx.work:work-runtime:2.9.0   through your module :sdk
      com.google.android.gms:play-services-ads-lite:23.0.0   through com.google.android.gms:play-services-ads:23.0.0
  INTERNET
      your own manifest
      com.google.android.gms:play-services-ads-lite:23.0.0   through com.google.android.gms:play-services-ads:23.0.0
  READ_PHONE_STATE   (!)
      your module :sdk
  ...

(!) Android asks the user, or Google Play wants a declaration.
To leave one out, write this into your manifest and test what the library does without it:
  <uses-permission android:name="android.permission.READ_PHONE_STATE" tools:node="remove" />
```

It also lists the hardware that the app needs (`uses-feature`), because Google Play hides the app from devices without it.

## Install

The plugin comes from JitPack. In the `build.gradle.kts` of the whole project, at the top:

```kotlin
buildscript {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
    dependencies {
        classpath("com.github.z00mggwp:permblame:v0.2.0")
    }
}
```

In the `build.gradle.kts` of the app, below the `plugins` block:

```kotlin
apply(plugin = "io.github.z00mggwp.permblame")
```

It needs Android Gradle Plugin 8.1 and Gradle 8.0 or newer. It works with the configuration cache.

For other programs, `./gradlew permissions -Ppermblame.json=build/permissions.json` writes the list as JSON. The path starts at the folder of the app. With flavors each one gets its own file, like `permissions-freeRelease.json`.

## Stop new permissions

```
./gradlew savePermissions
```

writes `permissions.txt` next to the build file of the app. Keep it in git. From then on `./gradlew check` compares, and stops when something has changed:

```
The release app does not ask for the same as before:

  new   permission android.permission.CAMERA   (!)
        from com.journeyapps:zxing-android-embedded:4.3.0

If that is what you want, run savePermissionsRelease.
```

So a pull request that updates a library also shows what the update asks for.

| Task | |
| --- | --- |
| `permissions` | Show who asked for what in the release app |
| `savePermissions` | Write `permissions.txt` |
| `checkPermissions` | Compare with it. `check` runs this too |

Each one also exists for a single variant, for example `permissionsDebug`. With flavors, each variant has a file of its own, such as `permissions-paidRelease.txt`.

## Good to know

- The list comes from the finished manifest, so it is what the store sees. Permissions that you removed with `tools:node="remove"` are not in it.
- A library is shown when its manifest has the permission. A library that only checks a permission in its code, without asking for it, is not found.
- `added by the build itself` means that it is in no manifest. AndroidX adds `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` this way, for example. It is harmless.
- Several libraries can ask for the same permission. It only goes away when all of them do.

Every change is tested in a small app with real libraries, with Android Gradle Plugin 8.1, 8.7 and 8.13. The test compares the list with the manifest of the finished app.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). [MIT](LICENSE)
