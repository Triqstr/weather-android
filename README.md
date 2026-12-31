# Ward's Weather for Android

An Android weather app for the United States, based on
[Weather Panel](https://github.com/Triqstr/weather-panel) for Linux.
It needs Android 10 or newer.

**Version 1.0.2.**

## Install it

1. On your phone, open the [latest release](https://github.com/Triqstr/weather-android/releases/latest)
   and tap the file ending in `.apk`.
2. Open the downloaded file. If your phone asks, allow your browser to install apps.
3. Tap **Install**.

To update later, do the same with the newer file. Your saved weather is kept.

## What it does

- Current temperature for a ZIP code
- Hourly and daily forecasts
- Saved weather, shown right away and without internet
- Location from the phone
- Home screen widget showing the temperature
- Rain and snow notifications

## Where the weather comes from

1. A National Weather Service station within 5 miles, if its reading is recent.
2. Otherwise an estimate for your area from Open-Meteo.
3. If that is down, the National Weather Service forecast for this hour.

ZIP codes are looked up at zippopotam.us. The app sends your ZIP code there, and
its map position to the two weather services. It has no ads, accounts or tracking.
The **Use my location** button asks for your approximate location only when you tap it,
rounds it to about half a mile, and sends it only to the weather services. The widget and
alerts then stay with that spot until you choose another. The button needs Android 11 or newer.

Your ZIP code or spot, and the last weather, are saved on your phone.

The widget updates about every 30 minutes and shows the time of its reading.
Android may wait longer to save battery.

Alerts are off until you turn them on in the app. They look 6 hours ahead for at least a
40% chance of rain or snow, and announce each kind once in 12 hours. They can be late,
so do not rely on them for dangerous weather.

The hourly and daily forecasts always come from the National Weather Service.

## Build and test

You need Java 21 and the Android SDK. Set `JAVA_HOME` to the Java 21 folder, and
put the SDK folder in a file named `local.properties`, like this:
`sdk.dir=/home/you/Android/Sdk`

| To do this | Run |
|---|---|
| Run the tests | `./gradlew testDebugUnitTest` |
| Build the app | `./gradlew assembleDebug` |
| Put it on a phone connected by USB | `./gradlew installDebug` |
| Build the file for a release (needs the signing key) | `./gradlew assembleRelease` |

The tests are in `app/src/test`. Each one is named in plain English.
