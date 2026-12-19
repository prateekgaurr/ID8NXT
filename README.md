# Roundbook

A Kotlin and Jetpack Compose app for logging shop visits, even offline. Today’s log shows the time, notes and sync status for each visit.

## Run the app

Open the project in Android Studio with SDK 36 installed. Run it on Android 8 or newer.

Visits stay on the device by default. To enable automatic sync, add your API’s base URL to `local.properties` and rebuild.

```properties
visitServer=https://api.example.com
```

The API must accept `PUT /visits/{id}` and handle repeated uploads of the same visit without creating duplicates.

Link for App Working Demo (with my self deployed short function, which may be unavailable later on) - https://youtube.com/shorts/2xA_nCrqxxM?feature=share
