# Changelog — LumenPDF

Todos los cambios relevantes de **LumenPDF (Android + Windows PC)** se documentan en este archivo.

## [v2.6.0] — 2026-12-12

### Nuevo: Lector Nativo Interactivo de Archivos Markdown (`.md` / `.markdown`) en Windows PC y Android
- **Renderizado rico GFM + Matemáticas + Código 100% offline:**
  - Soporte nativo para archivos `.md`, `.markdown` y `.mdown` en la biblioteca junto a tus PDFs, con portadas automáticas `"MD"`, metadatos **YAML Frontmatter**, **tablas GFM alineadas**, **bloques de código con resaltado de sintaxis** y botón *Copiar código*, **listas de tareas interactivas (`- [ ]` / `- [x]`)**, resaltados `==texto==` y **alertas estilo GitHub** (`[!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, `[!CAUTION]`).
  - **Fórmulas matemáticas integradas:** renderizado offline con **KaTeX** en PC y formateador matemático offline en Android para `$...$`, `$$...$$`, `\(...\)` y `\[...\]` (respetando precios literales como `$100`).
- **Experiencia de estudio y confort visual completa:**
  - Los 4 temas de lectura (*Día, Sepia, Noche y Papel Suave*), control de tamaño tipográfico (`A- / A+`), ancho de columna en PC (*Compacto / Cómodo / Ancho*), **Índice automático de encabezados (`#` a `######`)**, buscador interno, notas y marcadores por sección, **lectura en voz alta offline (TTS)**, auto-scroll y vista dividida (`MD + PDF` o `MD + Anki`) en escritorio.
- **Botón "Convertir a PDF" en 1 clic (PC y Android):**
  - Convierte cualquier documento Markdown en un **PDF vectorial paginado A4** con encabezados, bloques de código sombreados, citas, tablas, checklists y numeración de páginas, y lo abre al instante en el lienzo PDF para subrayar y dibujar a mano alzada.
- **Generador de Flashcards Anki en 1 clic desde Markdown:**
  - Detecta y extrae automáticamente tarjetas desde encabezados (`## Pregunta` + desarrollo), definiciones `Concepto :: Definición`, bloques `P: / R:` (`Q: / A:`), tablas de 2 columnas y huecos Cloze `{{c1::...}}`, enviándolas directo a **Anki Studio**.
- **Sincronización Wi-Fi Local, Drive, Carpetas Vigiladas y Asociación `.md`:**
  - Asociación de extensiones `.md` y `.markdown` en el instalador de Windows y en Android (`AndroidManifest.xml`), soporte en arrastrar y soltar / carpetas vigiladas y transferencia directa de archivos `.md` + sección actual mediante **Wi-Fi Local Sync & Handoff** entre PC y Android.

---

## [v2.5.1] — 2026-12-02

### Auditoría Integral de Rendimiento, Seguridad, Memoria y Empaquetado (PC + Android)
- **Empaquetado Windows PC ~80% más liviano e ícono nativo:**
  - Se excluyó `node_modules` duplicado dentro de `app.asar` (ya incluido en los bundles de Vite/esbuild), reduciendo drásticamente el peso del instalador `.exe` y del `.zip` portable, y se restauró el embebido del ícono `icon.ico` y metadatos del ejecutable `LumenPDF.exe`.
- **Streaming real sin OOM para archivos gigantes (Anki, Wi-Fi y Google Drive):**
  - **PC (`desktop/`):** descompresión **Zstandard (`fzstd.Decompress`) 100% en streaming por bloques** para `collection.anki21b` y multimedia de Anki 23.10+, transferencia HTTP en streaming directo a disco en Wi-Fi Sync (`POST/GET /api/pdf`) y descargas/subidas resumibles en streaming para Google Drive.
  - **Android (`android/`):** reemplazo de `ZstdInputStream` con finalizador por `ZstdInputStreamNoFinalizer` + `RecyclingBufferPool` sobre stream protegido (elimina el error `Stream closed` del `FinalizerDaemon` y fugas nativas en mazos con miles de archivos), y subida Wi-Fi directa en streaming (`uploadPdfStream`) sin cargar PDFs enteros en la memoria heap.
  - **Paginación SQLite `O(N)` por clave (`WHERE c.id > ?`)** al indexar mazos de decenas de miles de tarjetas en PC y Android.
- **Sincronización sin "resurrección" de borrados (Tombstones) y protección multi-dispositivo:**
  - Las marcas, notas adhesivas, marcadores y colecciones eliminadas ahora registran `deletedIds` (*tombstones*), evitando que vuelvan a aparecer al sincronizar por Wi-Fi o Google Drive entre PC y Android.
  - Android ahora preserva intactos en `lumen_sync.json` los documentos y anotaciones de otros dispositivos que aún no hayan sido descargados localmente.
- **Seguridad y fidelidad en Anki Studio (PC + Android):**
  - Sanitizador HTML endurecido contra XSS (`<script>`, `<iframe>`, `<object>`, atributos `on*`, `javascript:` y cierres `</style>`), aislamiento CSS con `@scope` en PC y bloqueo de navegación externa en el `WebView` de Android.
  - Parser de huecos **Cloze con llaves balanceadas** (soporta LaTeX anidado como `{{c1::\frac{1}{\sqrt{2}}}}`), preservación de desigualdades `<` y `>` en fórmulas KaTeX/matemáticas, generación automática de múltiples tarjetas `c1..cN` al crear notas manuales, reproducción secuencial de múltiples audios `[sound:...]` y soporte de nombres multimedia con `+`, `%` y espacios.
- **Lector PDF, Memoria y Compatibilidad Android 6.0–16:**
  - **Virtualización real de páginas PDF en PC:** libera la memoria GPU/RAM de los `<canvas>` fuera de pantalla en libros de cientos de páginas y divide el foco de atajos en pantalla dividida `PDF + Anki`.
  - **Compatibilidad SQLite en Android 6.0–10 (`API 23–29`):** reemplazo de `ON CONFLICT DO UPDATE` por transacciones `INSERT OR IGNORE` + `UPDATE` compatibles con SQLite 3.9+.
  - **Gestión de memoria en Navigation 3 y WebView (Android):** incorporación de `rememberViewModelStoreNavEntryDecorator()` y `onRelease { webView.destroy() }` para liberar `PdfRenderer`, cachés de bitmaps y motores al cerrar pantallas.
  - **Exportación PDF selectiva con PDFBox y PDFs con contraseña en Android:** las páginas sin marcas conservan su peso y texto vectorial original al 100% (cero OOM en libros largos), y los PDFs desbloqueados con contraseña ahora habilitan Índice (TOC), búsqueda de texto, voz TTS y exportación anotada.
  - **Apertura directa de `.apkg` / `.colpkg` desde Descargas/Telegram/WhatsApp:** detección por `OpenableColumns.DISPLAY_NAME` y bytes mágicos (`PK\x03\x04`) en URIs `content://` opacos, más protección anti fuerza bruta de PIN en Wi-Fi Sync.

---

## [v2.5.0] — 2026-12-02

### Nuevo Módulo: Anki Studio Interactivo (Windows PC + Android)
- **Importación streaming de `.apkg` y `.colpkg` sin límite de tamaño:**
  - Soporta tanto el formato clásico de Anki (`collection.anki2` / `collection.anki21` + `media` JSON) como el formato moderno de **Anki 23.10+** (`collection.anki21b` comprimido con **Zstandard / zstd** + manifiesto Protobuf `MediaEntries` + blobs multimedia zstd).
  - **Cero cuelgues / cero OOM:** extrae los paquetes en streaming directamente a disco (`yauzl` ZIP/ZIP64 + `node:sqlite` en Electron 35 para PC; `ZipInputStream` + `zstd-jni` + SQLite nativo de Android en lotes de 500 tarjetas), manejando mazos gigantes de varios GB (como mazos de medicina con miles de imágenes y audios) con barra de progreso en tiempo real.
  - Asociación de archivos `.apkg` y `.colpkg` tanto en el instalador de Windows como en el sistema de Android (tocar un mazo descargado lo abre e importa directo en LumenPDF).
- **Experiencia de estudio moderna e interactiva (mucho mejor que la app base de Anki):**
  - **Diseño limpio estilo Lumen** con 4 temas de estudio (*Oscuro, Claro, Sepia, OLED*), animación 3D al revelar la tarjeta, barra de progreso de sesión, contador de racha de aciertos seguidos (`🔥 x5`) y pantalla de resumen al finalizar.
  - **Render rico de tarjetas Anki:** HTML/CSS del mazo, **Cloze deletions interactivos** (tocá un hueco para espiarlo antes de voltear), **escribir respuesta (`{{type:...}}`)** con diff visual letra por letra, pistas desplegables (`{{hint:...}}`), furigana japonés, **imágenes con zoom a pantalla completa**, **reproductor de audio integrado (`[sound:...]`)** con velocidad (`0.75x / 1x / 1.25x / 1.5x`) y **fórmulas matemáticas offline** (KaTeX completo en PC + formateador matemático offline en Android).
  - **4 modos de estudio:** **Repaso SRS** (algoritmo de repetición espaciada real con vista previa de intervalos y **Deshacer**), **Modo Quiz (4 opciones automáticas)**, **Repaso libre (Cram)** sin alterar el calendario y **Marcadas / Difíciles**.
  - **Pizarra táctil (Scratchpad) integrada:** dibujá fórmulas, kanjis o esquemas encima/junto a la tarjeta con el dedo, stylus o mouse antes de revelar la respuesta.
  - **Gestos swipe en Android** (deslizar izquierda = Otra vez, derecha = Bien, arriba = Fácil) + **atajos de teclado rápidos en PC** (`Espacio`, `1–4`, `R` repetir audio, `Z` deshacer, `F` marcar, `S` pizarra).
  - **Integración nativa con tus PDFs:** botón **PDF + Anki (pantalla dividida)** en PC para leer tu apunte y repasar tarjetas en paralelo, más botón **Enviar notas a Anki Studio** desde cualquier PDF (PC y Android).
  - **Dashboard de estadísticas y Explorador paginado:** calendario heatmap de actividad, tasa de acierto, racha diaria y búsqueda instantánea paginada en SQLite sobre mazos de decenas de miles de tarjetas.

---

## [v2.4.0] — 2026-11-30

### Sincronización Directa por Wi-Fi Local (LAN) + Handoff (PC ↔ Android)
- **Sin Google Drive ni internet:** cuando tu PC y tu celular/tablet Android están en la misma red Wi-Fi, LumenPDF Desktop inicia un servidor local liviano con auto-descubrimiento UDP y un **PIN de 4 dígitos** para privacidad.
- **Transferencia completa de archivos PDF + marcas/notas/progreso:** descargá y subí PDFs nuevos a velocidad de red local fusionando resaltados, notas, marcadores, colecciones y racha sin conflictos.
- **Handoff "Continuar leyendo" en ambos sentidos:**
  - **PC → Android:** tocá **Wi-Fi → Continuar** en tu Android para traer el PDF abierto en tu PC (si todavía no lo tenés) y abrirlo en la **misma página**.
  - **Android → PC:** desde el lector o menú del PDF tocá **Continuar en PC (Wi-Fi)** para subirlo, sincronizar tus marcas y abrirlo en tu PC exactamente donde quedaste.

### Estudio, Trámites y Productividad (Windows PC + Android)
- **Firma manuscrita guardada (Signature Pad):** dibujá tu firma una sola vez y estampala en 1 toque/clic sobre cualquier PDF (`G` en PC o herramienta **Firma** en Android). Totalmente compatible con Deshacer, Borrador, Sync y exportación PDF.
- **Cuadros de texto libre sobre el PDF:** herramienta **Texto** (`T` en PC y Android) para escribir directo encima de formularios, respuestas o esquemas, sincronizable y exportable.
- **Exportación de Flashcards para Anki (`.csv`):** convierte tus notas adhesivas, citas y marcadores en un archivo `.csv` UTF-8 listo para importar en Anki (soporta citas `"..."`, separador `Pregunta :: Respuesta` y etiquetas por página).
- **Desbloqueo de PDFs con contraseña en Android:** soporte nativo mediante PDFBox para abrir PDFs cifrados desde Android 6 hasta Android 16 (borrando automáticamente la copia temporal al cerrar).
- **Carpetas vigiladas en PC + Carpeta de PDFs de Drive en Android:** agregá carpetas locales en Windows (ej. `Descargas`, `Facultad`) para auto-importar cada PDF nuevo, y vinculá una carpeta `PDFs/` en Google Drive en Android para traer archivos nuevos en 1 toque.
- **Buscador de actualizaciones integrado:** tanto PC como Android consultan GitHub Releases y te avisan cuando haya una versión nueva con enlace de descarga directa.
- **Keystore fijo para Android y bundle optimizado en PC:** se agregó el asistente `android/scripts/generate-keystore.ps1` para generar tu firma fija en 30 segundos y se dividieron chunks de Vite (`pdfjs`, `pdf-lib`, `react`) para un arranque más rápido.

---

## [v2.3.0] — 2026-11-30

### Windows Desktop (`desktop/`)
- **Resaltado visual de búsqueda (`Ctrl+F`):** ahora cada coincidencia aparece iluminada directamente sobre el texto del PDF, con navegación anterior/siguiente y botón para limpiar.
- **Corrección al reabrir PDFs en scroll vertical:** al volver a abrir un documento que estabas leyendo en una página avanzada, salta automáticamente a tu última página guardada sin reiniciarse a la página 1.
- **Rotación de vista (`Shift+R`):** rotá cualquier PDF en incrementos de 90° (0° / 90° / 180° / 270°) manteniendo alineados los resaltados, notas y selección de texto.
- **Ajuste rápido al ancho (`W`):** adapta el zoom automáticamente al ancho real de la ventana (tanto en página individual como en doble página).
- **Impresión directa (`Ctrl+P`):** exporta las anotaciones al vuelo y abre el PDF listo para imprimir desde el menú de exportación o con `Ctrl+P`.
- **Soporte para PDFs protegidos con contraseña:** diálogo integrado para desbloquear documentos cifrados e importarlos sin omitirlos.
- **Persistencia de ventana y atajos de pestañas:** recuerda tamaño, posición y estado maximizado entre sesiones; navegá entre pestañas con `Ctrl+Tab`, `Ctrl+Shift+Tab` y `Ctrl+1..9`.
- **Instalador Windows (`.exe`) con asociación `.pdf`:** además de la versión Portable ZIP, ahora se genera un instalador NSIS (`LumenPDF-v2.3.0-Windows-x64-Setup.exe`) con acceso directo y asociación de archivos `.pdf`.
- **Textos y versión unificados (`v2.3.0`):** nomenclatura universal para sincronización con cualquier celular o tablet Android.

### Android Universal (`android/`)
- **Rotación de vista 90°/180°/270°:** nuevo botón en el menú del lector para girar páginas escaneadas o diapositivas apaisadas manteniendo los trazos y notas alineados en sus coordenadas reales.
- **Sincronización automática con Google Drive al salir del lector:** al volver a la biblioteca después de leer o marcar, si tenés Drive vinculado y auto-sync activado, sube y fusiona tus últimos cambios en segundo plano.
- **Mensaje claro para PDFs con contraseña:** detección limpia de `SecurityException` con aviso claro en español.
- **Soporte opcional de firma Release por variables de entorno:** listo para firmar automáticamente desde GitHub Actions si configurás tu keystore en Secrets (con fallback instalable inmediato si no está configurado).

### GitHub & Automatización
- **Pipeline de Releases automáticos (`.github/workflows/release.yml`):** al subir cualquier tag `v*` (o ejecutarlo manualmente desde GitHub Actions), compila, prueba y publica automáticamente el Release con el APK Universal, el Instalador Windows `.exe`, el Portable `.zip` y `SHA256SUMS.txt`.
- **CI mejorado:** caché de Gradle + verificación `lintVitalRelease` en cada push/PR, más `.gitattributes` para saltos de línea consistentes entre Windows y Linux.

---

## [v2.2.0] — 2026-11-27
- **Compatibilidad Android Universal:** soporte desde Android 6.0 hasta Android 16 (`minSdk 23`, `targetSdk 36`), 4 arquitecturas (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), protección OOM en equipos con poca RAM y diseño adaptable para celulares y tablets.
- **Sincronización bidireccional con Google Drive** en Android (SAF `lumen_sync.json`) y Windows PC (carpeta Drive/OneDrive + API REST v3 OAuth 2.0 + PKCE con cifrado DPAPI).
- **Pomodoro directo en la barra superior** en ambas plataformas.

---

## [v2.0.0] — 2026-11-26
- Lanzamiento inicial de **LumenPDF Desktop** para Windows (pestañas múltiples, Split-View, selección real de texto, exportación vectorial, Caja de Herramientas PDF, confort visual, TTS offline, Pomodoro).
- Lanzamiento de **LumenPDF Android 2.0** con biblioteca, colecciones, confort visual, herramientas de marcado táctil, búsqueda, índice TOC, TTS offline y exportación anotada.
