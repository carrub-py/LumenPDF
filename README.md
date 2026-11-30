# LumenPDF

[![Build & Test](https://github.com/carrub-py/LumenPDF/actions/workflows/build.yml/badge.svg)](https://github.com/carrub-py/LumenPDF/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/carrub-py/LumenPDF?label=Release&color=f5ba4b)](https://github.com/carrub-py/LumenPDF/releases/latest)
[![Android](https://img.shields.io/badge/Android-6.0%20--%2016-3DDC84?logo=android&logoColor=white)](https://github.com/carrub-py/LumenPDF/releases/latest)
[![Windows](https://img.shields.io/badge/Windows-10%20%2F%2011%20x64-0078D6?logo=windows&logoColor=white)](https://github.com/carrub-py/LumenPDF/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**Lector, anotador y estudio personal de PDFs para Android (celulares y tablets) y Windows PC — con sincronización por Google Drive.**

Sin publicidad, sin suscripciones, 100% offline cuando leés y diseñado para sesiones largas de lectura y estudio con cuidado visual.

---

## Descargas listas para usar

Descargá la última versión compilada desde **[Releases](https://github.com/carrub-py/LumenPDF/releases/latest)**:

| Plataforma | Archivo | Notas |
| --- | --- | --- |
| **Android (APK Universal)** | `LumenPDF-v2.3.0-Android-Universal.apk` | Android 6.0 – 16 (`minSdk 23`), celulares y tablets (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) |
| **Windows PC (Instalador)** | `LumenPDF-v2.3.0-Windows-x64-Setup.exe` | Windows 10 / 11 (x64) — instala con accesos directos y asociación `.pdf` |
| **Windows PC (Portable)** | `LumenPDF-v2.3.0-Windows-x64-Portable.zip` | Sin instalación — descomprimir y abrir `LumenPDF.exe` |

---

## Características principales

### Lectura cómoda y cuidado visual
- **Control de brillo integrado:** en Android ajusta directo la ventana sin modificar el brillo global del sistema + gesto táctil en el borde izquierdo; en PC atenuador suave + soporte opcional de brillo WMI en notebooks.
- **Filtro cálido anti luz azul** y **Modo Ultra Tenue (Extra Dim)** para leer de noche a oscuras.
- **4 tonos de página:** Día, Sepia, Noche (oscuro de bajo contraste) y Papel suave, más **4 perfiles rápidos** (*Día, Cálida, Noche, Estudio*).
- **Recorte automático de márgenes blancos**, **Ajuste rápido al ancho (`W`)** y **Rotación de vista 90°/180°/270°** (tanto en PC como en Android, manteniendo tus marcas alineadas).
- **Modos de vista:** Scroll continuo vertical (retomando tu última página automáticamente), Página individual y **Doble página (libro abierto)** — además de **Pestañas múltiples (`Ctrl+Tab`)** y **Vista Dividida (Split-View)** en PC.
- **Auto-scroll manos libres** con velocidad regulable y **cambio de página con botones de volumen** en Android.
- **PDFs protegidos con contraseña:** soporte integrado de desbloqueo en Windows PC y aviso claro en Android.

### Marcado simple y herramientas de estudio
- **7 colores en 1 toque** (Amarillo, Verde, Celeste, Rosa, Naranja, Violeta, Rojo) con 3 grosores y opacidad ajustable.
- **Herramientas:** Resaltador libre, **Línea recta automática** (ideal con dedos incluso en PDFs escaneados), **Subrayado recto**, **Recuadro** para gráficos/fórmulas, Lápiz fino, Borrador por trazo, Notas adhesivas y Deshacer/Rehacer.
- **En Android:** multitáctil inteligente (**1 dedo marca**, **2 dedos hacen zoom/scroll** sin salir del modo marcado) y barra flotante reposicionable (abajo / derecha / izquierda).
- **En PC:** **selección real de texto con el mouse** (copiar, resaltar exacto o crear nota con cita al instante), **exportación vectorial** (el texto sigue siendo nítido y seleccionable) e **impresión directa (`Ctrl+P`)**.
- **Búsqueda de texto completa** (con resaltado visual de coincidencias en la página y salto anterior/siguiente en PC), **Índice automático de capítulos (TOC)**, botón **"Volver a pág. anterior"** tras saltar, **Lectura en voz alta offline (TTS)** y **Temporizador Pomodoro** directo en la barra superior.

### Gestión, Herramientas PDF y Sincronización con Google Drive
- **Biblioteca completa:** colecciones con color, favoritos, búsqueda, vista cuadrícula/lista, miniaturas automáticas, barra de progreso y estadísticas diarias con racha de lectura.
- **Caja de Herramientas PDF (PC):** Unir PDFs, Extraer/Dividir rangos de páginas (`1-5, 8, 12`), Rotar páginas permanentemente y Convertir imágenes PNG/JPG a PDF.
- **Sincronización bidireccional PC ↔ Android (Google Drive):**
  - **En PC:** elegí una carpeta de **Google Drive para ordenadores / OneDrive** (auto-sincronización en segundo plano) o conectá **Google Drive directo por API OAuth 2.0 + PKCE** (tokens cifrados con Windows DPAPI).
  - **En Android:** tocá el botón **Drive** en la biblioteca, vinculá el mismo archivo `lumen_sync.json` en tu Google Drive y sincronizá en 1 toque (también sincroniza automáticamente al abrir la app y al salir del lector).
  - Fusión sin conflictos: combina marcas, notas más recientes, marcadores, colecciones, progreso y racha emparejando tus PDFs por título aunque las rutas de Windows y Android sean diferentes.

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
Requiere **Node.js 20+**.

```bash
cd desktop
npm ci
npm run typecheck
npm test
npm run pack:win:all
```
Genera el instalador `desktop/dist-app/LumenPDF-v2.3.0-Windows-x64-Setup.exe` y la versión portable en `desktop/dist-app/win-unpacked/LumenPDF.exe`.

### Publicar una nueva versión automáticamente (GitHub Releases)
Cada vez que subís un tag `v*` (por ejemplo `git tag -a v2.3.0 -m "v2.3.0" && git push origin main --tags`), el workflow [release.yml](.github/workflows/release.yml) compila y prueba Android + Windows PC y publica el Release automáticamente con el APK, el instalador `.exe`, el `.zip` portable y `SHA256SUMS.txt`.

*(Opcional: si querés firmar el APK con tu propia clave release en GitHub Actions, podés configurar los secrets `LUMEN_KEYSTORE_BASE64`, `LUMEN_KEYSTORE_PASSWORD`, `LUMEN_KEY_ALIAS` y `LUMEN_KEY_PASSWORD` en Settings → Secrets).*

---

## Licencia

Distribuido bajo licencia [MIT](LICENSE).
