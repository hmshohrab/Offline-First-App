# Platform Background Sync Setup

The shared code owns sync behavior through `SyncEngine`. Platform wrappers own wake-up guarantees.

## Android WorkManager

Implemented in:

```text
sharedUI/src/androidMain/kotlin/org/company/offline/sync/PlatformBackgroundSync.android.kt
```

It registers:

- unique periodic work: `cashbook-periodic-sync`
- unique one-shot work: `cashbook-one-shot-sync`
- connected-network constraint
- exponential backoff

Call after login/app init:

```kotlin
container.backgroundSync.register()
```

Trigger immediately after a local write or app foreground:

```kotlin
container.backgroundSync.requestOneShot()
```

## iOS BGTaskScheduler / app refresh

Kotlin bridge:

```text
sharedUI/src/iosMain/kotlin/org/company/offline/sync/PlatformBackgroundSync.ios.kt
```

Swift app-level registrar:

```text
iosApp/iosApp/SyncBackgroundTaskRegistrar.swift
```

Add `BGTaskSchedulerPermittedIdentifiers` to `Info.plist`:

```xml
<key>BGTaskSchedulerPermittedIdentifiers</key>
<array>
    <string>org.company.offline.cashbook.refresh</string>
</array>
```

## Desktop lifecycle scheduler

Implemented in:

```text
sharedUI/src/jvmMain/kotlin/org/company/offline/sync/PlatformBackgroundSync.jvm.kt
```

It starts a coroutine scheduler while the desktop app is open.
