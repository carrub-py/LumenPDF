import * as pdfjsLib from 'pdfjs-dist';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import type { SearchResultItem, TocItem } from '../types/lumen';

// Resolve worker cleanly for both Vite dev and packaged Electron file:// builds
pdfjsLib.GlobalWorkerOptions.workerSrc = new URL(
  'pdfjs-dist/build/pdf.worker.min.mjs',
  import.meta.url,
).toString();

export async function loadPdfDocument(
  bytes: Uint8Array,
  password?: string,
): Promise<PDFDocumentProxy> {
  // Clone bytes so PDF.js worker transfer doesn't detach caller's buffer
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  const task = pdfjsLib.getDocument({
    data: copy,
    password: password || undefined,
    useSystemFonts: true,
    isEvalSupported: false,
  });
  return task.promise;
}

export function isPdfPasswordError(err: unknown): boolean {
  if (!err || typeof err !== 'object') return false;
  const e = err as { name?: string; code?: number; message?: string };
  return (
    e.name === 'PasswordException' ||
    (typeof e.message === 'string' && /password/i.test(e.message))
  );
}

export async function generateCoverThumbnail(doc: PDFDocumentProxy): Promise<string | null> {
  if (doc.numPages <= 0) return null;
  try {
    const page = await doc.getPage(1);
    const baseVp = page.getViewport({ scale: 1 });
    const targetW = 320;
    const scale = targetW / Math.max(1, baseVp.width);
    const viewport = page.getViewport({ scale });
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(viewport.width));
    canvas.height = Math.max(1, Math.round(viewport.height));
    const ctx = canvas.getContext('2d');
    if (!ctx) return null;
    ctx.fillStyle = '#FFFFFF';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    await page.render({ canvasContext: ctx, viewport }).promise;
    return canvas.toDataURL('image/jpeg', 0.84);
  } catch {
    return null;
  }
}

export async function renderPageThumbnail(
  doc: PDFDocumentProxy,
  pageIndex: number,
  targetWidth = 170,
): Promise<string | null> {
  if (pageIndex < 0 || pageIndex >= doc.numPages) return null;
  try {
    const page = await doc.getPage(pageIndex + 1);
    const baseVp = page.getViewport({ scale: 1 });
    const scale = targetWidth / Math.max(1, baseVp.width);
    const viewport = page.getViewport({ scale });
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(viewport.width));
    canvas.height = Math.max(1, Math.round(viewport.height));
    const ctx = canvas.getContext('2d');
    if (!ctx) return null;
    ctx.fillStyle = '#FFFFFF';
    ctx.fillRect(0, 0, canvas.width, canvas.height);
    await page.render({ canvasContext: ctx, viewport }).promise;
    return canvas.toDataURL('image/jpeg', 0.78);
  } catch {
    return null;
  }
}

export async function extractTableOfContents(doc: PDFDocumentProxy): Promise<TocItem[]> {
  try {
    const outline = await doc.getOutline();
    if (!outline || outline.length === 0) return [];
    const items: TocItem[] = [];

    const walk = async (nodes: typeof outline, depth: number) => {
      for (const node of nodes) {
        if (items.length >= 450) return;
        const title = (node.title || '').trim();
        let pageIndex = -1;
        if (node.dest) {
          try {
            const dest =
              typeof node.dest === 'string' ? await doc.getDestination(node.dest) : node.dest;
            if (Array.isArray(dest) && dest[0]) {
              pageIndex = await doc.getPageIndex(dest[0]);
            }
          } catch {
            pageIndex = -1;
          }
        }
        if (title && pageIndex >= 0) {
          items.push({ title, pageIndex, depth: Math.min(3, depth) });
        }
        if (node.items && node.items.length > 0 && depth < 3) {
          await walk(node.items, depth + 1);
        }
      }
    };

    await walk(outline, 0);
    return items;
  } catch {
    return [];
  }
}

export async function extractPageText(doc: PDFDocumentProxy, pageIndex: number): Promise<string> {
  if (pageIndex < 0 || pageIndex >= doc.numPages) return '';
  try {
    const page = await doc.getPage(pageIndex + 1);
    const content = await page.getTextContent();
    const parts: string[] = [];
    for (const item of content.items) {
      if ('str' in item && item.str) {
        parts.push(item.str);
        if ('hasEOL' in item && item.hasEOL) parts.push('\n');
      }
    }
    return parts.join(' ').replace(/ {2,}/g, ' ').trim();
  } catch {
    return '';
  }
}

export async function searchPdfText(
  doc: PDFDocumentProxy,
  query: string,
  onProgress: (fraction: number) => void,
  signal?: AbortSignal,
): Promise<SearchResultItem[]> {
  const needle = query.trim();
  if (needle.length < 2) return [];
  const lowerNeedle = needle.toLowerCase();
  const results: SearchResultItem[] = [];
  const total = doc.numPages;

  for (let p = 0; p < total; p++) {
    if (signal?.aborted) return [];
    const text = (await extractPageText(doc, p)).replace(/\s+/g, ' ');
    const lowerText = text.toLowerCase();
    const firstIdx = lowerText.indexOf(lowerNeedle);
    if (firstIdx >= 0) {
      let count = 0;
      let cursor = 0;
      while (true) {
        const hit = lowerText.indexOf(lowerNeedle, cursor);
        if (hit < 0) break;
        count++;
        cursor = hit + lowerNeedle.length;
      }
      const start = Math.max(0, firstIdx - 48);
      const end = Math.min(text.length, firstIdx + needle.length + 78);
      const snippet = `${start > 0 ? '…' : ''}${text.slice(start, end).trim()}${end < text.length ? '…' : ''}`;
      results.push({ pageIndex: p, snippet, matchCount: count });
    }
    if (p % 3 === 0 || p === total - 1) {
      onProgress((p + 1) / Math.max(1, total));
    }
  }
  return results;
}

export async function detectDocumentCropScale(doc: PDFDocumentProxy): Promise<number> {
  if (doc.numPages <= 0) return 1.14;
  const samplePages = Array.from(
    new Set([0, Math.floor(doc.numPages / 3), Math.floor(doc.numPages / 2)]),
  ).filter((p) => p >= 0 && p < doc.numPages);

  let minSideMargin = 0.22;
  let measured = false;

  for (const p of samplePages) {
    try {
      const page = await doc.getPage(p + 1);
      const baseVp = page.getViewport({ scale: 1 });
      const scale = 200 / Math.max(1, baseVp.width);
      const viewport = page.getViewport({ scale });
      const canvas = document.createElement('canvas');
      canvas.width = Math.max(40, Math.round(viewport.width));
      canvas.height = Math.max(40, Math.round(viewport.height));
      const ctx = canvas.getContext('2d', { willReadFrequently: true });
      if (!ctx) continue;
      ctx.fillStyle = '#FFFFFF';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      await page.render({ canvasContext: ctx, viewport }).promise;

      const { data, width, height } = ctx.getImageData(0, 0, canvas.width, canvas.height);
      let minX = width;
      let maxX = 0;
      let foundInk = false;
      for (let y = 0; y < height; y += 3) {
        for (let x = 0; x < width; x += 2) {
          const i = (y * width + x) * 4;
          if (data[i] < 242 || data[i + 1] < 242 || data[i + 2] < 242) {
            foundInk = true;
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
          }
        }
      }
      if (foundInk && maxX > minX) {
        measured = true;
        const left = Math.max(0, minX / width - 0.022);
        const right = Math.max(0, 1 - maxX / width - 0.022);
        minSideMargin = Math.min(minSideMargin, left, right);
      }
    } catch {
      // Ignore individual page measurement error
    }
  }

  if (!measured || minSideMargin < 0.03) return 1.14;
  const visibleW = Math.max(0.64, Math.min(1, 1 - minSideMargin * 2));
  return Math.max(1.08, Math.min(1.42, 1 / visibleW));
}

export { pdfjsLib };
