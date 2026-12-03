import { describe, expect, it } from 'vitest';
import { PDFDocument } from 'pdf-lib';
import {
  argbToHex,
  buildAnkiFlashcardsCsv,
  buildRedmiPadCompatibleBackup,
  buildStudyNotesSummaryText,
  compareSemver,
  computeFitToWidthZoom,
  computeStreakDays,
  findSearchMatchRanges,
  formatReadingDuration,
  hexToArgb,
  isPointNearStroke,
  mergeRedmiPadBackup,
  normalizeRectPoints,
  PageRotationDegrees,
  parsePageRange,
  rotatePointPageToView,
  rotatePointViewToPage,
  simplifyPoints,
  snapStraightLine,
  stampSignatureStrokes,
} from '../src/utils/geometry';
import {
  exportAnnotatedPdfBytes,
  extractPdfPages,
  generateWelcomeGuidePdfBytes,
  mergePdfFiles,
  rotatePdfPages,
} from '../src/pdf/pdfExportAndTools';
import { mergeBidirectionalSync } from '../src/utils/syncEngine';
import { splitIntoSpeechChunks } from '../src/pdf/ttsEngine';
import {
  AnnotationStroke,
  EMPTY_DB_STATE,
  LUMEN_MARKER_COLORS,
  LumenDatabaseState,
} from '../src/types/lumen';

describe('LumenPDF Desktop geometry, sync, and PDF toolbox', () => {
  it('converts Android signed ARGB colors accurately to Hex and back', () => {
    for (const c of LUMEN_MARKER_COLORS) {
      expect(argbToHex(c.argb)).toBe(c.hex);
      expect(hexToArgb(c.hex)).toBe(c.argb);
    }
  });

  it('snaps straight highlights and normalizes rectangle boxes with edge hit-testing', () => {
    const h = snapStraightLine({ x: 0.1, y: 0.4 }, { x: 0.8, y: 0.44 });
    expect(h[1].y).toBeCloseTo(0.4, 5);
    expect(h[1].x).toBeCloseTo(0.8, 5);

    const rect = normalizeRectPoints({ x: 0.75, y: 0.65 }, { x: 0.25, y: 0.2 });
    expect(rect[0]).toEqual({ x: 0.25, y: 0.2 });
    expect(rect[1]).toEqual({ x: 0.75, y: 0.65 });

    const boxStroke: AnnotationStroke = {
      id: 'b1',
      documentId: 'd1',
      pageIndex: 0,
      tool: 'RECTANGLE_BOX',
      colorArgb: LUMEN_MARKER_COLORS[2].argb,
      widthNormalized: 0.005,
      alpha: 0.44,
      points: rect,
      createdAt: 1,
    };
    expect(isPointNearStroke(0.5, 0.2, boxStroke)).toBe(true);
    expect(isPointNearStroke(0.5, 0.45, boxStroke)).toBe(false);
  });

  it('simplifies noisy freehand strokes while keeping endpoints', () => {
    const pts = [
      { x: 0.1, y: 0.1 },
      { x: 0.1005, y: 0.1005 },
      { x: 0.2, y: 0.2 },
      { x: 0.3, y: 0.3 },
    ];
    const simplified = simplifyPoints(pts, 0.01);
    expect(simplified.length).toBe(3);
    expect(simplified[0]).toEqual(pts[0]);
    expect(simplified[simplified.length - 1]).toEqual(pts[pts.length - 1]);
  });

  it('parses human page range specifications cleanly', () => {
    expect(parsePageRange('1-3, 5, 8-10', 12)).toEqual([0, 1, 2, 4, 7, 8, 9]);
    expect(parsePageRange('5-3, 99, 0', 6)).toEqual([2, 3, 4]);
    expect(parsePageRange('', 10)).toEqual([]);
  });

  it('computes reading streaks, formats durations, and splits TTS chunks', () => {
    expect(formatReadingDuration(0)).toBe('0 min');
    expect(formatReadingDuration(45)).toBe('45 s');
    expect(formatReadingDuration(125 * 60)).toBe('2 h 5 m');

    const days = new Set(['2026-11-27', '2026-11-26', '2026-11-25', '2026-11-20']);
    expect(computeStreakDays(days, '2026-11-27')).toBe(3);

    const longText = Array.from({ length: 10 }, (_, i) => `Oración número ${i + 1} para lectura en voz alta.`).join(' ');
    const chunks = splitIntoSpeechChunks(longText, 160);
    expect(chunks.length).toBeGreaterThanOrEqual(3);
    expect(chunks.every((c) => c.length <= 160)).toBe(true);
  });

  it('syncs backups bidirectionally with Redmi Pad by matching document title across URIs', () => {
    const tabletState: LumenDatabaseState = {
      ...EMPTY_DB_STATE,
      collections: [{ id: 'c1', name: 'Estudio', colorArgb: -11567629, createdAt: 100 }],
      documents: [
        {
          id: 'tablet-doc-id',
          title: 'Física Universitaria',
          filePath: 'content://com.android.providers/document/fisica.pdf',
          sourceUri: 'content://com.android.providers/document/fisica.pdf',
          collectionId: 'c1',
          pageCount: 40,
          currentPage: 15,
          fileSizeBytes: 1024,
          isFavorite: true,
          addedAt: 10,
          lastOpenedAt: 20,
          totalReadSeconds: 1800,
        },
      ],
      strokes: [
        {
          id: 's-tablet',
          documentId: 'tablet-doc-id',
          pageIndex: 4,
          tool: 'HIGHLIGHTER_STRAIGHT',
          colorArgb: LUMEN_MARKER_COLORS[0].argb,
          widthNormalized: 0.03,
          alpha: 0.44,
          points: [
            { x: 0.1, y: 0.5 },
            { x: 0.8, y: 0.5 },
          ],
          createdAt: 30,
        },
      ],
      notes: [
        {
          id: 'n-tablet',
          documentId: 'tablet-doc-id',
          pageIndex: 4,
          normX: 0.5,
          normY: 0.5,
          colorArgb: LUMEN_MARKER_COLORS[0].argb,
          content: 'Ley de Newton',
          createdAt: 40,
          updatedAt: 40,
        },
      ],
      bookmarks: [
        { id: 'bm-1', documentId: 'tablet-doc-id', pageIndex: 15, label: 'Parcial 1', createdAt: 50 },
      ],
      readingDays: { '2026-11-27': 900 },
    };

    const backupPayload = buildRedmiPadCompatibleBackup(tabletState, 12345);

    const pcState: LumenDatabaseState = {
      ...EMPTY_DB_STATE,
      documents: [
        {
          id: 'pc-doc-id',
          title: 'Física Universitaria',
          filePath: 'C:\\Users\\carru\\Documents\\Física Universitaria.pdf',
          sourceUri: 'C:\\Users\\carru\\Documents\\Física Universitaria.pdf',
          collectionId: null,
          pageCount: 40,
          currentPage: 2,
          fileSizeBytes: 1024,
          isFavorite: false,
          addedAt: 10,
          lastOpenedAt: 10,
          totalReadSeconds: 100,
        },
      ],
    };

    const merged = mergeRedmiPadBackup(pcState, backupPayload);
    expect(merged.annotationsRestored).toBe(2);
    expect(merged.bookmarksRestored).toBe(1);
    expect(merged.nextState.strokes[0].documentId).toBe('pc-doc-id');
    expect(merged.nextState.notes[0].content).toBe('Ley de Newton');
    expect(merged.nextState.documents[0].currentPage).toBe(15);
    expect(merged.nextState.documents[0].isFavorite).toBe(true);

    const summary = buildStudyNotesSummaryText(
      'Física Universitaria',
      merged.nextState.bookmarks,
      merged.nextState.notes,
      merged.nextState.strokes,
    );
    expect(summary).toContain('Parcial 1');
    expect(summary).toContain('Ley de Newton');
  });

  it('generates, annotates, merges, extracts, and rotates real PDFs with pdf-lib', async () => {
    const guideBytes = await generateWelcomeGuidePdfBytes();
    const guideDoc = await PDFDocument.load(guideBytes);
    expect(guideDoc.getPageCount()).toBe(2);

    const annotatedBytes = await exportAnnotatedPdfBytes(
      guideBytes,
      [
        {
          id: 's1',
          documentId: 'g',
          pageIndex: 0,
          tool: 'HIGHLIGHTER_STRAIGHT',
          colorArgb: LUMEN_MARKER_COLORS[0].argb,
          widthNormalized: 0.03,
          alpha: 0.44,
          points: [
            { x: 0.1, y: 0.4 },
            { x: 0.7, y: 0.4 },
          ],
          createdAt: 1,
        },
        {
          id: 's2',
          documentId: 'g',
          pageIndex: 0,
          tool: 'RECTANGLE_BOX',
          colorArgb: LUMEN_MARKER_COLORS[2].argb,
          widthNormalized: 0.005,
          alpha: 0.44,
          points: [
            { x: 0.2, y: 0.5 },
            { x: 0.6, y: 0.7 },
          ],
          createdAt: 2,
        },
      ],
      [
        {
          id: 'n1',
          documentId: 'g',
          pageIndex: 0,
          normX: 0.5,
          normY: 0.5,
          colorArgb: LUMEN_MARKER_COLORS[1].argb,
          content: 'Nota de prueba',
          createdAt: 3,
          updatedAt: 3,
        },
      ],
    );
    expect((await PDFDocument.load(annotatedBytes)).getPageCount()).toBe(2);

    const mergedBytes = await mergePdfFiles([guideBytes, guideBytes]);
    expect((await PDFDocument.load(mergedBytes)).getPageCount()).toBe(4);

    const extractedBytes = await extractPdfPages(mergedBytes, [0, 2, 3]);
    expect((await PDFDocument.load(extractedBytes)).getPageCount()).toBe(3);

    const rotatedBytes = await rotatePdfPages(guideBytes, [0], 90);
    const rotatedDoc = await PDFDocument.load(rotatedBytes);
    expect(rotatedDoc.getPage(0).getRotation().angle).toBe(90);
    expect(rotatedDoc.getPage(1).getRotation().angle).toBe(0);
  });

  it('merges Drive bidirectional edits without losing strokes and keeps newest sticky note edit', () => {
    const localState: LumenDatabaseState = {
      ...EMPTY_DB_STATE,
      documents: [
        {
          id: 'doc-pc',
          title: 'Álgebra Lineal',
          filePath: 'C:\\PDFs\\Algebra.pdf',
          sourceUri: 'C:\\PDFs\\Algebra.pdf',
          collectionId: null,
          pageCount: 100,
          currentPage: 10,
          fileSizeBytes: 5000,
          isFavorite: false,
          addedAt: 1,
          lastOpenedAt: 100,
          totalReadSeconds: 300,
        },
      ],
      strokes: [
        {
          id: 'pc-stroke',
          documentId: 'doc-pc',
          pageIndex: 1,
          tool: 'HIGHLIGHTER_FREE',
          colorArgb: LUMEN_MARKER_COLORS[0].argb,
          widthNormalized: 0.03,
          alpha: 0.44,
          points: [{ x: 0.2, y: 0.2 }, { x: 0.5, y: 0.2 }],
          createdAt: 10,
        },
      ],
      notes: [
        {
          id: 'shared-note',
          documentId: 'doc-pc',
          pageIndex: 2,
          normX: 0.5,
          normY: 0.5,
          colorArgb: LUMEN_MARKER_COLORS[1].argb,
          content: 'Versión vieja',
          createdAt: 10,
          updatedAt: 50,
        },
      ],
    };

    const remotePayload = buildRedmiPadCompatibleBackup({
      ...EMPTY_DB_STATE,
      documents: [
        {
          id: 'doc-tablet',
          title: 'Álgebra Lineal',
          filePath: 'content://drive/algebra.pdf',
          sourceUri: 'content://drive/algebra.pdf',
          collectionId: null,
          pageCount: 100,
          currentPage: 28,
          fileSizeBytes: 5000,
          isFavorite: true,
          addedAt: 1,
          lastOpenedAt: 200,
          totalReadSeconds: 900,
        },
      ],
      strokes: [
        {
          id: 'tablet-stroke',
          documentId: 'doc-tablet',
          pageIndex: 3,
          tool: 'RECTANGLE_BOX',
          colorArgb: LUMEN_MARKER_COLORS[2].argb,
          widthNormalized: 0.005,
          alpha: 0.44,
          points: [{ x: 0.1, y: 0.1 }, { x: 0.4, y: 0.4 }],
          createdAt: 20,
        },
      ],
      notes: [
        {
          id: 'shared-note',
          documentId: 'doc-tablet',
          pageIndex: 2,
          normX: 0.5,
          normY: 0.5,
          colorArgb: LUMEN_MARKER_COLORS[1].argb,
          content: 'Versión actualizada en Redmi Pad',
          createdAt: 10,
          updatedAt: 200,
        },
      ],
      readingDays: { '2026-11-27': 1200 },
    });

    const result = mergeBidirectionalSync(localState, remotePayload);
    expect(result.nextState.strokes.length).toBe(2);
    expect(result.nextState.notes.length).toBe(1);
    expect(result.nextState.notes[0].content).toBe('Versión actualizada en Redmi Pad');
    expect(result.nextState.documents[0].currentPage).toBe(28);
    expect(result.nextState.documents[0].totalReadSeconds).toBe(900);
    expect(result.nextState.readingDays['2026-11-27']).toBe(1200);
  });

  it('round-trips page rotation coordinates cleanly for 0, 90, 180, and 270 degrees', () => {
    const sample = { x: 0.23, y: 0.71 };
    const angles: PageRotationDegrees[] = [0, 90, 180, 270];
    for (const rot of angles) {
      const viewed = rotatePointPageToView(sample, rot);
      const back = rotatePointViewToPage(viewed, rot);
      expect(back.x).toBeCloseTo(sample.x, 6);
      expect(back.y).toBeCloseTo(sample.y, 6);
    }
    expect(rotatePointPageToView({ x: 0, y: 0 }, 90)).toEqual({ x: 1, y: 0 });
    expect(rotatePointPageToView({ x: 1, y: 0 }, 90)).toEqual({ x: 1, y: 1 });
  });

  it('computes fit-to-width zoom and finds case-insensitive search highlight ranges', () => {
    expect(computeFitToWidthZoom(1068, 840, false)).toBeCloseTo(1.19, 2);
    expect(computeFitToWidthZoom(1124, 520, true)).toBeCloseTo(1.0, 2);
    expect(computeFitToWidthZoom(200, 840, false)).toBeGreaterThanOrEqual(0.45);

    const ranges = findSearchMatchRanges('LumenPDF lee PDFs y anota pdf rápido', 'pdf');
    expect(ranges).toEqual([
      { start: 5, end: 8 },
      { start: 13, end: 16 },
      { start: 26, end: 29 },
    ]);
    expect(findSearchMatchRanges('hola', 'a')).toEqual([]);
  });

  it('compares semver versions, exports Anki flashcards CSV, and stamps saved signatures', () => {
    expect(compareSemver('2.4.0', '2.3.0')).toBeGreaterThan(0);
    expect(compareSemver('v2.4.0', '2.4.0')).toBe(0);
    expect(compareSemver('2.3.1', '2.4.0')).toBeLessThan(0);

    const csv = buildAnkiFlashcardsCsv(
      'Biología Celular',
      [{ id: 'b1', documentId: 'd1', pageIndex: 4, label: 'Mitosis', createdAt: 1 }],
      [
        {
          id: 'n1',
          documentId: 'd1',
          pageIndex: 2,
          normX: 0.5,
          normY: 0.5,
          colorArgb: LUMEN_MARKER_COLORS[0].argb,
          content: '"¿Qué es ATP?"\n\nMoneda energética celular',
          createdAt: 1,
          updatedAt: 1,
        },
        {
          id: 'n2',
          documentId: 'd1',
          pageIndex: 5,
          normX: 0.2,
          normY: 0.3,
          colorArgb: LUMEN_MARKER_COLORS[1].argb,
          content: 'ADN :: Ácido desoxirribonucleico',
          kind: 'TEXT',
          createdAt: 2,
          updatedAt: 2,
        },
      ],
    );
    expect(csv.startsWith('\uFEFFFront,Back,Tags')).toBe(true);
    expect(csv).toContain('¿Qué es ATP?');
    expect(csv).toContain('Moneda energética celular');
    expect(csv).toContain('ADN,Ácido desoxirribonucleico');
    expect(csv).toContain('Mitosis');

    const stamped = stampSignatureStrokes(
      [
        [
          { x: 0, y: 0.5 },
          { x: 1, y: 0.5 },
        ],
      ],
      0.5,
      0.8,
      'doc-1',
      0,
      -15658735,
    );
    expect(stamped).toHaveLength(1);
    expect(stamped[0].tool).toBe('PEN');
    expect(stamped[0].points[0].x).toBeCloseTo(0.38, 2);
    expect(stamped[0].points[1].x).toBeCloseTo(0.62, 2);
  });

  it('honors deletedIds tombstones during bidirectional sync so deleted annotations never resurrect', () => {
    const localState: LumenDatabaseState = {
      ...EMPTY_DB_STATE,
      documents: [
        {
          id: 'doc-1',
          title: 'Química Orgánica',
          filePath: 'C:\\PDFs\\Quimica.pdf',
          sourceUri: 'C:\\PDFs\\Quimica.pdf',
          collectionId: null,
          pageCount: 50,
          currentPage: 5,
          fileSizeBytes: 2048,
          isFavorite: false,
          addedAt: 10,
          lastOpenedAt: 50,
          totalReadSeconds: 120,
        },
      ],
      strokes: [
        {
          id: 'stroke-keep',
          documentId: 'doc-1',
          pageIndex: 1,
          tool: 'PEN',
          colorArgb: LUMEN_MARKER_COLORS[0].argb,
          widthNormalized: 0.01,
          alpha: 1,
          points: [{ x: 0.1, y: 0.1 }, { x: 0.2, y: 0.2 }],
          createdAt: 100,
        },
      ],
      deletedIds: {
        'stroke-erased-locally': 500,
        'note-erased-locally': 500,
      },
    };

    const remotePayload = buildRedmiPadCompatibleBackup({
      ...EMPTY_DB_STATE,
      documents: localState.documents,
      strokes: [
        ...localState.strokes,
        {
          id: 'stroke-erased-locally',
          documentId: 'doc-1',
          pageIndex: 1,
          tool: 'HIGHLIGHTER_FREE',
          colorArgb: LUMEN_MARKER_COLORS[1].argb,
          widthNormalized: 0.03,
          alpha: 0.4,
          points: [{ x: 0.2, y: 0.3 }, { x: 0.6, y: 0.3 }],
          createdAt: 200,
        },
      ],
      notes: [
        {
          id: 'note-erased-locally',
          documentId: 'doc-1',
          pageIndex: 1,
          normX: 0.4,
          normY: 0.4,
          colorArgb: LUMEN_MARKER_COLORS[0].argb,
          content: 'Nota borrada',
          createdAt: 150,
          updatedAt: 300,
        },
      ],
      deletedIds: {
        'stroke-keep': 900, // deleted on tablet at t=900 > createdAt=100
      },
    });

    const merged = mergeBidirectionalSync(localState, remotePayload);
    expect(merged.nextState.strokes).toHaveLength(0);
    expect(merged.nextState.notes).toHaveLength(0);
    expect(merged.nextState.deletedIds?.['stroke-erased-locally']).toBe(500);
    expect(merged.nextState.deletedIds?.['stroke-keep']).toBe(900);
  });
});
