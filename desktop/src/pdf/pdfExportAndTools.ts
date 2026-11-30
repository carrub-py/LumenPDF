import { PDFDocument, StandardFonts, degrees, rgb } from 'pdf-lib';
import type { AnnotationStroke, StickyNote } from '../types/lumen';
import { argbToRgbNormalized } from '../utils/geometry';

/**
 * Burns all highlights, straight lines, underlines, rectangle boxes, pen strokes, and sticky notes
 * directly into the original vector PDF using pdf-lib (keeps original text 100% crisp & selectable!).
 */
export async function exportAnnotatedPdfBytes(
  originalBytes: Uint8Array,
  strokes: AnnotationStroke[],
  notes: StickyNote[],
  onProgress?: (fraction: number) => void,
): Promise<Uint8Array> {
  const pdfDoc = await PDFDocument.load(originalBytes, { ignoreEncryption: true });
  const font = await pdfDoc.embedFont(StandardFonts.HelveticaBold);
  const bodyFont = await pdfDoc.embedFont(StandardFonts.Helvetica);
  const pages = pdfDoc.getPages();

  const strokesByPage = new Map<number, AnnotationStroke[]>();
  for (const s of strokes) {
    const arr = strokesByPage.get(s.pageIndex) || [];
    arr.push(s);
    strokesByPage.set(s.pageIndex, arr);
  }
  const notesByPage = new Map<number, StickyNote[]>();
  for (const n of notes) {
    const arr = notesByPage.get(n.pageIndex) || [];
    arr.push(n);
    notesByPage.set(n.pageIndex, arr);
  }

  for (let i = 0; i < pages.length; i++) {
    const page = pages[i];
    const { width, height } = page.getSize();
    const toPdfY = (normY: number) => height - normY * height;

    for (const s of strokesByPage.get(i) || []) {
      if (!s.points.length) continue;
      const c = argbToRgbNormalized(s.colorArgb);
      const color = rgb(c.r, c.g, c.b);

      if (s.tool === 'RECTANGLE_BOX' && s.points.length >= 2) {
        const x1 = Math.min(s.points[0].x, s.points[1].x) * width;
        const x2 = Math.max(s.points[0].x, s.points[1].x) * width;
        const yTop = toPdfY(Math.min(s.points[0].y, s.points[1].y));
        const yBottom = toPdfY(Math.max(s.points[0].y, s.points[1].y));
        page.drawRectangle({
          x: x1,
          y: yBottom,
          width: Math.max(2, x2 - x1),
          height: Math.max(2, yTop - yBottom),
          color,
          opacity: Math.max(0.1, Math.min(0.32, s.alpha * 0.4)),
          borderColor: color,
          borderWidth: Math.max(1.5, s.widthNormalized * width),
          borderOpacity: 0.92,
        });
        continue;
      }

      const isHighlighter = s.tool === 'HIGHLIGHTER_FREE' || s.tool === 'HIGHLIGHTER_STRAIGHT';
      const thickness = Math.max(1.5, s.widthNormalized * width);
      const opacity = isHighlighter ? Math.max(0.2, Math.min(0.5, s.alpha * 0.78)) : 0.96;

      if (s.points.length === 1) {
        const pt = s.points[0];
        page.drawCircle({
          x: pt.x * width,
          y: toPdfY(pt.y),
          size: thickness * 0.5,
          color,
          opacity,
        });
      } else {
        for (let k = 0; k < s.points.length - 1; k++) {
          const p0 = s.points[k];
          const p1 = s.points[k + 1];
          page.drawLine({
            start: { x: p0.x * width, y: toPdfY(p0.y) },
            end: { x: p1.x * width, y: toPdfY(p1.y) },
            thickness,
            color,
            opacity,
          });
        }
      }
    }

    const pageNotes = notesByPage.get(i) || [];
    let pinNum = 0;
    pageNotes.forEach((note) => {
      const c = argbToRgbNormalized(note.colorArgb);
      const cx = note.normX * width;
      const cy = toPdfY(note.normY);

      if (note.kind === 'TEXT') {
        const lines = note.content
          .split(/\r?\n/)
          .map((l) => sanitizeWinAnsi(l.trim()))
          .filter(Boolean)
          .slice(0, 8);
        if (lines.length === 0) return;
        const fontSize = 10.5;
        const lineH = 13.5;
        const maxLineW = Math.max(...lines.map((l) => bodyFont.widthOfTextAtSize(l, fontSize)));
        const boxW = Math.min(width - 16, maxLineW + 14);
        const boxH = lines.length * lineH + 10;
        const boxX = Math.max(8, Math.min(width - boxW - 8, cx));
        const boxY = Math.max(8, Math.min(height - boxH - 8, cy - boxH));
        page.drawRectangle({
          x: boxX,
          y: boxY,
          width: boxW,
          height: boxH,
          color: rgb(1, 1, 1),
          opacity: 0.88,
          borderColor: rgb(c.r, c.g, c.b),
          borderWidth: 0.9,
        });
        lines.forEach((line, lineIdx) => {
          page.drawText(line, {
            x: boxX + 7,
            y: boxY + boxH - 14 - lineIdx * lineH,
            size: fontSize,
            font: bodyFont,
            color: rgb(0.1, 0.12, 0.18),
          });
        });
        return;
      }

      pinNum += 1;
      const radius = Math.max(8, Math.min(13, width * 0.016));

      page.drawCircle({
        x: cx,
        y: cy,
        size: radius,
        color: rgb(c.r, c.g, c.b),
        borderColor: rgb(1, 1, 1),
        borderWidth: 1.5,
      });
      page.drawText(`${pinNum}`, {
        x: cx - 3.5,
        y: cy - 3.5,
        size: 9,
        font,
        color: rgb(0.12, 0.14, 0.18),
      });

      const safeText = sanitizeWinAnsi(note.content.replace(/\s+/g, ' ').trim().slice(0, 72));
      if (safeText) {
        const textW = bodyFont.widthOfTextAtSize(safeText, 8.5);
        const boxW = textW + 12;
        const boxH = 16;
        const boxX = Math.max(8, Math.min(width - boxW - 8, cx + radius + 4));
        const boxY = Math.max(8, Math.min(height - boxH - 8, cy - boxH / 2));
        page.drawRectangle({
          x: boxX,
          y: boxY,
          width: boxW,
          height: boxH,
          color: rgb(1, 0.99, 0.9),
          borderColor: rgb(0.6, 0.52, 0.2),
          borderWidth: 0.7,
          opacity: 0.94,
        });
        page.drawText(safeText, {
          x: boxX + 6,
          y: boxY + 5,
          size: 8.5,
          font: bodyFont,
          color: rgb(0.14, 0.16, 0.2),
        });
      }
    });

    onProgress?.((i + 1) / Math.max(1, pages.length));
  }

  return pdfDoc.save();
}

export async function mergePdfFiles(sources: Uint8Array[]): Promise<Uint8Array> {
  const merged = await PDFDocument.create();
  for (const bytes of sources) {
    const src = await PDFDocument.load(bytes, { ignoreEncryption: true });
    const copied = await merged.copyPages(src, src.getPageIndices());
    copied.forEach((p) => merged.addPage(p));
  }
  return merged.save();
}

export async function extractPdfPages(
  sourceBytes: Uint8Array,
  pageIndicesZeroBased: number[],
): Promise<Uint8Array> {
  const src = await PDFDocument.load(sourceBytes, { ignoreEncryption: true });
  const total = src.getPageCount();
  const valid = pageIndicesZeroBased.filter((i) => i >= 0 && i < total);
  if (valid.length === 0) throw new Error('No hay páginas válidas seleccionadas para extraer.');
  const out = await PDFDocument.create();
  const copied = await out.copyPages(src, valid);
  copied.forEach((p) => out.addPage(p));
  return out.save();
}

export async function rotatePdfPages(
  sourceBytes: Uint8Array,
  pageIndicesZeroBased: number[],
  deltaDegrees: 90 | 180 | 270,
): Promise<Uint8Array> {
  const doc = await PDFDocument.load(sourceBytes, { ignoreEncryption: true });
  const pages = doc.getPages();
  const targets =
    pageIndicesZeroBased.length > 0 ? pageIndicesZeroBased : pages.map((_, idx) => idx);
  for (const idx of targets) {
    const page = pages[idx];
    if (!page) continue;
    const currentAngle = page.getRotation().angle;
    page.setRotation(degrees((currentAngle + deltaDegrees) % 360));
  }
  return doc.save();
}

export async function imagesToPdf(
  images: Array<{ name: string; bytes: Uint8Array }>,
): Promise<Uint8Array> {
  const doc = await PDFDocument.create();
  for (const img of images) {
    const lower = img.name.toLowerCase();
    const embedded = lower.endsWith('.png')
      ? await doc.embedPng(img.bytes)
      : await doc.embedJpg(img.bytes);
    const { width, height } = embedded.scale(1);
    const maxW = 595;
    const maxH = 842;
    const scale = Math.min(maxW / width, maxH / height, 1);
    const pageW = Math.max(300, width * scale);
    const pageH = Math.max(300, height * scale);
    const page = doc.addPage([pageW, pageH]);
    page.drawImage(embedded, {
      x: 0,
      y: 0,
      width: pageW,
      height: pageH,
    });
  }
  return doc.save();
}

export async function generateWelcomeGuidePdfBytes(): Promise<Uint8Array> {
  const doc = await PDFDocument.create();
  const bold = await doc.embedFont(StandardFonts.HelveticaBold);
  const regular = await doc.embedFont(StandardFonts.Helvetica);

  const addWrappedSection = (
    page: ReturnType<PDFDocument['addPage']>,
    startY: number,
    heading: string,
    bullets: string[],
  ) => {
    let y = startY;
    page.drawText(sanitizeWinAnsi(heading), {
      x: 48,
      y,
      size: 14.5,
      font: bold,
      color: rgb(0.12, 0.23, 0.45),
    });
    y -= 22;
    for (const line of bullets) {
      const words = sanitizeWinAnsi(line).split(' ');
      let current = '';
      for (const word of words) {
        const next = current ? `${current} ${word}` : word;
        if (regular.widthOfTextAtSize(next, 11.2) > 495 && current) {
          page.drawText(current, { x: 48, y, size: 11.2, font: regular, color: rgb(0.18, 0.2, 0.25) });
          y -= 16;
          current = word;
        } else {
          current = next;
        }
      }
      if (current) {
        page.drawText(current, { x: 48, y, size: 11.2, font: regular, color: rgb(0.18, 0.2, 0.25) });
        y -= 20;
      }
    }
    return y;
  };

  // Page 1
  const p1 = doc.addPage([595, 842]);
  p1.drawRectangle({ x: 36, y: 696, width: 523, height: 110, color: rgb(0.09, 0.13, 0.23) });
  p1.drawText('LumenPDF Desktop 2.3', {
    x: 56,
    y: 762,
    size: 24,
    font: bold,
    color: rgb(0.96, 0.73, 0.29),
  });
  p1.drawText('Tu estudio completo de lectura, marcado y herramientas PDF en Windows', {
    x: 56,
    y: 734,
    size: 12,
    font: regular,
    color: rgb(0.9, 0.93, 0.98),
  });
  p1.drawText('100% compatible con LumenPDF Android (celulares y tablets) via Google Drive', {
    x: 56,
    y: 714,
    size: 10.5,
    font: regular,
    color: rgb(0.68, 0.76, 0.9),
  });

  let y = 660;
  y = addWrappedSection(p1, y, '1. Lectura comoda, brillo y cuidado visual en PC', [
    '- Usa el boton de Brillo/Confort en la barra superior para activar perfiles rapidos (Dia, Calida, Noche, Estudio), regular brillo/atenuador, filtro calido anti luz azul, modo Ultra Tenue y recorte automatico de margenes.',
    '- Abre varios PDFs en pestanas (Ctrl+Tab), ajusta al ancho (W), rota vistas 90 grados (Shift+R) y activa Vista Dividida (Split-View) para leer dos documentos lado a lado.',
    '- Activa el temporizador Pomodoro directamente desde el icono de reloj en la barra superior.',
  ]);
  y = addWrappedSection(p1, y - 6, '2. Resaltado inteligente + herramientas de anotacion', [
    '- En modo Seleccionar texto, marca cualquier frase con el mouse para copiarla o resaltarla al instante en 7 colores.',
    '- Cambia en 1 clic a Resaltador libre (H), Linea recta (S), Subrayado recto (U), Recuadro para graficos (R), Lapiz (P), Borrador (E) o Nota adhesiva (N).',
    '- Exporta tu PDF con todas las marcas en vectores nitidos o imprimilo directo con Ctrl+P.',
  ]);
  addWrappedSection(p1, y - 6, '3. Caja de Herramientas PDF y Sincronizacion con Android', [
    '- Desde la Biblioteca abri Herramientas PDF para unir varios PDFs, extraer rangos de paginas (ej. 1-5, 8, 12), rotar paginas o convertir imagenes PNG/JPG a PDF.',
    '- Usa Google Drive o Respaldo (.json) para sincronizar resaltados, notas, marcadores y rachas entre Windows y tu celular o tablet Android.',
  ]);
  p1.drawText('LumenPDF Desktop 2.3  |  Pagina 1 de 2', {
    x: 205,
    y: 24,
    size: 9.5,
    font: regular,
    color: rgb(0.5, 0.54, 0.62),
  });

  // Page 2: Practice text & shortcuts
  const p2 = doc.addPage([595, 842]);
  let y2 = 776;
  y2 = addWrappedSection(p2, y2, 'Pagina de practica: proba seleccionar texto, resaltar y recuadrar', [
    'Podes seleccionar cualquiera de estas lineas con el mouse para resaltarlas en un clic o probar los atajos de teclado 1 al 7 para cambiar de color al instante:',
  ]);
  p2.drawRectangle({ x: 44, y: 556, width: 507, height: 150, color: rgb(0.96, 0.97, 0.99) });
  const lines = [
    'Amarillo (tecla 1): ideas principales y definiciones clave para repasar rapido.',
    'Verde (tecla 2): ejemplos practicos, ejercicios resueltos y pasos completados.',
    'Celeste (tecla 3): fechas, referencias, autores y conceptos tecnicos.',
    'Rosa / Rojo (teclas 4 y 7): dudas importantes, alertas o temas de examen.',
    'Recuadro (tecla R): arrastra en diagonal sobre este bloque para encerrar formulas.',
  ];
  let ly = 678;
  for (const l of lines) {
    p2.drawText(l, { x: 60, y: ly, size: 11.5, font: regular, color: rgb(0.15, 0.17, 0.22) });
    ly -= 25;
  }

  addWrappedSection(p2, 514, 'Atajos de teclado esenciales', [
    '- Ctrl+O: Importar PDFs   |   Ctrl+F: Buscar con resaltado   |   Ctrl+P: Imprimir PDF',
    '- Ctrl+Tab: Cambiar pestana   |   W: Ajustar al ancho   |   Shift+R: Rotar vista 90 grados',
    '- Ctrl + Rueda del mouse (o Ctrl++ / Ctrl+- / Ctrl+0): Zoom fluido   |   Ctrl+Z / Y: Deshacer / Rehacer',
    '- V: Seleccionar texto   |   H: Resaltador   |   S: Linea recta   |   U: Subrayar   |   R: Recuadro',
    '- P: Lapiz   |   E: Borrador   |   N: Nota adhesiva   |   B: Marcador   |   F11: Pantalla completa',
  ]);
  p2.drawText('LumenPDF Desktop 2.3  |  Pagina 2 de 2', {
    x: 205,
    y: 24,
    size: 9.5,
    font: regular,
    color: rgb(0.5, 0.54, 0.62),
  });

  return doc.save();
}

function sanitizeWinAnsi(text: string): string {
  // Replace non-WinAnsi characters safely so StandardFonts never throws
  return text.replace(/[^\x20-\x7E\xA0-\xFF]/g, ' ');
}
