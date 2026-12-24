# Donghua TV — Android

Aplicación Android en Kotlin + Jetpack Compose para buscar series donghua subtituladas en español.

- Catálogo y buscador de series.
- Al elegir un episodio, la app consulta las fuentes configuradas y abre el reproductor incrustado dentro de la aplicación.
- La compatibilidad depende del servidor de vídeo y de Android WebView. Que una página termine de cargar **no significa** que el vídeo haya comenzado.
- El reproductor admite el modo de pantalla completa solicitado por el servidor. El botón Atrás vuelve a la pantalla de la serie.
- Los errores de carga y los cierres del motor WebView se muestran en el área del reproductor y quedan registrados en el diagnóstico.

## Compilar el APK

La compilación se realiza con GitHub Actions mediante el workflow **Build Donghua TV APK**. Al terminar, descarga el artefacto **DonghuaTV-apks**, que contiene las variantes debug y release.

Requisitos: Android 8.0 (API 26) o posterior e internet para consultar episodios.
