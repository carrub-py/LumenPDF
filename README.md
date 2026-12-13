# LumenPDF

[![Build & Test](https://github.com/carrub-py/LumenPDF/actions/workflows/build.yml/badge.svg)](https://github.com/carrub-py/LumenPDF/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/carrub-py/LumenPDF?label=Release&color=f5ba4b)](https://github.com/carrub-py/LumenPDF/releases/latest)
[![Android](https://img.shields.io/badge/Android-6.0%20--%2016-3DDC84?logo=android&logoColor=white)](https://github.com/carrub-py/LumenPDF/releases/latest)
[![Windows](https://img.shields.io/badge/Windows-10%20%2F%2011%20x64-0078D6?logo=windows&logoColor=white)](https://github.com/carrub-py/LumenPDF/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**Lector y anotador de PDFs, documentos Markdown (`.md`) y estudio interactivo de mazos Anki (`.apkg` / `.colpkg`) para Android (celulares y tablets) y Windows PC — con sincronización Wi-Fi local y Google Drive.**

Sin publicidad, sin suscripciones, 100% offline cuando leés o estudiás y diseñado para sesiones largas con cuidado visual.

---

## Descargas listas para usar

Descargá la última versión compilada desde **[Releases](https://github.com/carrub-py/LumenPDF/releases/latest)**:

| Plataforma | Archivo | Notas |
| --- | --- | --- |
| **Android (APK Universal)** | `LumenPDF-v2.6.0-Android-Universal.apk` | Android 6.0 – 16 (`minSdk 23`), celulares y tablets (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) |
| **Windows PC (Instalador)** | `LumenPDF-v2.6.0-Windows-x64-Setup.exe` | Windows 10 / 11 (x64) — instala con accesos directos y asociación `.pdf`, `.md`, `.markdown`, `.apkg`, `.colpkg` |
| **Windows PC (Portable)** | `LumenPDF-v2.6.0-Windows-x64-Portable.zip` | Sin instalación — descomprimir y abrir `LumenPDF.exe` |

---

## Características principales

### Lector Markdown Nativo Interactivo (`.md` / `.markdown` en PC y Android)
- **Tipografía rica y 100% offline:** soporte nativo de **tablas GFM**, **bloques de código con resaltado de sintaxis** y botón *Copiar*, **fórmulas matemáticas** (`$...$`, `$$...$$`, `\(...\)`, `\[...\]` con KaTeX en PC y formateador offline en Android), **alertas estilo GitHub** (`> [!NOTE]`, `> [!TIP]`, `> [!IMPORTANT]`, `> [!WARNING]`, `> [!CAUTION]`), **listas de tareas interactivas** (`- [ ]` / `- [x]`) y metadatos YAML Frontmatter.
- **Confort visual, Índice, Búsqueda y Voz TTS:** los mismos 4 temas (*Día, Sepia, Noche y Suave*), ajuste de tamaño de letra (`A- / A+`), índice automático de encabezados (`#`, `##`, `###`), búsqueda interna, notas/marcadores por sección y lectura en voz alta offline.
- **Convertir a PDF en 1 clic:** transformá cualquier `.md` en un **PDF vectorial paginado A4** dentro de tu biblioteca para subrayarlo o dibujarle encima con el dedo, stylus o mouse.
- **Markdown → Anki Studio en 1 clic:** extrae flashcards automáticamente desde encabezados `## Pregunta`, pares `Concepto :: Definición`, bloques `P: / R:`, tablas de 2 columnas y huecos Cloze `{{c1::...}}` (o seleccionando cualquier cita).
- **Sincronización Wi-Fi Local, Drive y asociación `.md`:** abrí archivos `.md` directamente desde el Explorador de Windows o el gestor de archivos de Android, y pasalos entre tu PC y tu tablet/celular por **Wi-Fi Local** continuando exactamente en la misma sección.

### Anki Studio integrado (PC y Android — `.apkg` / `.colpkg` sin límite de tamaño)
- **Importación streaming para mazos gigantes:** soporta archivos `.apkg` y `.colpkg` de cualquier tamaño (incluso varios GB), tanto formato clásico (`anki2` / `anki21` + JSON) como formato moderno **Anki 23.10+** (`collection.anki21b` zstd + Protobuf), guardando tarjetas en SQLite en disco y multimedia en caché streaming sin llenar la RAM.
- **Estudio interactivo y moderno:** temas *Oscuro, Claro, Sepia y OLED*, animación 3D al revelar, **gestos swipe en Android** y atajos de teclado en PC (`Espacio`, `1–4`, `R`, `Z`, `F`, `S`).
- **4 modos de estudio:** **Repaso SRS** con intervalos reales, **Quiz de 4 opciones automáticas**, **Repaso libre (Cram)** y **Marcadas / Difíciles**.
- **Contenido rico completo:** Cloze deletions interactivos (clic/toque para espiar), campo de escritura `{{type:...}}` con diff letra por letra, imágenes con zoom a pantalla completa, reproductor de audio (`[sound:...]`) con velocidad `0.75x–1.5x`, fórmulas matemáticas (KaTeX offline en PC) y **pizarra táctil (Scratchpad)** para practicar fórmulas, kanjis o esquemas.
- **Conectado con tus PDFs:** vista dividida **PDF + Anki** en PC, creación rápida de mazos desde tus notas de cualquier PDF, calendario heatmap y buscador paginado en SQLite.

### Lectura cómoda y cuidado visual
- **Control de brillo integrado:** en Android ajusta directo la ventana sin modificar el brillo global del sistema + gesto táctil en el borde izquierdo; en PC atenuador suave + soporte opcional de brillo WMI en notebooks.
- **Filtro cálido anti luz azul** y **Modo Ultra Tenue (Extra Dim)** para leer de noche a oscuras.
- **4 tonos de página:** Día, Sepia, Noche (oscuro de bajo contraste) y Papel suave, más **4 perfiles rápidos** (*Día, Cálida, Noche, Estudio*).
- **Recorte automático de márgenes blancos**, **Ajuste rápido al ancho (`W`)** y **Rotación de vista 90°/180°/270°** (tanto en PC como en Android, manteniendo tus marcas alineadas).
- **Modos de vista:** Scroll continuo vertical (retomando tu última página automáticamente), Página individual y **Doble página (libro abierto)** — además de **Pestañas múltiples (`Ctrl+Tab`)** y **Vista Dividida (Split-View)** en PC.
- **Auto-scroll manos libres** con velocidad regulable y **cambio de página con botones de volumen** en Android.
- **PDFs protegidos con contraseña:** desbloqueo integrado tanto en Windows PC como en Android (vía PDFBox, compatible desde Android 6 hasta 16).

### Marcado simple, Firma y herramientas de estudio
- **7 colores en 1 toque** (Amarillo, Verde, Celeste, Rosa, Naranja, Violeta, Rojo) con 3 grosores y opacidad ajustable.
- **Herramientas:** Resaltador libre, **Línea recta automática**, **Subrayado recto**, **Recuadro** para gráficos/fórmulas, Lápiz fino, Borrador por trazo, Notas adhesivas, **Cuadros de texto libre (`T`)**, **Firma manuscrita guardada (`G`)** y Deshacer/Rehacer.
- **En Android:** multitáctil inteligente (**1 dedo marca**, **2 dedos hacen zoom/scroll** sin salir del modo marcado) y barra flotante reposicionable (abajo / derecha / izquierda).
- **En PC:** **selección real de texto con el mouse** (copiar, resaltar exacto o crear nota con cita al instante), **exportación vectorial** e **impresión directa (`Ctrl+P`)**.
- **Estudio avanzado:** Búsqueda de texto completa (con resaltado visual en PC), Índice automático (TOC), botón **"Volver a pág. anterior"**, **Lectura en voz alta offline (TTS)**, **Temporizador Pomodoro** en barra superior y **Exportación de Flashcards para Anki (`.csv`)**.

### Sincronización Wi-Fi Local (LAN), Google Drive y Carpetas Vigiladas
- **Sincronización directa por Wi-Fi Local + Handoff (PC ↔ Android sin Drive ni internet):**
  - Al estar en la misma red Wi-Fi, Android detecta tu PC automáticamente y se empareja con un **PIN de 4 dígitos**.
  - **Continuar leyendo al instante:** pasá el PDF que estás leyendo en la PC a tu tablet/celular en 1 toque (transfiriendo el archivo `.pdf` + todas tus marcas y abriendo exactamente la misma página), o enviá un PDF desde Android a tu PC (**Continuar en PC**).
  - **Sincronización bidireccional completa** de PDFs, resaltados, notas, marcadores, colecciones y rachas a velocidad de red local.
- **Sincronización con Google Drive:**
  - **En PC:** carpeta de **Google Drive / OneDrive** (auto-sync) o **Google Drive API v3 (OAuth 2.0 + PKCE)** con cifrado DPAPI.
  - **En Android:** vinculá `lumen_sync.json` y una **carpeta de PDFs en Drive** para auto-importar archivos nuevos y sincronizar al abrir y salir del lector.
- **Carpetas vigiladas (PC):** elegí carpetas como `Descargas` o `Facultad` para que cada PDF nuevo se importe automáticamente a tu biblioteca.
- **Buscador de actualizaciones integrado:** PC y Android verifican GitHub Releases y te avisan cuando haya una versión nueva.
- **Caja de Herramientas PDF (PC):** Unir PDFs, Extraer/Dividir rangos (`1-5, 8, 12`), Rotar páginas y Convertir imágenes PNG/JPG a PDF.

---

## Atajos de teclado (Windows PC)

| Atajo | Acción |
| --- | --- |
| `Ctrl + O` | Importar PDFs |
| `Ctrl + F` | Buscar texto con resaltado en página |
| `Ctrl + P` | Imprimir PDF (incluye anotaciones) |
| `Ctrl + Tab` / `Ctrl + 1..9` | Cambiar entre pestañas abiertas |
| `Ctrl + W` | Cerrar pestaña actual |
| `Ctrl + Rueda` / `Ctrl + +` / `-` / `0` | Zoom fluido / Restablecer 100% |
| `W` / `Shift + R` | Ajustar al ancho / Rotar vista 90° |
| `Ctrl + Z` / `Ctrl + Y` | Deshacer / Rehacer marca |
| `1` al `7` | Cambiar color al instante |
| `V` | Seleccionar y copiar texto |
| `H` / `S` / `U` / `R` | Resaltador / Línea recta / Subrayar / Recuadro |
| `P` / `E` / `N` | Lápiz / Borrador / Nota adhesiva |
| `T` / `G` | Cuadro de texto libre / Firma manuscrita guardada |
| `B` / `F11` / `F1` | Marcador / Pantalla completa / Ver atajos |

---

## Estructura del repositorio

```text
LumenPDF/
├── android/          # App nativa Android (Kotlin, Jetpack Compose, SQLite, PdfRenderer, PDFBox)
├── desktop/          # App de escritorio Windows (Electron, React, TypeScript, PDF.js, pdf-lib)
├── CHANGELOG.md      # Historial de versiones
└── .github/workflows # CI automático (build.yml) y publicación automática de Releases (release.yml)
```

---

## Compilar desde el código fuente

### Android (`android/`)
Requiere **JDK 17** y **Android SDK (API 36)**.

```bash
cd android
./gradlew testDebugUnitTest assembleRelease lintVitalRelease
```
El APK generado queda en `android/app/build/outputs/apk/release/app-release.apk`.

### Windows PC (`desktop/`)
Requiere **Node.js 22.13+** (para `node:sqlite` nativo).

```bash
cd desktop
npm ci
npm run typecheck
npm test
npm run pack:win:all
```
Genera el instalador `desktop/dist-app/LumenPDF-v2.6.0-Windows-x64-Setup.exe` y la versión portable en `desktop/dist-app/win-unpacked/LumenPDF.exe`.

### Publicar una nueva versión automáticamente (GitHub Releases)
Cada vez que subís un tag `v*` (por ejemplo `git tag -a v2.6.0 -m "v2.6.0" && git push origin main --tags`), el workflow [release.yml](.github/workflows/release.yml) compila y prueba Android + Windows PC y publica el Release automáticamente con el APK, el instalador `.exe`, el `.zip` portable y `SHA256SUMS.txt`.

*(Opcional — muy recomendado para actualizaciones sin desinstalar en Android: corré `android/scripts/generate-keystore.ps1` una sola vez para generar tu firma fija y cargá los 4 secrets `LUMEN_KEYSTORE_BASE64`, `LUMEN_KEYSTORE_PASSWORD`, `LUMEN_KEY_ALIAS` y `LUMEN_KEY_PASSWORD` en Settings → Secrets).*

---

## Licencia

Distribuido bajo licencia [MIT](LICENSE).
