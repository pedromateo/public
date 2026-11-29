# IPTVisor

Reproductor IPTV nativo para Android desarrollado en **Kotlin** y **Jetpack Compose (Material 3)** con soporte para listas **M3U** y **Xtream Codes**, reproducción mediante **Media3 (ExoPlayer)** y envío a **Google Cast**.

## Características principales

- **Múltiples listas IPTV**: gestión de playlists **M3U** (URL o archivo local) y servidores **Xtream Codes** con configuración opcional de `User-Agent`.
- **Parsers en streaming**: lectura incremental de listas extensas (`M3uStreamingParser` y `XtreamStreamingClient`) directamente hacia la base de datos local **Room** para mantener un consumo de memoria reducido.
- **Organización por contenido**: pestañas dedicadas para **Favoritos**, **Directo** (TV en vivo), **Películas** (VOD) y **Series** (con detalle por temporadas y episodios).
- **Favoritos estables**: marcadores de categorías y streams con claves estables (`StableKey`) que se conservan tras actualizar las listas.
- **Reproductor Media3 + PiP + Cast**:
  - Reproducción con **AndroidX Media3 / ExoPlayer** y soporte **HLS**.
  - Modo **Picture-in-Picture (PiP)** configurado en la actividad principal.
  - Integración con **Google Cast** (`CastOptionsProvider` y `media3-cast`).
- **Copia de seguridad (`ConfigBackupManager`)**: exportación e importación en formato JSON (`iptvisor-backup.json`) de listas, credenciales y favoritos para conservarlos entre reinstalaciones.

## Requisitos técnicos

- **Android minSdk**: `24` (Android 7.0)
- **compileSdk / targetSdk**: `35`
- **JDK**: `17`
- **Gradle**: `8.10.2` (AGP `8.7.3`, Kotlin `2.0.21`)

## Stack principal

- **UI**: Jetpack Compose (`composeBom 2024.11.00`), Material 3, Navigation Compose, Coil.
- **Datos y red**: Room (`2.6.1`) con KSP, OkHttp (`4.12.0`), Gson (`2.11.0`), Kotlin Coroutines (`1.9.0`).
- **Multimedia**: AndroidX Media3 (`1.5.0`: `exoplayer`, `exoplayer-hls`, `ui`, `cast`), Play Services Cast Framework (`22.0.0`), MediaRouter (`1.7.0`).

## Estructura del proyecto

```text
app/src/main/java/com/iptvisor/app/
├── MainActivity.kt                  # Punto de entrada y grafo de navegación Compose
├── IPTVisorApp.kt                   # Inicialización de aplicación y dependencias
├── data/
│   ├── backup/ConfigBackupManager.kt # Backup/restauración JSON de listas y favoritos
│   ├── local/                       # Room: AppDatabase, Daos, Entities
│   ├── model/                       # Enums, SeriesModels, StableKey
│   ├── remote/                      # M3uStreamingParser, XtreamStreamingClient, StreamUrlBuilder, HttpClientFactory
│   └── repository/PlaylistRepository.kt
├── player/
│   ├── PlaybackManager.kt           # Gestión de reproducción Media3 y Cast
│   └── CastOptionsProvider.kt
└── ui/
    ├── playlists/                   # Selector y gestión de listas
    ├── home/                        # Pestañas Favoritos, Directo, Películas y Series
    ├── streams/                     # Listado por categoría y detalle de series
    ├── player/                      # Pantalla de reproducción
    └── theme/
```

## Compilación y tests

Desde el directorio `iptvisor/`:

```bash
# Ejecutar tests unitarios y lint
gradle testDebugUnitTest lintDebug

# Compilar APK Debug
gradle assembleDebug

# Compilar APK Release (opcionalmente firmado con variables de entorno)
# KEYSTORE_FILE=... KEYSTORE_PASSWORD=... KEY_ALIAS=... KEY_PASSWORD=...
gradle assembleRelease
```

Los tests unitarios cubren `StableKeyTest`, `M3uStreamingParserTest`, `StreamUrlBuilderTest` y `XtreamStreamingClientTest`.

## CI/CD

El workflow [`.github/workflows/build.yml`](.github/workflows/build.yml) se ejecuta en cada push a `main` o manualmente (`workflow_dispatch`):

1. Ejecuta `gradle testDebugUnitTest lintDebug`.
2. Compila el APK (`assembleRelease` si existen los secretos de firma `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD`, o `assembleDebug` en caso contrario).
3. Verifica la firma del APK con `apksigner` y publica el artefacto en la release de GitHub bajo el tag `iptvisor-latest-apk`.
