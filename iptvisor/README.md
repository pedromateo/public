# IPTVisor

Reproductor IPTV multiplataforma (**Android** e **iOS**) desarrollado con **Kotlin Multiplatform (KMP)** y **Compose Multiplatform (Material 3)** con soporte para listas **M3U** y **Xtream Codes**.

## Características principales

- **Código compartido (~95%)**: interfaz Material 3, navegación, ViewModels, parsers M3U/Xtream, base de datos Room KMP con búsqueda FTS4 y sistema de backups en `composeApp/src/commonMain/`.
- **Múltiples listas IPTV**: gestión de playlists **M3U** (URL o archivo local) y servidores **Xtream Codes** con configuración opcional de `User-Agent`.
- **Parsers en streaming**: lectura incremental de listas extensas (`M3uStreamingParser` y `XtreamStreamingClient`) directamente hacia **Room KMP + SQLite** (`BundledSQLiteDriver`) para mantener un consumo de memoria reducido.
- **Organización por contenido**: pestañas dedicadas para **Favoritos**, **Directo** (TV en vivo), **Películas** (VOD) y **Series** (con detalle por temporadas y episodios).
- **Favoritos estables**: marcadores de categorías y streams con claves estables (`StableKey`) que se conservan tras actualizar las listas.
- **Reproductor nativo por plataforma**:
  - **Android**: **Media3 / ExoPlayer** + **Picture-in-Picture (PiP)** + **Google Cast**.
  - **iOS**: Reproductor híbrido **AVPlayer** (HLS/MP4, **PiP** y **AirPlay** nativo) + **MobileVLCKit** (`.ts`, MKV, AVI y fallback automático).
- **Copia de seguridad interoperable (`ConfigBackupManager`)**: exportación e importación en formato JSON (`iptvisor-backup.json`) compatible entre Android e iOS.

## Estructura del proyecto

```text
├── composeApp/
│   ├── src/commonMain/kotlin/com/iptvisor/app/
│   │   ├── IPTVisorApp.kt              # Grafo de navegación Compose Multiplatform
│   │   ├── di/AppContainer.kt          # Contenedor de dependencias compartido
│   │   ├── data/                       # Room KMP, parsers Ktor, modelos y backup JSON
│   │   ├── platform/Platform.kt        # Abstracciones expect/actual (I/O, crypto, fechas)
│   │   ├── player/PlaybackManager.kt   # Contrato expect/actual de reproducción
│   │   └── ui/                         # 5 pantallas y ViewModels compartidos
│   ├── src/commonTest/                 # Tests unitarios multiplataforma
│   ├── src/androidMain/                # Media3 ExoPlayer, Google Cast, MediaStore/SAF
│   └── src/iosMain/                    # Puente iOS, Ktor Darwin, UIDocumentPicker
└── iosApp/
    ├── project.yml                     # Definición XcodeGen (iOS 16.0+, MobileVLCKit)
    └── IPTVisorApp/                    # App SwiftUI + IosHybridPlayerBackend.swift
```

## Compilación y tests

### Android (Linux / macOS / Windows)
```bash
gradle :composeApp:testDebugUnitTest :composeApp:lintDebug
gradle :composeApp:assembleDebug
```

### iOS (requiere macOS + Xcode + XcodeGen)
```bash
gradle :composeApp:iosSimulatorArm64Test
cd iosApp && xcodegen generate
xcodebuild -project IPTVisor.xcodeproj -scheme IPTVisor -sdk iphoneos -configuration Release archive
```

## CI/CD

El workflow [`.github/workflows/build.yml`](.github/workflows/build.yml) se ejecuta en cada push a `main` o manualmente (`workflow_dispatch`):

1. **Job `android` (`ubuntu-latest`)**: ejecuta `:composeApp:testDebugUnitTest :composeApp:lintDebug` y compila el APK (firmado o debug).
2. **Job `ios` (`macos-latest`)**: ejecuta `:composeApp:iosSimulatorArm64Test`, genera el proyecto con `xcodegen` y empaqueta `IPTVisor-unsigned.ipa` (listo para AltStore / SideStore / Sideloadly).
3. **Job `release`**: publica tanto el `.apk` como el `.ipa` en la Release de GitHub bajo el tag `iptvisor-latest`.
