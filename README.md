# Strava Alternative - Android Run Tracker

A complete, open-source Android run tracker inspired by Strava and Nike Run Club. Built with modern Android development practices including Kotlin, Jetpack Compose, MVVM, and MapLibre.

## 🏃‍♂️ Features

- **GPS Tracking** - High-accuracy location tracking with FusedLocationProviderClient and GNSS fallback
- **Vector Maps** - MapLibre Android SDK with OpenFreeMap tiles (no API key required)
- **Rich HUD** - Scrollable pace/time panel with lap button, options, and auto-pause/resume
- **Woody Cat Theme** - 6 color palettes (Cyan, Red, Amber, Green, Purple, Mono) with macOS-style glass/translucency
- **Audio Cues** - Text-to-speech announcements for lap splits, goals, auto-pause/resume, and run finish
- **Auto-pause/Resume** - Intelligent speed-based detection with displacement fallback for null speed GPS fixes
- **Lap Tracking** - Auto-lap at configured distances with manual lap button
- **Goals** - Distance and duration goals with progress tracking
- **Run History** - JSON-based persistence with GPX export/import
- **Settings** - Comprehensive settings screen for all preferences
- **Background Tracking** - Foreground service with proper lifecycle management
- **GPX Support** - Export/import runs as GPX files

## 📱 Screenshots

*(Add screenshots here when available)*

## 📦 Download

Download the latest APK from the [Releases page](https://github.com/Abdou01011/run-tracker/releases).

## 🛠️ Development

### Prerequisites
- Android Studio Flamingo or later
- JDK 21
- Gradle 8.9

### Build & Run
```bash
# Clone the repository
git clone git@github.com:Abdou01011/run-tracker.git
cd run-tracker

# Build debug APK
./gradlew assembleDebug

# Run unit tests
./gradlew testDebugUnitTest
```

### Architecture
- **MVVM** with Kotlin Coroutines and StateFlow
- **Jetpack Compose** for UI
- **MapLibre** for vector maps
- **Room/SharedPreferences** for data persistence
- **Foreground Service** for background tracking

## 📄 License

MIT License - see [LICENSE](LICENSE) file

## 🤝 Contributing

1. Fork the repository
2. Create a feature branch
3. Commit your changes
4. Push to the branch
5. Open a pull request

---

*Built with ❤️ for runners who want privacy-first, open-source tracking.*