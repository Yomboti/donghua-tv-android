# Donghua TV — Android

App Android (Kotlin + Jetpack Compose) para ver series donghua en español.

- Catálogo completo (657 series) con conteo de capítulos verificado por serie.
- Buscador tolerante a faltas: escribe parecido y salen las series más cercanas.
- Al tocar una serie eliges el episodio dentro de la app.
- El reproductor pide el video real del capítulo (sin cargar la página de la fuente) y lo reproduce en la pantalla de la app.
- Si un servidor bloquea la incrustación, hay botón **Abrir en navegador** por episodio.

## Compilar el APK

Opción A (GitHub Actions): este repo trae `.github/workflows/build-apk.yml`.
En la pestaña Actions ejecuta **Build Donghua TV APK** y descarga el artefacto `DonghuaTV-debug`.

Opción B (local): necesitas JDK 17 + Android SDK 34.
```bash
./gradlew :app:assembleDebug
# APK en app/build/outputs/apk/debug/app-debug.apk
```

Requisitos: Android 8.0+ (API 26+), internet para pedir el reproductor del capítulo.
