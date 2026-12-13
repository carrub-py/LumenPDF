import {
  AnnotationStroke,
  isMarkdownDocument,
  LumenBackupPayload,
  LumenDatabaseState,
  NormalizedPoint,
  PdfBookmark,
  ReadingStatsSummary,
  StickyNote,
} from '../types/lumen';

export function argbToHex(argb: number): string {
  const unsigned = argb >>> 0;
  const rgb = unsigned & 0x00ffffff;
  return '#' + rgb.toString(16).padStart(6, '0').toUpperCase();
}

export function argbToRgba(argb: number, alphaOverride?: number): string {
  const unsigned = argb >>> 0;
  const r = (unsigned >> 16) & 0xff;
  const g = (unsigned >> 8) & 0xff;
  const b = unsigned & 0xff;
  const a = alphaOverride !== undefined ? alphaOverride : ((unsigned >> 24) & 0xff) / 255;
  return `rgba(${r}, ${g}, ${b}, ${a.toFixed(3)})`;
}

export function hexToArgb(hex: string): number {
  const clean = hex.replace('#', '').trim();
  const rgb = parseInt(clean.slice(0, 6), 16) & 0x00ffffff;
  return (0xff000000 | rgb) | 0;
}

export function argbToRgbNormalized(argb: number): { r: number; g: number; b: number } {
  const unsigned = argb >>> 0;
  return {
    r: ((unsigned >> 16) & 0xff) / 255,
    g: ((unsigned >> 8) & 0xff) / 255,
    b: (unsigned & 0xff) / 255,
  };
}

export type PageRotationDegrees = 0 | 90 | 180 | 270;

export function normalizeRotation(deg: number): PageRotationDegrees {
  const mod = ((deg % 360) + 360) % 360;
  if (mod === 90 || mod === 180 || mod === 270) return mod;
  return 0;
}

/** Maps a canonical 0° PDF normalized point into clockwise-rotated view coordinates. */
export function rotatePointPageToView(
  pt: NormalizedPoint,
  rotation: PageRotationDegrees,
): NormalizedPoint {
  switch (rotation) {
    case 90:
      return { x: 1 - pt.y, y: pt.x };
    case 180:
      return { x: 1 - pt.x, y: 1 - pt.y };
    case 270:
      return { x: pt.y, y: 1 - pt.x };
    default:
      return pt;
  }
}

/** Inverse-maps a clockwise-rotated view point back into canonical 0° PDF coordinates. */
export function rotatePointViewToPage(
  pt: NormalizedPoint,
  rotation: PageRotationDegrees,
): NormalizedPoint {
  switch (rotation) {
    case 90:
      return { x: pt.y, y: 1 - pt.x };
    case 180:
      return { x: 1 - pt.x, y: 1 - pt.y };
    case 270:
      return { x: 1 - pt.y, y: pt.x };
    default:
      return pt;
  }
}

/** Computes a clean Fit-to-Width zoom factor for the current viewport and reading mode. */
export function computeFitToWidthZoom(
  viewportWidthPx: number,
  baseWidthPx: number,
  isDoublePage: boolean,
): number {
  if (viewportWidthPx <= 0 || baseWidthPx <= 0) return 1.0;
  const usable = Math.max(280, viewportWidthPx - (isDoublePage ? 84 : 68));
  const perPage = isDoublePage ? usable / 2 : usable;
  const raw = perPage / baseWidthPx;
  return Math.max(0.45, Math.min(3.0, Number(raw.toFixed(2))));
}

/** Finds all case-insensitive non-overlapping [start, end) match offsets for search highlighting. */
export function findSearchMatchRanges(
  text: string,
  query: string,
): Array<{ start: number; end: number }> {
  const needle = query.trim().toLowerCase();
  if (!text || needle.length < 2) return [];
  const lower = text.toLowerCase();
  const out: Array<{ start: number; end: number }> = [];
  let cursor = 0;
  while (cursor < lower.length) {
    const idx = lower.indexOf(needle, cursor);
    if (idx < 0) break;
    out.push({ start: idx, end: idx + needle.length });
    cursor = idx + needle.length;
  }
  return out;
}

export function snapStraightLine(start: NormalizedPoint, end: NormalizedPoint): NormalizedPoint[] {
  const dx = Math.abs(end.x - start.x);
  const dy = Math.abs(end.y - start.y);
  const clamp = (v: number) => Math.max(0, Math.min(1, v));
  const snappedEnd: NormalizedPoint =
    dx >= dy ? { x: clamp(end.x), y: clamp(start.y) } : { x: clamp(start.x), y: clamp(end.y) };
  return [{ x: clamp(start.x), y: clamp(start.y) }, snappedEnd];
}

export function normalizeRectPoints(start: NormalizedPoint, end: NormalizedPoint): NormalizedPoint[] {
  const clamp = (v: number) => Math.max(0, Math.min(1, v));
  const left = clamp(Math.min(start.x, end.x));
  const top = clamp(Math.min(start.y, end.y));
  const right = clamp(Math.max(start.x, end.x));
  const bottom = clamp(Math.max(start.y, end.y));
  return [
    { x: left, y: top },
    { x: right, y: bottom },
  ];
}

export function simplifyPoints(
  points: NormalizedPoint[],
  minDistanceNormalized = 0.0022,
): NormalizedPoint[] {
  if (points.length <= 2) return points;
  const minDistSq = minDistanceNormalized * minDistanceNormalized;
  const out: NormalizedPoint[] = [points[0]];
  let last = points[0];
  for (let i = 1; i < points.length - 1; i++) {
    const curr = points[i];
    const dx = curr.x - last.x;
    const dy = curr.y - last.y;
    if (dx * dx + dy * dy >= minDistSq) {
      out.push(curr);
      last = curr;
    }
  }
  out.push(points[points.length - 1]);
  return out;
}

export function distancePointToSegment(
  px: number,
  py: number,
  x1: number,
  y1: number,
  x2: number,
  y2: number,
): number {
  const vx = x2 - x1;
  const vy = y2 - y1;
  const lenSq = vx * vx + vy * vy;
  if (lenSq <= 1e-10) {
    return Math.hypot(px - x1, py - y1);
  }
  const t = Math.max(0, Math.min(1, ((px - x1) * vx + (py - y1) * vy) / lenSq));
  return Math.hypot(px - (x1 + t * vx), py - (y1 + t * vy));
}

export function isPointNearStroke(
  x: number,
  y: number,
  stroke: AnnotationStroke,
  eraserRadiusNorm = 0.018,
): boolean {
  const pts = stroke.points;
  if (!pts.length) return false;
  const threshold = eraserRadiusNorm + stroke.widthNormalized * 0.5;

  if (stroke.tool === 'RECTANGLE_BOX' && pts.length >= 2) {
    const left = Math.min(pts[0].x, pts[1].x);
    const top = Math.min(pts[0].y, pts[1].y);
    const right = Math.max(pts[0].x, pts[1].x);
    const bottom = Math.max(pts[0].y, pts[1].y);
    const nearEdge =
      distancePointToSegment(x, y, left, top, right, top) <= threshold ||
      distancePointToSegment(x, y, right, top, right, bottom) <= threshold ||
      distancePointToSegment(x, y, right, bottom, left, bottom) <= threshold ||
      distancePointToSegment(x, y, left, bottom, left, top) <= threshold;
    const insideSmallBox =
      x >= left && x <= right && y >= top && y <= bottom && right - left < 0.14 && bottom - top < 0.14;
    return nearEdge || insideSmallBox;
  }

  if (pts.length === 1) {
    return Math.hypot(x - pts[0].x, y - pts[0].y) <= threshold;
  }
  for (let i = 0; i < pts.length - 1; i++) {
    if (distancePointToSegment(x, y, pts[i].x, pts[i].y, pts[i + 1].x, pts[i + 1].y) <= threshold) {
      return true;
    }
  }
  return false;
}

/**
 * Parses human page range specs like "1-3, 5, 8-10" into sorted 0-based page indices.
 */
export function parsePageRange(spec: string, totalPages: number): number[] {
  if (totalPages <= 0 || !spec.trim()) return [];
  const selected = new Set<number>();
  const parts = spec.split(/[,;]+/);
  for (const raw of parts) {
    const token = raw.trim();
    if (!token) continue;
    if (token.includes('-')) {
      const [aStr, bStr] = token.split('-').map((s) => s.trim());
      const a = Number.parseInt(aStr, 10);
      const b = Number.parseInt(bStr, 10);
      if (Number.isFinite(a) && Number.isFinite(b)) {
        const start = Math.max(1, Math.min(a, b));
        const end = Math.min(totalPages, Math.max(a, b));
        for (let p = start; p <= end; p++) selected.add(p - 1);
      }
    } else {
      const p = Number.parseInt(token, 10);
      if (Number.isFinite(p) && p >= 1 && p <= totalPages) {
        selected.add(p - 1);
      }
    }
  }
  return Array.from(selected).sort((a, b) => a - b);
}

export function formatFileSize(bytes: number): string {
  if (!bytes || bytes <= 0) return '';
  const kb = bytes / 1024;
  if (kb < 1024) return `${Math.max(1, Math.round(kb))} KB`;
  const mb = kb / 1024;
  return mb < 10 ? `${mb.toFixed(1)} MB` : `${Math.round(mb)} MB`;
}

export function formatReadingDuration(totalSeconds: number): string {
  const sec = Math.max(0, Math.floor(totalSeconds));
  if (sec < 60) return sec === 0 ? '0 min' : `${sec} s`;
  const totalMin = Math.floor(sec / 60);
  if (totalMin < 60) return `${totalMin} min`;
  const hours = Math.floor(totalMin / 60);
  const rem = totalMin % 60;
  return rem === 0 ? `${hours} h` : `${hours} h ${rem} m`;
}

export function todayDayKey(now = new Date()): string {
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function computeStreakDays(activeDayKeys: Set<string>, todayKey = todayDayKey()): number {
  if (activeDayKeys.size === 0) return 0;
  const parseDate = (key: string) => {
    const [y, m, d] = key.split('-').map(Number);
    return new Date(y, (m || 1) - 1, d || 1);
  };
  const cursor = parseDate(todayKey);
  if (!activeDayKeys.has(todayKey)) {
    cursor.setDate(cursor.getDate() - 1);
  }
  let streak = 0;
  while (activeDayKeys.has(todayDayKey(cursor))) {
    streak++;
    cursor.setDate(cursor.getDate() - 1);
  }
  return streak;
}

export function computeReadingStats(state: LumenDatabaseState, todayKey = todayDayKey()): ReadingStatsSummary {
  const todaySeconds = state.readingDays[todayKey] || 0;
  const totalSeconds = Object.values(state.readingDays).reduce((acc, v) => acc + (v || 0), 0);
  const activeDays = new Set(
    Object.entries(state.readingDays)
      .filter(([, sec]) => sec >= 30)
      .map(([day]) => day),
  );
  return {
    todaySeconds,
    totalSeconds,
    streakDays: computeStreakDays(activeDays, todayKey),
    totalDocuments: state.documents.length,
    totalAnnotations: state.strokes.length + state.notes.length,
  };
}

export function compareSemver(a: string, b: string): number {
  const parse = (v: string) =>
    v
      .trim()
      .replace(/^v/i, '')
      .split('-')[0]
      .split('.')
      .map((n) => Number.parseInt(n, 10) || 0);
  const pa = parse(a);
  const pb = parse(b);
  const len = Math.max(pa.length, pb.length, 3);
  for (let i = 0; i < len; i++) {
    const diff = (pa[i] || 0) - (pb[i] || 0);
    if (diff !== 0) return diff;
  }
  return 0;
}

function escapeCsvCell(text: string): string {
  const cleaned = text.replace(/\r\n/g, '\n').trim();
  if (/[",\n]/.test(cleaned)) {
    return `"${cleaned.replace(/"/g, '""')}"`;
  }
  return cleaned;
}

/**
 * Generates an Anki-ready UTF-8 CSV (Front, Back, Tags) from sticky notes & bookmarks.
 * If a note starts with a quoted passage ("...") followed by a comment, the quote becomes Front and comment Back.
 */
export function buildAnkiFlashcardsCsv(
  documentTitle: string,
  bookmarks: PdfBookmark[],
  notes: StickyNote[],
): string {
  const tagBase = documentTitle
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[^a-zA-Z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 32) || 'LumenPDF';

  const rows: string[] = ['Front,Back,Tags'];

  const sortedNotes = [...notes].sort((a, b) => a.pageIndex - b.pageIndex || a.createdAt - b.createdAt);
  for (const note of sortedNotes) {
    const raw = note.content.trim();
    if (!raw) continue;
    let front = `${documentTitle} — Pág. ${note.pageIndex + 1}`;
    let back = raw;

    const quoteMatch = raw.match(/^"([\s\S]+?)"\s*\n+([\s\S]+)$/);
    if (quoteMatch) {
      front = quoteMatch[1].trim();
      back = `${quoteMatch[2].trim()} (Pág. ${note.pageIndex + 1})`;
    } else if (raw.includes('::')) {
      const idx = raw.indexOf('::');
      front = raw.slice(0, idx).trim();
      back = raw.slice(idx + 2).trim();
    } else if (raw.includes('\n')) {
      const lines = raw.split('\n').map((l) => l.trim()).filter(Boolean);
      if (lines.length >= 2) {
        front = lines[0];
        back = lines.slice(1).join('\n');
      }
    }
    rows.push(
      `${escapeCsvCell(front)},${escapeCsvCell(back)},${escapeCsvCell(`LumenPDF ${tagBase} pag_${note.pageIndex + 1}`)}`,
    );
  }

  const sortedBms = [...bookmarks].sort((a, b) => a.pageIndex - b.pageIndex);
  for (const bm of sortedBms) {
    const label = bm.label.trim();
    if (!label || /^p[aá]gina\s+\d+$/i.test(label)) continue;
    rows.push(
      `${escapeCsvCell(`${documentTitle}: ${label}`)},${escapeCsvCell(`Revisar página ${bm.pageIndex + 1}`)},${escapeCsvCell(`LumenPDF ${tagBase} marcador`)}`,
    );
  }

  return '\uFEFF' + rows.join('\n');
}

/**
 * Stamps a saved normalized signature template onto a page as standard PEN AnnotationStrokes
 * so signatures sync seamlessly with Android, Drive, Wi-Fi, Undo, Eraser, and vector PDF export.
 */
export function stampSignatureStrokes(
  templateStrokes: NormalizedPoint[][],
  centerX: number,
  centerY: number,
  documentId: string,
  pageIndex: number,
  colorArgb: number,
  boxWidthNorm = 0.24,
  boxHeightNorm = 0.085,
  nowMs = Date.now(),
): AnnotationStroke[] {
  const halfW = boxWidthNorm * 0.5;
  const halfH = boxHeightNorm * 0.5;
  const clamp = (v: number) => Math.max(0.005, Math.min(0.995, v));
  const out: AnnotationStroke[] = [];
  templateStrokes.forEach((rawPts, idx) => {
    if (!rawPts.length) return;
    const mapped = rawPts.map((p) => ({
      x: clamp(centerX - halfW + p.x * boxWidthNorm),
      y: clamp(centerY - halfH + p.y * boxHeightNorm),
    }));
    out.push({
      id: typeof crypto !== 'undefined' && crypto.randomUUID ? crypto.randomUUID() : `sig-${nowMs}-${idx}`,
      documentId,
      pageIndex,
      tool: 'PEN',
      colorArgb,
      widthNormalized: 0.0032,
      alpha: 1,
      points: mapped,
      createdAt: nowMs + idx,
    });
  });
  return out;
}

export function buildStudyNotesSummaryText(
  documentTitle: string,
  bookmarks: PdfBookmark[],
  notes: StickyNote[],
  strokes: AnnotationStroke[],
): string {
  const lines: string[] = [`# Resumen de lectura — ${documentTitle}`, ''];
  if (bookmarks.length > 0) {
    lines.push(`## Marcadores (${bookmarks.length})`);
    [...bookmarks]
      .sort((a, b) => a.pageIndex - b.pageIndex)
      .forEach((bm) => lines.push(`- Página ${bm.pageIndex + 1}: ${bm.label}`));
    lines.push('');
  }
  if (notes.length > 0) {
    lines.push(`## Notas adhesivas (${notes.length})`);
    [...notes]
      .sort((a, b) => a.pageIndex - b.pageIndex || a.createdAt - b.createdAt)
      .forEach((n) => lines.push(`- [Pág. ${n.pageIndex + 1}] ${n.content.trim()}`));
    lines.push('');
  }
  const strokePages = new Map<number, number>();
  strokes.forEach((s) => strokePages.set(s.pageIndex, (strokePages.get(s.pageIndex) || 0) + 1));
  if (strokePages.size > 0) {
    lines.push(`## Páginas marcadas (${strokePages.size})`);
    Array.from(strokePages.entries())
      .sort((a, b) => a[0] - b[0])
      .forEach(([p, count]) => lines.push(`- Página ${p + 1}: ${count} trazos`));
  }
  if (bookmarks.length === 0 && notes.length === 0 && strokePages.size === 0) {
    lines.push('Todavía no hay marcadores, notas ni resaltados guardados en este documento.');
  }
  return lines.join('\n').trim();
}

export function buildRedmiPadCompatibleBackup(
  state: LumenDatabaseState,
  nowMs = Date.now(),
): LumenBackupPayload {
  return {
    version: 2,
    exportedAt: nowMs,
    collections: state.collections.map((c) => ({ ...c })),
    documents: state.documents.map((d) => ({
      id: d.id,
      title: d.title,
      sourceUri: d.sourceUri,
      format: isMarkdownDocument(d) ? 'MARKDOWN' : 'PDF',
      collectionId: d.collectionId,
      currentPage: d.currentPage,
      isFavorite: d.isFavorite,
      totalReadSeconds: d.totalReadSeconds,
    })),
    strokes: state.strokes.map((s) => {
      const pointsXY: number[] = [];
      for (const p of s.points) {
        pointsXY.push(p.x, p.y);
      }
      return {
        id: s.id,
        documentId: s.documentId,
        pageIndex: s.pageIndex,
        tool: s.tool,
        colorArgb: s.colorArgb,
        widthNormalized: s.widthNormalized,
        alpha: s.alpha,
        pointsXY,
        createdAt: s.createdAt,
      };
    }),
    notes: state.notes.map((n) => ({ ...n })),
    bookmarks: state.bookmarks.map((b) => ({ ...b })),
    readingDays: { ...state.readingDays },
    deletedIds: state.deletedIds ? { ...state.deletedIds } : {},
  };
}

export function mergeRedmiPadBackup(
  current: LumenDatabaseState,
  payload: LumenBackupPayload,
): {
  nextState: LumenDatabaseState;
  collectionsRestored: number;
  annotationsRestored: number;
  bookmarksRestored: number;
} {
  const colMap = new Map(current.collections.map((c) => [c.id, c]));
  for (const c of payload.collections || []) {
    colMap.set(c.id, { id: c.id, name: c.name, colorArgb: c.colorArgb, createdAt: c.createdAt });
  }

  const readingDays = { ...current.readingDays };
  for (const [day, sec] of Object.entries(payload.readingDays || {})) {
    readingDays[day] = Math.max(readingDays[day] || 0, sec || 0);
  }

  // Map incoming docId -> existing local docId by id, sourceUri, or case-insensitive title
  const docs = current.documents.map((d) => ({ ...d }));
  const docIdMap = new Map<string, string>();
  for (const bDoc of payload.documents || []) {
    const match =
      docs.find((d) => d.id === bDoc.id) ||
      docs.find((d) => bDoc.sourceUri && d.sourceUri === bDoc.sourceUri) ||
      docs.find((d) => d.title.toLowerCase() === bDoc.title.toLowerCase());
    if (match) {
      docIdMap.set(bDoc.id, match.id);
      if (bDoc.isFavorite) match.isFavorite = true;
      if (bDoc.collectionId && !match.collectionId) match.collectionId = bDoc.collectionId;
      if ((bDoc.currentPage || 0) > match.currentPage && (bDoc.currentPage || 0) < match.pageCount) {
        match.currentPage = bDoc.currentPage || 0;
      }
      match.totalReadSeconds = Math.max(match.totalReadSeconds, bDoc.totalReadSeconds || 0);
    }
  }

  const validTools = new Set([
    'HIGHLIGHTER_FREE',
    'HIGHLIGHTER_STRAIGHT',
    'UNDERLINE_STRAIGHT',
    'RECTANGLE_BOX',
    'PEN',
  ]);
  const strokeMap = new Map(current.strokes.map((s) => [s.id, s]));
  let annotationsRestored = 0;

  for (const s of payload.strokes || []) {
    const targetDocId = docIdMap.get(s.documentId);
    if (!targetDocId) continue;
    const pts: NormalizedPoint[] = [];
    for (let i = 0; i + 1 < s.pointsXY.length; i += 2) {
      pts.push({ x: s.pointsXY[i], y: s.pointsXY[i + 1] });
    }
    const tool = (validTools.has(s.tool) ? s.tool : 'HIGHLIGHTER_FREE') as AnnotationStroke['tool'];
    strokeMap.set(s.id, {
      id: s.id,
      documentId: targetDocId,
      pageIndex: s.pageIndex,
      tool,
      colorArgb: s.colorArgb,
      widthNormalized: s.widthNormalized,
      alpha: s.alpha,
      points: pts,
      createdAt: s.createdAt,
    });
    annotationsRestored++;
  }

  const noteMap = new Map(current.notes.map((n) => [n.id, n]));
  for (const n of payload.notes || []) {
    const targetDocId = docIdMap.get(n.documentId);
    if (!targetDocId) continue;
    noteMap.set(n.id, {
      id: n.id,
      documentId: targetDocId,
      pageIndex: n.pageIndex,
      normX: n.normX,
      normY: n.normY,
      colorArgb: n.colorArgb,
      content: n.content,
      kind: n.kind === 'TEXT' ? 'TEXT' : 'PIN',
      createdAt: n.createdAt,
      updatedAt: n.updatedAt,
    });
    annotationsRestored++;
  }

  const bmMap = new Map(current.bookmarks.map((b) => [`${b.documentId}:${b.pageIndex}`, b]));
  let bookmarksRestored = 0;
  for (const b of payload.bookmarks || []) {
    const targetDocId = docIdMap.get(b.documentId);
    if (!targetDocId) continue;
    bmMap.set(`${targetDocId}:${b.pageIndex}`, {
      id: b.id,
      documentId: targetDocId,
      pageIndex: b.pageIndex,
      label: b.label,
      createdAt: b.createdAt,
    });
    bookmarksRestored++;
  }

  return {
    nextState: {
      ...current,
      collections: Array.from(colMap.values()),
      documents: docs,
      strokes: Array.from(strokeMap.values()),
      notes: Array.from(noteMap.values()),
      bookmarks: Array.from(bmMap.values()),
      readingDays,
    },
    collectionsRestored: (payload.collections || []).length,
    annotationsRestored,
    bookmarksRestored,
  };
}
