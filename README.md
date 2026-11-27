# LumenPDF

**Lector, anotador y estudio personal de PDFs para Android (celulares y tablets) y Windows PC — con sincronización por Google Drive.**

Sin publicidad, sin suscripciones, 100% offline cuando leés y diseñado para sesiones largas de lectura y estudio con cuidado visual.

---

## Descargas listas para usar

Descargá la última versión compilada desde la pestaña **[Releases](https://github.com/carrub-py/LumenPDF/releases/latest)**:

| Plataforma | Archivo | Compatibilidad |
| --- | --- | --- |
| **Android (APK Universal)** | `LumenPDF-v2.2.0-Android-Universal.apk` | Android 6.0 – 16 (`minSdk 23`), celulares y tablets (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) |
| **Windows PC (Portable)** | `LumenPDF-v2.0.0-Windows-x64-Portable.zip` | Windows 10 / 11 (x64) — descomprimir y abrir `LumenPDF.exe` |

---

## Características principales

### Lectura cómoda y cuidado visual
- **Control de brillo integrado** (en Android ajusta directo la ventana sin modificar el brillo global del sistema + gesto táctil en el borde izquierdo; en PC atenuador suave + soporte opcional de brillo WMI en notebooks).
- **Filtro cálido anti luz azul** y **Modo Ultra Tenue (Extra Dim)** para leer de noche a oscuras.
- **4 tonos de página:** Día, Sepia, Noche (oscuro de bajo contraste) y Papel suave, más **4 perfiles rápidos** (*Día, Cálida, Noche, Estudio*).
- **Recorte automático de márgenes blancos** para agrandar el texto en cualquier pantalla.
- **Modos de vista:** Scroll continuo vertical, Página individual y **Doble página (libro abierto)** — además de **Pestañas múltiples** y **Vista Dividida (Split-View)** en PC.
- **Auto-scroll manos libres** con velocidad regulable y **cambio de página con botones de volumen** en Android.

### Marcado simple y herramientas de estudio
- **7 colores en 1 toque** (Amarillo, Verde, Celeste, Rosa, Naranja, Violeta, Rojo) con 3 grosores y opacidad ajustable.
- **Herramientas:** Resaltador libre, **Línea recta automática** (ideal con dedos incluso en PDFs escaneados), **Subrayado recto**, **Recuadro** para gráficos/fórmulas, Lápiz fino, Borrador por trazo, Notas adhesivas y Deshacer/Rehacer.
- **En Android:** multitáctil inteligente (**1 dedo marca**, **2 dedos hacen zoom/scroll** sin salir del modo marcado) y barra flotante reposicionable (abajo / derecha / izquierda).
- **En PC:** **selección real de texto con el mouse** (copiar, resaltar exacto o crear nota con cita al instante) y **exportación vectorial** (el texto sigue siendo nítido y seleccionable).
- **Búsqueda de texto completa**, **Índice automático de capítulos (TOC)**, botón **"Volver a pág. anterior"** tras saltar, **Lectura en voz alta offline (TTS)** y **Temporizador Pomodoro** directo en la barra superior.

### Gestión, Herramientas PDF y Sincronización con Google Drive
- **Biblioteca completa:** colecciones con color, favoritos, búsqueda, vista cuadrícula/lista, miniaturas automáticas, barra de progreso y estadísticas diarias con racha de lectura.
- **Caja de Herramientas PDF (PC):** Unir PDFs, Extraer/Dividir rangos de páginas (`1-5, 8, 12`), Rotar páginas y Convertir imágenes PNG/JPG a PDF.
- **Sincronización bidireccional PC ↔ Android (Google Drive):**
  - **En PC:** elegí una carpeta de **Google Drive para ordenadores / OneDrive** (auto-sincronización en segundo plano) o conectá **Google Drive directo por API OAuth 2.0 + PKCE** (tokens cifrados con Windows DPAPI).
  - **En Android:** tocá el botón **Drive** en la biblioteca, vinculá el mismo archivo `lumen_sync.json` en tu Google Drive y sincronizá en 1 toque (o automáticamente al abrir).
  - Fusión sin conflictos: combina marcas, notas más recientes, marcadores, colecciones, progreso y racha emparejando tus PDFs por título aunque las rutas de Windows y Android sean diferentes.

---

## Atajos de teclado (Windows PC)

| Atajo | Acción |
| --- | --- |
| `Ctrl + O` | Importar PDFs |
| `Ctrl + F` | Buscar texto en el PDF |
| `Ctrl + W` | Cerrar pestaña actual |
| `Ctrl + Rueda` / `Ctrl + +` / `-` / `0` | Zoom fluido / Restablecer 100% |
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
└── .github/workflows # Integración continua (pruebas y compilación automática)
```

---

## Compilar desde el código fuente

### Android (`android/`)
Requiere **JDK 17** y **Android SDK (API 36)**.

```bash
cd android
./gradlew testDebugUnitTest assembleRelease
```
El APK generado queda en `android/app/build/outputs/apk/release/app-release.apk`.

### Windows PC (`desktop/`)
Requiere **Node.js 20+**.

```bash
cd desktop
npm install
npm run typecheck
npm test
npm run pack:win
```
El ejecutable queda en `desktop/dist-app/win-unpacked/LumenPDF.exe`.

---

## Licencia

Distribuido bajo licencia [MIT](LICENSE).
