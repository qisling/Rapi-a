# RaPiñA — aptitud de vuelo y bitácora RPA (uso policial)

Un solo código para tres versiones:

| Carpeta | Qué es | Cómo se obtiene |
|---|---|---|
| `docs/` | App web instalable (Android y iPhone) | GitHub Pages la publica sola |
| `android/` | App Android (APK) | Pestaña **Actions → Compilar APK (Android)** |
| `ios/` | App nativa iPhone/iPad | Pestaña **Actions → Compilar iOS (sin firmar)** |

Para cambiar la app basta con reemplazar `docs/index.html`: los flujos de compilación copian ese archivo dentro de Android e iOS antes de compilar.

## 1. Subir el repositorio
1. Crea en github.com un repositorio **público** llamado `Rapi-a` (solo contiene el código; tus registros de vuelo nunca salen del teléfono). Con un repositorio público, GitHub Pages y la compilación para iPhone son gratis.
2. Desde un computador, en el repositorio vacío: **"uploading an existing file"** → arrastra **todo el contenido** de esta carpeta (incluida `.github`; si tu sistema la oculta, activa "mostrar archivos ocultos") → **Commit changes**.
   - Si `.github` no se subió: **Add file → Create new file**, escribe el nombre `.github/workflows/compilar-apk.yml`, pega el contenido del archivo y guarda. Repite con `compilar-ios.yml`.

## 2. Versión web (Android y iPhone) — GitHub Pages
1. **Settings → Pages** → *Source*: "Deploy from a branch" → Branch `main`, carpeta **`/docs`** → Save.
2. En 1–2 minutos queda en `https://qisling.github.io/Rapi-a/`.
3. Android: ábrela en **Chrome** → ⋮ → *Agregar a pantalla principal*.
   iPhone: ábrela en **Safari** → Compartir → *Agregar a pantalla de inicio*.

## 3. APK de Android
1. Pestaña **Actions** → *Compilar APK (Android)* → *Run workflow* (también se ejecuta solo al subir cambios).
2. Al terminar (~4 min): entra a la ejecución → **Artifacts** → descarga *RaPinA-APK*.
3. Pasa `RaPinA.apk` al teléfono, ábrelo y permite *instalar apps de origen desconocido*.

## 4. App nativa para iPhone
Apple solo permite instalar apps firmadas. Hay tres caminos:

- **A. Cuenta de desarrollador de Apple (pago anual)** — la forma formal: abre `ios/` en un Mac con Xcode (instala XcodeGen y ejecuta `xcodegen generate`, luego abre `RaPinA.xcodeproj`), elige tu equipo de firma y distribúyela por **TestFlight** a los teléfonos de la unidad. Es el camino si la institución la adopta.
- **B. Sin pagar, con tu Apple ID (para pruebas)** — en *Actions → Compilar iOS (sin firmar)* descarga `RaPinA-sin-firmar.ipa` y fírmala/instálala desde un computador con una herramienta de carga lateral (por ejemplo Sideloadly o AltStore). Con un Apple ID gratuito la firma vence cada 7 días y hay que reinstalarla.
- **C. Sin instalar nada** — usa la versión web del punto 2. Funciona todo excepto la observación METAR automática (queda el enlace).

## Datos y respaldo
- La bitácora, los planes y los pronósticos descargados se guardan **solo en el teléfono**. Usa *Bitácora → Respaldo* con frecuencia.
- La versión web, el APK y la app de iPhone guardan sus datos por separado.

## Fuentes que consulta la app
Open-Meteo (pronóstico y modelos ECMWF, GFS, ICON, GEM), MET Norway, NOAA SWPC (índice Kp), CelesTrak (órbitas GNSS), OpenStreetMap/Overpass (aeródromos, helipuertos, recintos), NOAA aviationweather.gov (METAR, solo apps instaladas), mapas Esri/OpenStreetMap.

## Descargas directas
- Android: https://github.com/qisling/Rapi-a/releases/download/apk-ultima/RaPinA.apk
- iPhone (sin firmar): https://github.com/qisling/Rapi-a/releases/download/ios-ultima/RaPinA-sin-firmar.ipa
- App web: https://qisling.github.io/Rapi-a/ (requiere activar Pages una vez: Settings → Pages → main /docs)
