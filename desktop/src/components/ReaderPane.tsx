import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import {
  Bookmark,
  ChevronLeft,
  ChevronRight,
  Columns2,
  Download,
  Droplets,
  Eraser,
  FileText,
  Headphones,
  Highlighter,
  Layers,
  ListTree,
  Lock,
  Maximize2,
  Minus,
  MousePointer,
  MoveHorizontal,
  PanelLeft,
  Pause,
  Pen,
  PenTool,
  Play,
  Plus,
  Printer,
  Redo2,
  RotateCw,
  Search,
  Square,
  StickyNote as StickyNoteIcon,
  Sun,
  Trash2,
  Type,
  Underline,
  Undo2,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import {
  AnnotationStroke,
  AnnotationTool,
  ComfortProfile,
  LUMEN_MARKER_COLORS,
  NormalizedPoint,
  NoteDisplayKind,
  PdfBookmark,
  PdfDocumentRecord,
  ReaderPreferences,
  SavedSignature,
  SearchResultItem,
  StickyNote,
  TocItem,
} from '../types/lumen';
import {
  argbToHex,
  buildAnkiFlashcardsCsv,
  buildStudyNotesSummaryText,
  computeFitToWidthZoom,
  isPointNearStroke,
  normalizeRectPoints,
  normalizeRotation,
  PageRotationDegrees,
  simplifyPoints,
  snapStraightLine,
  stampSignatureStrokes,
} from '../utils/geometry';
import {
  detectDocumentCropScale,
  extractPageText,
  extractTableOfContents,
  isPdfPasswordError,
  loadPdfDocument,
  renderPageThumbnail,
  searchPdfText,
} from '../pdf/pdfjsEngine';
import { exportAnnotatedPdfBytes } from '../pdf/pdfExportAndTools';
import { DesktopTtsController, TtsSnapshot } from '../pdf/ttsEngine';
import { PdfPageSurface } from './PdfPageSurface';
import { ComfortPopover } from './ComfortPopover';
import { SignaturePadModal } from './SignaturePadModal';

type SideTab = 'PAGES' | 'TOC' | 'SEARCH' | 'BOOKMARKS' | 'ANNOTATIONS';

type UndoEntry =
  | { type: 'ADD'; stroke: AnnotationStroke }
  | { type: 'ADD_BATCH'; strokes: AnnotationStroke[] }
  | { type: 'REMOVE'; stroke: AnnotationStroke }
  | { type: 'CLEAR_PAGE'; pageIndex: number; removed: AnnotationStroke[] };

interface NoteDraft {
  pageIndex: number;
  normX: number;
  normY: number;
  existing?: StickyNote;
  initialText?: string;
  kind: NoteDisplayKind;
}

interface ReaderPaneProps {
  documentRecord: PdfDocumentRecord;
  isPrimaryPane: boolean;
  isSplitActive: boolean;
  shortcutsEnabled?: boolean;
  preferences: ReaderPreferences;
  savedSignature: SavedSignature | null;
  handoffTargetPage?: number | null;
  strokes: AnnotationStroke[];
  notes: StickyNote[];
  bookmarks: PdfBookmark[];
  onUpdatePreferences: (patch: Partial<ReaderPreferences>) => void;
  onSaveSignature: (sig: SavedSignature | null) => void;
  onApplyProfile: (profile: ComfortProfile) => void;
  onUpdateProgress: (docId: string, currentPage: number, pageCount: number) => void;
  onAddStroke: (stroke: AnnotationStroke) => void;
  onRemoveStroke: (strokeId: string) => void;
  onClearPageStrokes: (docId: string, pageIndex: number) => void;
  onRestoreStrokes: (strokes: AnnotationStroke[]) => void;
  onSaveNote: (note: StickyNote) => void;
  onDeleteNote: (noteId: string) => void;
  onToggleBookmark: (docId: string, pageIndex: number) => void;
  onRenameBookmark: (docId: string, pageIndex: number, label: string) => void;
  onDeleteBookmark: (docId: string, pageIndex: number) => void;
  onToggleSplitView?: () => void;
  onCloseSplitPane?: () => void;
  onNotify: (msg: string) => void;
}

export const ReaderPane: React.FC<ReaderPaneProps> = ({
  documentRecord,
  isPrimaryPane,
  isSplitActive,
  shortcutsEnabled = true,
  preferences,
  savedSignature,
  handoffTargetPage,
  strokes,
  notes,
  bookmarks,
  onUpdatePreferences,
  onSaveSignature,
  onApplyProfile,
  onUpdateProgress,
  onAddStroke,
  onRemoveStroke,
  onClearPageStrokes,
  onRestoreStrokes,
  onSaveNote,
  onDeleteNote,
  onToggleBookmark,
  onRenameBookmark,
  onDeleteBookmark,
  onToggleSplitView,
  onCloseSplitPane,
  onNotify,
}) => {
  const viewportRef = useRef<HTMLDivElement | null>(null);
  const pageElsRef = useRef<Map<number, HTMLDivElement>>(new Map());
  const pdfBytesRef = useRef<Uint8Array | null>(null);
  const ttsRef = useRef<DesktopTtsController | null>(null);
  const searchAbortRef = useRef<AbortController | null>(null);
  const initialScrollPendingRef = useRef(true);
  const suppressScrollTrackUntilRef = useRef(0);

  const [pdfDoc, setPdfDoc] = useState<PDFDocumentProxy | null>(null);
  const [pageCount, setPageCount] = useState(documentRecord.pageCount);
  const [currentPage, setCurrentPage] = useState(documentRecord.currentPage);
  const [pageInput, setPageInput] = useState(String(documentRecord.currentPage + 1));
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [needsPassword, setNeedsPassword] = useState(false);
  const [pdfPassword, setPdfPassword] = useState('');
  const [submittedPassword, setSubmittedPassword] = useState<string | undefined>(undefined);
  const [passwordError, setPasswordError] = useState<string | null>(null);
  const [zoom, setZoom] = useState(1.0);
  const [viewRotation, setViewRotation] = useState<PageRotationDegrees>(0);
  const [cropScale, setCropScale] = useState(1.14);

  const [sidebarOpen, setSidebarOpen] = useState(isPrimaryPane);
  const [sideTab, setSideTab] = useState<SideTab>('PAGES');
  const [showComfort, setShowComfort] = useState(false);
  const [showExportMenu, setShowExportMenu] = useState(false);
  const [showSignatureModal, setShowSignatureModal] = useState(false);
  const [pendingSignatureSpot, setPendingSignatureSpot] = useState<{
    pageIndex: number;
    normX: number;
    normY: number;
  } | null>(null);
  const [isExporting, setIsExporting] = useState(false);
  const [exportProgress, setExportProgress] = useState(0);

  const [tocItems, setTocItems] = useState<TocItem[]>([]);
  const [thumbs, setThumbs] = useState<Record<number, string>>({});
  const [searchQuery, setSearchQuery] = useState('');
  const [isSearching, setIsSearching] = useState(false);
  const [searchProgress, setSearchProgress] = useState(0);
  const [searchResults, setSearchResults] = useState<SearchResultItem[]>([]);
  const [activeSearchIdx, setActiveSearchIdx] = useState(0);
  const [hasSearched, setHasSearched] = useState(false);
  const [colorFilter, setColorFilter] = useState<number | null>(null);

  const [jumpReturnPage, setJumpReturnPage] = useState<number | null>(null);
  const [isAutoScrolling, setIsAutoScrolling] = useState(false);
  const [ttsSnap, setTtsSnap] = useState<TtsSnapshot>({ isSpeaking: false, isPaused: false, pageIndex: -1 });
  const [undoStack, setUndoStack] = useState<UndoEntry[]>([]);
  const [redoStack, setRedoStack] = useState<UndoEntry[]>([]);
  const [noteDraft, setNoteDraft] = useState<NoteDraft | null>(null);
  const [noteText, setNoteText] = useState('');
  const [noteColor, setNoteColor] = useState(preferences.activeColorArgb);
  const [editingBmPage, setEditingBmPage] = useState<number | null>(null);
  const [editingBmLabel, setEditingBmLabel] = useState('');

  // Load PDF bytes into PDF.js
  useEffect(() => {
    let cancelled = false;
    let loadedDoc: PDFDocumentProxy | null = null;

    setLoading(true);
    setErrorMsg(null);
    setNeedsPassword(false);
    setPasswordError(null);
    setThumbs({});
    setTocItems([]);
    initialScrollPendingRef.current = true;

    (async () => {
      try {
        const bytes = await window.lumenApi.readPdfBytes(documentRecord.filePath);
        if (cancelled) return;
        pdfBytesRef.current = bytes;
        const doc = await loadPdfDocument(bytes, submittedPassword);
        if (cancelled) {
          doc.destroy();
          return;
        }
        loadedDoc = doc;
        setPdfDoc(doc);
        setPageCount(doc.numPages);
        const safePage = Math.max(0, Math.min(doc.numPages - 1, documentRecord.currentPage));
        setCurrentPage(safePage);
        setPageInput(String(safePage + 1));
        setLoading(false);
        onUpdateProgress(documentRecord.id, safePage, doc.numPages);

        // Background TOC + margin crop detection
        extractTableOfContents(doc).then((items) => {
          if (!cancelled) setTocItems(items);
        });
        detectDocumentCropScale(doc).then((scale) => {
          if (!cancelled) setCropScale(scale);
        });
      } catch (err) {
        if (!cancelled) {
          setLoading(false);
          if (isPdfPasswordError(err)) {
            setNeedsPassword(true);
            setPasswordError(submittedPassword ? 'Contraseña incorrecta. Probá nuevamente.' : null);
          } else {
            setErrorMsg((err as Error).message || 'No se pudo abrir el PDF.');
          }
        }
      }
    })();

    return () => {
      cancelled = true;
      searchAbortRef.current?.abort();
      ttsRef.current?.stop();
      if (loadedDoc) {
        loadedDoc.destroy();
      }
    };
  }, [documentRecord.id, documentRecord.filePath, submittedPassword]);

  // Restore last read page scroll position cleanly after opening in Vertical Scroll mode
  useEffect(() => {
    if (loading || !pdfDoc || preferences.readingMode !== 'VERTICAL_SCROLL') return;
    if (!initialScrollPendingRef.current) return;
    initialScrollPendingRef.current = false;
    if (currentPage <= 0) return;

    suppressScrollTrackUntilRef.current = Date.now() + 700;
    const raf = requestAnimationFrame(() => {
      const el = pageElsRef.current.get(currentPage);
      if (el) {
        el.scrollIntoView({ behavior: 'auto', block: 'start' });
      }
    });
    return () => cancelAnimationFrame(raf);
  }, [loading, pdfDoc, preferences.readingMode, currentPage]);

  // Setup offline Windows TTS
  useEffect(() => {
    const ctrl = new DesktopTtsController(
      (snap) => setTtsSnap(snap),
      (finishedPage) => {
        if (!pdfDoc) return;
        const next = finishedPage + 1;
        if (next < pdfDoc.numPages) {
          jumpToPage(next, false);
          extractPageText(pdfDoc, next).then((txt) => {
            if (!ctrl.speakPage(next, txt)) {
              ctrl.stop();
            }
          });
        } else {
          ctrl.stop();
          onNotify('Lectura en voz alta finalizada');
        }
      },
    );
    ctrl.setRate(preferences.ttsSpeechRate);
    ttsRef.current = ctrl;
    return () => ctrl.stop();
  }, [pdfDoc]);

  useEffect(() => {
    ttsRef.current?.setRate(preferences.ttsSpeechRate);
  }, [preferences.ttsSpeechRate]);

  // Lazy thumbnails when Pages sidebar tab is open
  useEffect(() => {
    if (!pdfDoc || !sidebarOpen || sideTab !== 'PAGES') return;
    let cancelled = false;
    (async () => {
      const limit = Math.min(pdfDoc.numPages, 60);
      for (let i = 0; i < limit; i++) {
        if (cancelled) return;
        if (thumbs[i]) continue;
        const url = await renderPageThumbnail(pdfDoc, i, 150);
        if (!cancelled && url) {
          setThumbs((prev) => ({ ...prev, [i]: url }));
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [pdfDoc, sidebarOpen, sideTab]);

  // Smooth Auto-Scroll loop
  useEffect(() => {
    if (!isAutoScrolling || preferences.readingMode !== 'VERTICAL_SCROLL') return;
    let rafId = 0;
    let lastTs = performance.now();
    const tick = (now: number) => {
      const dt = Math.min(0.08, (now - lastTs) / 1000);
      lastTs = now;
      const vp = viewportRef.current;
      if (vp) {
        vp.scrollTop += preferences.autoScrollSpeedPxPerSec * dt;
        if (vp.scrollTop + vp.clientHeight >= vp.scrollHeight - 2) {
          setIsAutoScrolling(false);
          return;
        }
      }
      rafId = requestAnimationFrame(tick);
    };
    rafId = requestAnimationFrame(tick);
    return () => cancelAnimationFrame(rafId);
  }, [isAutoScrolling, preferences.autoScrollSpeedPxPerSec, preferences.readingMode]);

  const registerPageEl = useCallback((idx: number, el: HTMLDivElement | null) => {
    if (el) pageElsRef.current.set(idx, el);
    else pageElsRef.current.delete(idx);
  }, []);

  const jumpToPage = useCallback(
    (target: number, recordOrigin = false) => {
      const clamped = Math.max(0, Math.min(Math.max(0, pageCount - 1), target));
      if (recordOrigin && Math.abs(clamped - currentPage) >= 2) {
        setJumpReturnPage(currentPage);
      }
      setCurrentPage(clamped);
      setPageInput(String(clamped + 1));
      onUpdateProgress(documentRecord.id, clamped, pageCount);
      if (preferences.readingMode === 'VERTICAL_SCROLL') {
        const el = pageElsRef.current.get(clamped);
        el?.scrollIntoView({ behavior: 'smooth', block: 'start' });
      }
    },
    [currentPage, pageCount, documentRecord.id, preferences.readingMode, onUpdateProgress],
  );

  // Track visible page on vertical scroll
  const handleViewportScroll = () => {
    if (preferences.readingMode !== 'VERTICAL_SCROLL') return;
    if (Date.now() < suppressScrollTrackUntilRef.current) return;
    const vp = viewportRef.current;
    if (!vp) return;
    const midY = vp.getBoundingClientRect().top + vp.clientHeight * 0.35;
    let closestIdx = currentPage;
    let bestDist = Number.POSITIVE_INFINITY;
    pageElsRef.current.forEach((el, idx) => {
      const r = el.getBoundingClientRect();
      const center = (r.top + r.bottom) / 2;
      const d = Math.abs(center - midY);
      if (d < bestDist) {
        bestDist = d;
        closestIdx = idx;
      }
    });
    if (closestIdx !== currentPage) {
      setCurrentPage(closestIdx);
      setPageInput(String(closestIdx + 1));
      onUpdateProgress(documentRecord.id, closestIdx, pageCount);
    }
  };

  // Ctrl + Mouse Wheel smooth zoom
  const handleWheel = (e: React.WheelEvent) => {
    if (!e.ctrlKey) return;
    e.preventDefault();
    const delta = e.deltaY < 0 ? 0.12 : -0.12;
    setZoom((z) => Math.max(0.45, Math.min(3.5, Number((z + delta).toFixed(2)))));
  };

  // Group strokes & notes by page
  const strokesByPage = useMemo(() => {
    const map = new Map<number, AnnotationStroke[]>();
    for (const s of strokes) {
      const arr = map.get(s.pageIndex) || [];
      arr.push(s);
      map.set(s.pageIndex, arr);
    }
    return map;
  }, [strokes]);

  const notesByPage = useMemo(() => {
    const map = new Map<number, StickyNote[]>();
    for (const n of notes) {
      const arr = map.get(n.pageIndex) || [];
      arr.push(n);
      map.set(n.pageIndex, arr);
    }
    return map;
  }, [notes]);

  const annotatedPages = useMemo(() => {
    const pageSet = new Set<number>();
    strokes.forEach((s) => pageSet.add(s.pageIndex));
    notes.forEach((n) => pageSet.add(n.pageIndex));
    return Array.from(pageSet)
      .sort((a, b) => a - b)
      .map((pageIndex) => {
        const ps = strokesByPage.get(pageIndex) || [];
        const pn = notesByPage.get(pageIndex) || [];
        const colors = Array.from(new Set([...ps.map((s) => s.colorArgb), ...pn.map((n) => n.colorArgb)]));
        return {
          pageIndex,
          strokeCount: ps.length,
          noteCount: pn.length,
          colors,
          firstNote: pn[0]?.content || null,
        };
      });
  }, [strokes, notes, strokesByPage, notesByPage]);

  const handleCommitStroke = useCallback(
    (
      pageIndex: number,
      rawPoints: NormalizedPoint[],
      toolOverride?: AnnotationStroke['tool'],
      colorOverride?: number,
      widthOverride?: number,
    ) => {
      if (!rawPoints.length) return;
      const activeTool = toolOverride || preferences.activeTool;
      if (
        activeTool === 'TEXT_SELECT' ||
        activeTool === 'ERASER' ||
        activeTool === 'STICKY_NOTE' ||
        activeTool === 'TEXT_BOX' ||
        activeTool === 'SIGNATURE'
      ) {
        return;
      }

      const pts =
        activeTool === 'HIGHLIGHTER_STRAIGHT' || activeTool === 'UNDERLINE_STRAIGHT'
          ? rawPoints.length >= 2
            ? snapStraightLine(rawPoints[0], rawPoints[rawPoints.length - 1])
            : rawPoints
          : activeTool === 'RECTANGLE_BOX'
            ? rawPoints.length >= 2
              ? normalizeRectPoints(rawPoints[0], rawPoints[rawPoints.length - 1])
              : []
            : simplifyPoints(rawPoints);
      if (pts.length === 0) return;

      const isHighlighter = activeTool === 'HIGHLIGHTER_FREE' || activeTool === 'HIGHLIGHTER_STRAIGHT';
      const isBox = activeTool === 'RECTANGLE_BOX';
      const stroke: AnnotationStroke = {
        id: crypto.randomUUID(),
        documentId: documentRecord.id,
        pageIndex,
        tool: activeTool,
        colorArgb: colorOverride ?? preferences.activeColorArgb,
        widthNormalized: widthOverride ?? (isHighlighter ? preferences.highlighterWidthNorm : preferences.penWidthNorm),
        alpha: isHighlighter || isBox ? preferences.highlighterAlpha : 1,
        points: pts,
        createdAt: Date.now(),
      };
      onAddStroke(stroke);
      setUndoStack((prev) => [...prev.slice(-60), { type: 'ADD', stroke }]);
      setRedoStack([]);
    },
    [documentRecord.id, preferences, onAddStroke],
  );

  const handleEraseAt = useCallback(
    (pageIndex: number, normX: number, normY: number) => {
      const list = strokesByPage.get(pageIndex) || [];
      for (let i = list.length - 1; i >= 0; i--) {
        if (isPointNearStroke(normX, normY, list[i])) {
          const removed = list[i];
          onRemoveStroke(removed.id);
          setUndoStack((prev) => [...prev.slice(-60), { type: 'REMOVE', stroke: removed }]);
          setRedoStack([]);
          return;
        }
      }
    },
    [strokesByPage, onRemoveStroke],
  );

  const handleUndo = useCallback(() => {
    setUndoStack((prev) => {
      if (prev.length === 0) return prev;
      const last = prev[prev.length - 1];
      setRedoStack((r) => [...r, last]);
      if (last.type === 'ADD') onRemoveStroke(last.stroke.id);
      else if (last.type === 'ADD_BATCH') last.strokes.forEach((s) => onRemoveStroke(s.id));
      else if (last.type === 'REMOVE') onAddStroke(last.stroke);
      else if (last.type === 'CLEAR_PAGE') onRestoreStrokes(last.removed);
      return prev.slice(0, -1);
    });
  }, [onAddStroke, onRemoveStroke, onRestoreStrokes]);

  const handleRedo = useCallback(() => {
    setRedoStack((prev) => {
      if (prev.length === 0) return prev;
      const last = prev[prev.length - 1];
      setUndoStack((u) => [...u, last]);
      if (last.type === 'ADD') onAddStroke(last.stroke);
      else if (last.type === 'ADD_BATCH') onRestoreStrokes(last.strokes);
      else if (last.type === 'REMOVE') onRemoveStroke(last.stroke.id);
      else if (last.type === 'CLEAR_PAGE') onClearPageStrokes(documentRecord.id, last.pageIndex);
      return prev.slice(0, -1);
    });
  }, [documentRecord.id, onAddStroke, onRemoveStroke, onRestoreStrokes, onClearPageStrokes]);

  const stampSignatureNow = useCallback(
    (sig: SavedSignature, pageIndex: number, normX: number, normY: number) => {
      const inkColor = -15658735; // Crisp dark ink (#111827)
      const stamped = stampSignatureStrokes(
        sig.strokes,
        normX,
        normY,
        documentRecord.id,
        pageIndex,
        inkColor,
      );
      if (stamped.length === 0) return;
      onRestoreStrokes(stamped);
      setUndoStack((prev) => [...prev.slice(-60), { type: 'ADD_BATCH', strokes: stamped }]);
      setRedoStack([]);
      onNotify('Firma estampada (podés deshacer con Ctrl+Z)');
    },
    [documentRecord.id, onRestoreStrokes, onNotify],
  );

  const handleStampSignatureAt = useCallback(
    (pageIndex: number, normX: number, normY: number) => {
      if (!savedSignature || savedSignature.strokes.length === 0) {
        setPendingSignatureSpot({ pageIndex, normX, normY });
        setShowSignatureModal(true);
        return;
      }
      stampSignatureNow(savedSignature, pageIndex, normX, normY);
    },
    [savedSignature, stampSignatureNow],
  );

  const handleClearCurrentPage = () => {
    const existing = strokesByPage.get(currentPage) || [];
    if (existing.length === 0) return;
    onClearPageStrokes(documentRecord.id, currentPage);
    setUndoStack((prev) => [...prev, { type: 'CLEAR_PAGE', pageIndex: currentPage, removed: existing }]);
    setRedoStack([]);
    onNotify(`Marcas borradas en página ${currentPage + 1} (podés deshacer con Ctrl+Z)`);
  };

  const handleExecuteSearch = async () => {
    if (!pdfDoc || searchQuery.trim().length < 2) return;
    searchAbortRef.current?.abort();
    const ac = new AbortController();
    searchAbortRef.current = ac;
    setIsSearching(true);
    setHasSearched(true);
    setSearchProgress(0.05);
    const res = await searchPdfText(pdfDoc, searchQuery, setSearchProgress, ac.signal);
    if (!ac.signal.aborted) {
      setSearchResults(res);
      setActiveSearchIdx(0);
      setIsSearching(false);
      if (res.length > 0) {
        jumpToPage(res[0].pageIndex, true);
      }
    }
  };

  const handleClearSearch = () => {
    searchAbortRef.current?.abort();
    setSearchQuery('');
    setSearchResults([]);
    setHasSearched(false);
    setIsSearching(false);
    setActiveSearchIdx(0);
  };

  const handleStepSearch = (delta: number) => {
    if (searchResults.length === 0) return;
    const nextIdx = (activeSearchIdx + delta + searchResults.length) % searchResults.length;
    setActiveSearchIdx(nextIdx);
    jumpToPage(searchResults[nextIdx].pageIndex, true);
  };

  const baseWidth = isSplitActive ? 610 : preferences.readingMode === 'DOUBLE_PAGE' ? 520 : 840;

  const handleFitToWidth = useCallback(() => {
    const vp = viewportRef.current;
    if (!vp) return;
    const nextZoom = computeFitToWidthZoom(
      vp.clientWidth,
      baseWidth,
      preferences.readingMode === 'DOUBLE_PAGE',
    );
    setZoom(nextZoom);
    onNotify(`Ajustado al ancho (${Math.round(nextZoom * 100)}%)`);
  }, [baseWidth, preferences.readingMode, onNotify]);

  const handleRotateView = useCallback(() => {
    setViewRotation((prev) => {
      const next = normalizeRotation(prev + 90);
      onNotify(next === 0 ? 'Vista restablecida (0°)' : `Vista rotada ${next}°`);
      return next;
    });
  }, [onNotify]);

  const handlePrintPdf = useCallback(async () => {
    if (!pdfBytesRef.current) return;
    setShowExportMenu(false);
    try {
      const bytesToPrint =
        strokes.length > 0 || notes.length > 0
          ? await exportAnnotatedPdfBytes(pdfBytesRef.current, strokes, notes)
          : pdfBytesRef.current;
      const ok = await window.lumenApi.openPdfBytesForPrint(documentRecord.title, bytesToPrint);
      if (ok) {
        onNotify('PDF listo para imprimir en el visor del sistema');
      } else {
        onNotify('No se encontró una app asociada para imprimir PDFs en Windows.');
      }
    } catch (err) {
      onNotify(`Error al preparar impresión: ${(err as Error).message}`);
    }
  }, [documentRecord.title, strokes, notes, onNotify]);

  const handleToggleTts = async () => {
    const ctrl = ttsRef.current;
    if (!ctrl || !pdfDoc) return;
    if (ttsSnap.isSpeaking && !ttsSnap.isPaused) {
      ctrl.pause();
    } else if (ttsSnap.isSpeaking && ttsSnap.isPaused) {
      ctrl.resume();
    } else {
      const txt = await extractPageText(pdfDoc, currentPage);
      if (!ctrl.speakPage(currentPage, txt)) {
        onNotify('Esta página no tiene texto seleccionable para leer en voz alta.');
      }
    }
  };

  const handleExportAnnotatedPdf = async () => {
    if (!pdfBytesRef.current) return;
    setShowExportMenu(false);
    setIsExporting(true);
    setExportProgress(0);
    try {
      const outBytes = await exportAnnotatedPdfBytes(
        pdfBytesRef.current,
        strokes,
        notes,
        (f) => setExportProgress(f),
      );
      const saved = await window.lumenApi.savePdfDialog(`${documentRecord.title}_anotado.pdf`, outBytes);
      if (saved) onNotify('PDF vectorial con anotaciones guardado correctamente');
    } catch (err) {
      onNotify(`Error al exportar PDF: ${(err as Error).message}`);
    } finally {
      setIsExporting(false);
    }
  };

  const handleExportSummary = async () => {
    setShowExportMenu(false);
    const md = buildStudyNotesSummaryText(documentRecord.title, bookmarks, notes, strokes);
    const saved = await window.lumenApi.saveTextDialog(`${documentRecord.title}_resumen.md`, md, 'md');
    if (saved) onNotify('Resumen de notas y marcadores exportado');
  };

  const handleExportAnkiCsv = async () => {
    setShowExportMenu(false);
    if (notes.length === 0 && bookmarks.length === 0) {
      onNotify('Agregá primero notas o marcadores con nombre para exportar Flashcards.');
      return;
    }
    const csv = buildAnkiFlashcardsCsv(documentRecord.title, bookmarks, notes);
    const saved = await window.lumenApi.saveTextDialog(`${documentRecord.title}_anki.csv`, csv, 'csv');
    if (saved) onNotify('Flashcards para Anki (.csv) exportadas');
  };

  // Jump immediately when a Wi-Fi Handoff arrives for this open document
  useEffect(() => {
    if (typeof handoffTargetPage === 'number' && !loading && pdfDoc) {
      jumpToPage(handoffTargetPage, false);
    }
  }, [handoffTargetPage, loading, pdfDoc]);

  // Keyboard shortcuts (active on focused primary pane when no modal is open and not typing in an input)
  useEffect(() => {
    if (!isPrimaryPane || !shortcutsEnabled) return;
    const onKeyDown = (e: KeyboardEvent) => {
      const targetEl = e.target as HTMLElement | null;
      const tag = targetEl?.tagName;
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || targetEl?.isContentEditable) return;
      if (document.querySelector('.modal-backdrop')) return;

      if (e.ctrlKey && e.key.toLowerCase() === 'f') {
        e.preventDefault();
        setSidebarOpen(true);
        setSideTab('SEARCH');
      } else if (e.ctrlKey && e.key.toLowerCase() === 'p') {
        e.preventDefault();
        handlePrintPdf();
      } else if (e.ctrlKey && e.key.toLowerCase() === 'z') {
        e.preventDefault();
        handleUndo();
      } else if (e.ctrlKey && (e.key.toLowerCase() === 'y' || (e.shiftKey && e.key.toLowerCase() === 'z'))) {
        e.preventDefault();
        handleRedo();
      } else if (e.ctrlKey && (e.key === '+' || e.key === '=')) {
        e.preventDefault();
        setZoom((z) => Math.min(3.5, Number((z + 0.15).toFixed(2))));
      } else if (e.ctrlKey && e.key === '-') {
        e.preventDefault();
        setZoom((z) => Math.max(0.45, Number((z - 0.15).toFixed(2))));
      } else if (e.ctrlKey && e.key === '0') {
        e.preventDefault();
        setZoom(1.0);
      } else if (e.key === 'F11') {
        e.preventDefault();
        window.lumenApi.toggleFullscreen();
      } else if (!e.ctrlKey && !e.altKey) {
        const k = e.key.toLowerCase();
        if (e.shiftKey && k === 'r') {
          e.preventDefault();
          handleRotateView();
        } else if (!e.shiftKey && k === 'w') {
          e.preventDefault();
          handleFitToWidth();
        } else if (k === 'v') onUpdatePreferences({ activeTool: 'TEXT_SELECT' });
        else if (k === 'h') onUpdatePreferences({ activeTool: 'HIGHLIGHTER_FREE' });
        else if (k === 's') onUpdatePreferences({ activeTool: 'HIGHLIGHTER_STRAIGHT' });
        else if (k === 'u') onUpdatePreferences({ activeTool: 'UNDERLINE_STRAIGHT' });
        else if (k === 'r') onUpdatePreferences({ activeTool: 'RECTANGLE_BOX' });
        else if (k === 'p') onUpdatePreferences({ activeTool: 'PEN' });
        else if (k === 'e') onUpdatePreferences({ activeTool: 'ERASER' });
        else if (k === 'n') onUpdatePreferences({ activeTool: 'STICKY_NOTE' });
        else if (k === 't') onUpdatePreferences({ activeTool: 'TEXT_BOX' });
        else if (k === 'g') {
          onUpdatePreferences({ activeTool: 'SIGNATURE' });
          if (!savedSignature) setShowSignatureModal(true);
        }
        else if (k === 'b') onToggleBookmark(documentRecord.id, currentPage);
        else if (k >= '1' && k <= '7') {
          const colorOpt = LUMEN_MARKER_COLORS[Number(k) - 1];
          if (colorOpt) {
            onUpdatePreferences({
              activeColorArgb: colorOpt.argb,
              activeTool:
                preferences.activeTool === 'TEXT_SELECT' || preferences.activeTool === 'ERASER'
                  ? 'HIGHLIGHTER_FREE'
                  : preferences.activeTool,
            });
          }
        } else if (e.key === 'ArrowRight' && preferences.readingMode !== 'VERTICAL_SCROLL') {
          jumpToPage(currentPage + (preferences.readingMode === 'DOUBLE_PAGE' ? 2 : 1));
        } else if (e.key === 'ArrowLeft' && preferences.readingMode !== 'VERTICAL_SCROLL') {
          jumpToPage(currentPage - (preferences.readingMode === 'DOUBLE_PAGE' ? 2 : 1));
        }
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [
    isPrimaryPane,
    shortcutsEnabled,
    handleUndo,
    handleRedo,
    handleFitToWidth,
    handleRotateView,
    handlePrintPdf,
    onUpdatePreferences,
    onToggleBookmark,
    documentRecord.id,
    currentPage,
    preferences.activeTool,
    preferences.readingMode,
    jumpToPage,
  ]);

  const pageDisplayWidth = Math.round(baseWidth * zoom);
  const activeSearchHighlight = hasSearched && searchQuery.trim().length >= 2 ? searchQuery.trim() : undefined;
  const isCurrentBookmarked = bookmarks.some((b) => b.pageIndex === currentPage);
  const usesPenWidth =
    preferences.activeTool === 'PEN' ||
    preferences.activeTool === 'UNDERLINE_STRAIGHT' ||
    preferences.activeTool === 'RECTANGLE_BOX';
  const activeStrokeWidth = usesPenWidth ? preferences.penWidthNorm : preferences.highlighterWidthNorm;
  const widthPresets = usesPenWidth ? [0.0025, 0.0042, 0.0075] : [0.018, 0.028, 0.044];

  const cycleOpacity = () => {
    const levels = [0.3, 0.44, 0.6];
    const idx = levels.findIndex((l) => Math.abs(l - preferences.highlighterAlpha) < 0.07);
    onUpdatePreferences({ highlighterAlpha: levels[(idx + 1) % levels.length] });
  };

  return (
    <div className="reader-shell" style={{ borderLeft: !isPrimaryPane ? '2px solid var(--border)' : undefined }}>
      {/* Reader Top Bar */}
      <div className="reader-topbar">
        <button
          type="button"
          className={`icon-btn ${sidebarOpen ? 'active' : ''}`}
          title="Panel lateral (Páginas, Índice, Buscar, Notas)"
          onClick={() => setSidebarOpen((v) => !v)}
        >
          <PanelLeft size={18} />
        </button>

        {/* Page stepper */}
        <div style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
          <button
            type="button"
            className="icon-btn"
            style={{ width: 28, height: 28 }}
            disabled={currentPage <= 0}
            onClick={() => jumpToPage(currentPage - (preferences.readingMode === 'DOUBLE_PAGE' ? 2 : 1))}
          >
            <ChevronLeft size={16} />
          </button>
          <input
            className="input"
            style={{ width: 52, padding: '4px 6px', textAlign: 'center', fontSize: 12.5 }}
            value={pageInput}
            onChange={(e) => setPageInput(e.target.value.replace(/\D/g, ''))}
            onBlur={() => {
              const p = Number.parseInt(pageInput, 10);
              if (p >= 1 && p <= pageCount) jumpToPage(p - 1, true);
              else setPageInput(String(currentPage + 1));
            }}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                const p = Number.parseInt(pageInput, 10);
                if (p >= 1 && p <= pageCount) jumpToPage(p - 1, true);
              }
            }}
          />
          <span style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>/ {pageCount}</span>
          <button
            type="button"
            className="icon-btn"
            style={{ width: 28, height: 28 }}
            disabled={currentPage >= pageCount - 1}
            onClick={() => jumpToPage(currentPage + (preferences.readingMode === 'DOUBLE_PAGE' ? 2 : 1))}
          >
            <ChevronRight size={16} />
          </button>
        </div>

        <div className="divider-v" />

        {/* Zoom Controls */}
        <button
          type="button"
          className="icon-btn"
          style={{ width: 30, height: 30 }}
          title="Alejar (Ctrl -)"
          onClick={() => setZoom((z) => Math.max(0.45, Number((z - 0.15).toFixed(2))))}
        >
          <ZoomOut size={16} />
        </button>
        <button
          type="button"
          className="btn btn-ghost"
          style={{ padding: '4px 7px', fontSize: 12 }}
          title="Restablecer zoom (Ctrl 0)"
          onClick={() => setZoom(1.0)}
        >
          {Math.round(zoom * 100)}%
        </button>
        <button
          type="button"
          className="icon-btn"
          style={{ width: 30, height: 30 }}
          title="Acercar (Ctrl +)"
          onClick={() => setZoom((z) => Math.min(3.5, Number((z + 0.15).toFixed(2))))}
        >
          <ZoomIn size={16} />
        </button>
        <button
          type="button"
          className="icon-btn"
          style={{ width: 30, height: 30 }}
          title="Ajustar al ancho de la ventana (tecla W)"
          onClick={handleFitToWidth}
        >
          <MoveHorizontal size={16} />
        </button>
        <button
          type="button"
          className={`icon-btn ${viewRotation !== 0 ? 'active' : ''}`}
          style={{ width: 30, height: 30 }}
          title={`Rotar vista 90° (Shift+R)${viewRotation ? ` • actual ${viewRotation}°` : ''}`}
          onClick={handleRotateView}
        >
          <RotateCw size={15} />
        </button>

        <div style={{ flex: 1, minWidth: 8, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', fontSize: 13, fontWeight: 600, textAlign: 'center', color: 'var(--text-muted)' }}>
          {documentRecord.title}
        </div>

        {/* Search */}
        <button
          type="button"
          className={`icon-btn ${sidebarOpen && sideTab === 'SEARCH' ? 'active' : ''}`}
          title="Buscar texto en el PDF (Ctrl+F)"
          onClick={() => {
            setSidebarOpen(true);
            setSideTab('SEARCH');
          }}
        >
          <Search size={17} />
        </button>

        {/* Read Aloud (TTS) */}
        <button
          type="button"
          className={`icon-btn ${ttsSnap.isSpeaking ? 'active' : ''}`}
          title="Leer página en voz alta (offline)"
          onClick={handleToggleTts}
        >
          <Headphones size={17} />
        </button>

        {/* Brightness & Eye Comfort */}
        <button
          type="button"
          className="btn"
          style={{ height: 32, padding: '0 10px', fontSize: 12.5, background: 'var(--primary-soft)', color: 'var(--primary)', borderColor: 'transparent' }}
          title="Brillo, filtro cálido, tema y vista"
          onClick={() => setShowComfort((v) => !v)}
        >
          <Sun size={15} /> {Math.round(preferences.brightness * 100)}%
        </button>

        {/* Bookmark */}
        <button
          type="button"
          className={`icon-btn ${isCurrentBookmarked ? 'active' : ''}`}
          title="Guardar / quitar marcador (tecla B)"
          onClick={() => onToggleBookmark(documentRecord.id, currentPage)}
        >
          <Bookmark size={17} fill={isCurrentBookmarked ? 'currentColor' : 'none'} />
        </button>

        {/* Split-View Toggle */}
        {isPrimaryPane && onToggleSplitView && (
          <button
            type="button"
            className={`icon-btn ${isSplitActive ? 'active' : ''}`}
            title="Vista dividida (2 PDFs o 2 páginas lado a lado)"
            onClick={onToggleSplitView}
          >
            <Columns2 size={17} />
          </button>
        )}
        {!isPrimaryPane && onCloseSplitPane && (
          <button type="button" className="icon-btn" title="Cerrar panel dividido" onClick={onCloseSplitPane}>
            <X size={17} />
          </button>
        )}

        {/* Export Menu */}
        <div style={{ position: 'relative' }}>
          <button
            type="button"
            className="icon-btn"
            title="Exportar PDF con anotaciones o resumen de notas"
            onClick={() => setShowExportMenu((v) => !v)}
          >
            <Download size={17} />
          </button>
          {showExportMenu && (
            <div className="popover-card" style={{ width: 265, top: 38, right: 0, padding: 8 }}>
              <button type="button" className="nav-item" onClick={handleExportAnnotatedPdf}>
                <Download size={15} /> Guardar PDF con anotaciones
              </button>
              <button type="button" className="nav-item" onClick={handlePrintPdf}>
                <Printer size={15} /> Imprimir PDF (Ctrl+P)
              </button>
              <button type="button" className="nav-item" onClick={handleExportSummary}>
                <FileText size={15} /> Exportar resumen de notas (.md)
              </button>
              <button type="button" className="nav-item" onClick={handleExportAnkiCsv}>
                <Layers size={15} /> Exportar Flashcards Anki (.csv)
              </button>
            </div>
          )}
        </div>

        {isPrimaryPane && (
          <button
            type="button"
            className="icon-btn"
            title="Pantalla completa (F11)"
            onClick={() => window.lumenApi.toggleFullscreen()}
          >
            <Maximize2 size={16} />
          </button>
        )}
      </div>

      {/* Dedicated Annotation Studio Bar */}
      <div className="reader-annotbar">
        {(
          [
            ['TEXT_SELECT', 'Seleccionar (V)', MousePointer],
            ['HIGHLIGHTER_FREE', 'Resaltar (H)', Highlighter],
            ['HIGHLIGHTER_STRAIGHT', 'Recto (S)', Minus],
            ['UNDERLINE_STRAIGHT', 'Subrayar (U)', Underline],
            ['RECTANGLE_BOX', 'Recuadro (R)', Square],
            ['PEN', 'Lápiz (P)', Pen],
            ['ERASER', 'Borrador (E)', Eraser],
            ['STICKY_NOTE', 'Nota (N)', StickyNoteIcon],
            ['TEXT_BOX', 'Texto (T)', Type],
            ['SIGNATURE', 'Firma (G)', PenTool],
          ] as Array<[AnnotationTool, string, React.FC<{ size?: number }>]>
        ).map(([toolId, title, IconComp]) => (
          <button
            key={toolId}
            type="button"
            className={`chip ${preferences.activeTool === toolId ? 'active' : ''}`}
            title={title}
            onClick={() => {
              onUpdatePreferences({ activeTool: toolId });
              if (toolId === 'SIGNATURE' && !savedSignature) {
                setShowSignatureModal(true);
              }
            }}
          >
            <IconComp size={14} />
            <span>{title.split(' (')[0]}</span>
          </button>
        ))}

        {preferences.activeTool === 'SIGNATURE' && (
          <button
            type="button"
            className="btn"
            style={{ height: 27, padding: '0 9px', fontSize: 11.5 }}
            onClick={() => setShowSignatureModal(true)}
          >
            {savedSignature ? 'Editar firma' : 'Crear firma'}
          </button>
        )}

        <div className="divider-v" />

        {/* 7 Instant Colors (Shortcuts 1–7) */}
        {LUMEN_MARKER_COLORS.map((c) => (
          <button
            key={c.name}
            type="button"
            className={`swatch ${
              preferences.activeColorArgb === c.argb && preferences.activeTool !== 'ERASER' ? 'active' : ''
            }`}
            title={`${c.name} (tecla ${c.shortcut})`}
            style={{ background: c.hex }}
            onClick={() =>
              onUpdatePreferences({
                activeColorArgb: c.argb,
                activeTool:
                  preferences.activeTool === 'TEXT_SELECT' || preferences.activeTool === 'ERASER'
                    ? 'HIGHLIGHTER_FREE'
                    : preferences.activeTool,
              })
            }
          />
        ))}

        <div className="divider-v" />

        {/* 3 Stroke Thickness presets */}
        {widthPresets.map((w, i) => {
          const active = Math.abs(activeStrokeWidth - w) < (usesPenWidth ? 0.001 : 0.006);
          const dotPx = 7 + i * 4;
          return (
            <button
              key={w}
              type="button"
              className={`icon-btn ${active ? 'active' : ''}`}
              style={{ width: 28, height: 28 }}
              title={i === 0 ? 'Grosor fino' : i === 1 ? 'Grosor medio' : 'Grosor grueso'}
              onClick={() =>
                onUpdatePreferences(usesPenWidth ? { penWidthNorm: w } : { highlighterWidthNorm: w })
              }
            >
              <span
                style={{
                  width: dotPx,
                  height: dotPx,
                  borderRadius: 99,
                  background: argbToHex(preferences.activeColorArgb),
                  border: '1px solid rgba(0,0,0,0.3)',
                }}
              />
            </button>
          );
        })}

        {/* Opacity cycle */}
        <button
          type="button"
          className="chip"
          style={{ padding: '4px 9px' }}
          title="Cambiar opacidad del resaltador"
          onClick={cycleOpacity}
        >
          <Droplets size={13} /> {Math.round(preferences.highlighterAlpha * 100)}%
        </button>

        <div className="divider-v" />

        <button type="button" className="icon-btn" style={{ width: 30, height: 30 }} disabled={undoStack.length === 0} title="Deshacer (Ctrl+Z)" onClick={handleUndo}>
          <Undo2 size={16} />
        </button>
        <button type="button" className="icon-btn" style={{ width: 30, height: 30 }} disabled={redoStack.length === 0} title="Rehacer (Ctrl+Y)" onClick={handleRedo}>
          <Redo2 size={16} />
        </button>
        <button
          type="button"
          className="icon-btn"
          style={{ width: 30, height: 30, color: 'var(--danger)' }}
          title="Limpiar marcas de esta página"
          onClick={handleClearCurrentPage}
        >
          <Trash2 size={15} />
        </button>
      </div>

      {/* Main Reader Body: Collapsible Left Panel + PDF Viewport */}
      <div className="reader-body">
        {sidebarOpen && (
          <aside className="reader-sidepanel">
            <div style={{ display: 'flex', borderBottom: '1px solid var(--border)', padding: '6px 6px 0' }}>
              {(
                [
                  ['PAGES', 'Págs'],
                  ['TOC', 'Índice'],
                  ['SEARCH', 'Buscar'],
                  ['BOOKMARKS', 'Marcas'],
                  ['ANNOTATIONS', 'Notas'],
                ] as Array<[SideTab, string]>
              ).map(([id, label]) => (
                <button
                  key={id}
                  type="button"
                  onClick={() => setSideTab(id)}
                  style={{
                    flex: 1,
                    padding: '8px 2px',
                    border: 'none',
                    borderBottom: sideTab === id ? '2px solid var(--primary)' : '2px solid transparent',
                    background: 'transparent',
                    color: sideTab === id ? 'var(--primary)' : 'var(--text-muted)',
                    fontSize: 12,
                    fontWeight: 600,
                    cursor: 'pointer',
                  }}
                >
                  {label}
                </button>
              ))}
            </div>

            <div style={{ flex: 1, overflowY: 'auto', padding: 12 }}>
              {/* Pages Thumbnails */}
              {sideTab === 'PAGES' && (
                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
                  {Array.from({ length: pageCount }, (_, i) => {
                    const isCur = i === currentPage;
                    const hasMarks = (strokesByPage.get(i)?.length || 0) + (notesByPage.get(i)?.length || 0) > 0;
                    return (
                      <div
                        key={i}
                        onClick={() => jumpToPage(i, true)}
                        style={{
                          borderRadius: 10,
                          overflow: 'hidden',
                          border: isCur ? '2px solid var(--primary)' : '1px solid var(--border)',
                          background: 'var(--surface-2)',
                          cursor: 'pointer',
                          textAlign: 'center',
                        }}
                      >
                        <div style={{ aspectRatio: '0.75', background: '#fff', position: 'relative' }}>
                          {thumbs[i] && <img src={thumbs[i]} alt="" style={{ width: '100%', height: '100%', objectFit: 'cover' }} />}
                          {hasMarks && (
                            <span
                              style={{
                                position: 'absolute',
                                bottom: 4,
                                right: 4,
                                width: 9,
                                height: 9,
                                borderRadius: 99,
                                background: '#FFD600',
                              }}
                            />
                          )}
                        </div>
                        <div style={{ fontSize: 11.5, padding: '4px 0', fontWeight: isCur ? 700 : 500, color: isCur ? 'var(--primary)' : 'var(--text)' }}>
                          {i + 1}
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}

              {/* Table of Contents */}
              {sideTab === 'TOC' &&
                (tocItems.length === 0 ? (
                  <div style={{ fontSize: 13, color: 'var(--text-muted)', padding: 16, textAlign: 'center' }}>
                    <ListTree size={28} style={{ opacity: 0.45, marginBottom: 8 }} />
                    <div>Este PDF no incluye índice de capítulos integrado.</div>
                  </div>
                ) : (
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 5 }}>
                    {tocItems.map((item, idx) => (
                      <button
                        key={`${item.title}-${idx}`}
                        type="button"
                        className={`nav-item ${item.pageIndex === currentPage ? 'active' : ''}`}
                        style={{ paddingLeft: 10 + item.depth * 14, justifyContent: 'space-between' }}
                        onClick={() => jumpToPage(item.pageIndex, true)}
                      >
                        <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                          {item.title}
                        </span>
                        <span style={{ fontSize: 11, color: 'var(--primary)', flexShrink: 0 }}>
                          {item.pageIndex + 1}
                        </span>
                      </button>
                    ))}
                  </div>
                ))}

              {/* Full-Text Search */}
              {sideTab === 'SEARCH' && (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <input
                      className="input"
                      value={searchQuery}
                      onChange={(e) => setSearchQuery(e.target.value)}
                      placeholder="Buscar palabra o frase..."
                      onKeyDown={(e) => {
                        if (e.key === 'Enter') handleExecuteSearch();
                        if (e.key === 'Escape') handleClearSearch();
                      }}
                    />
                    {searchQuery && (
                      <button
                        type="button"
                        className="icon-btn"
                        style={{ width: 34, height: 34 }}
                        title="Limpiar búsqueda"
                        onClick={handleClearSearch}
                      >
                        <X size={15} />
                      </button>
                    )}
                    <button
                      type="button"
                      className="btn btn-primary"
                      disabled={searchQuery.trim().length < 2 || isSearching}
                      onClick={handleExecuteSearch}
                    >
                      Ir
                    </button>
                  </div>
                  {isSearching && (
                    <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                      Buscando ({Math.round(searchProgress * 100)}%)...
                    </div>
                  )}
                  {searchResults.length > 0 && (
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 6 }}>
                      <span style={{ fontSize: 12, color: 'var(--primary)', fontWeight: 600 }}>
                        {activeSearchIdx + 1} / {searchResults.length} páginas
                      </span>
                      <div style={{ display: 'flex', gap: 4 }}>
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ width: 26, height: 26 }}
                          title="Coincidencia anterior"
                          onClick={() => handleStepSearch(-1)}
                        >
                          <ChevronLeft size={15} />
                        </button>
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ width: 26, height: 26 }}
                          title="Siguiente coincidencia"
                          onClick={() => handleStepSearch(1)}
                        >
                          <ChevronRight size={15} />
                        </button>
                      </div>
                    </div>
                  )}
                  {searchResults.map((r, idx) => (
                    <div
                      key={r.pageIndex}
                      onClick={() => {
                        setActiveSearchIdx(idx);
                        jumpToPage(r.pageIndex, true);
                      }}
                      style={{
                        padding: 10,
                        borderRadius: 10,
                        background: 'var(--surface-2)',
                        border: idx === activeSearchIdx ? '1px solid var(--primary)' : '1px solid transparent',
                        cursor: 'pointer',
                      }}
                    >
                      <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 12, fontWeight: 700, color: 'var(--primary)', marginBottom: 3 }}>
                        <span>Página {r.pageIndex + 1}</span>
                        <span>{r.matchCount}x</span>
                      </div>
                      <div style={{ fontSize: 12, color: 'var(--text)', lineHeight: 1.4 }}>{r.snippet}</div>
                    </div>
                  ))}
                  {hasSearched && !isSearching && searchResults.length === 0 && (
                    <div style={{ fontSize: 12.5, color: 'var(--text-muted)', textAlign: 'center', padding: 16 }}>
                      Sin resultados para &ldquo;{searchQuery}&rdquo;.
                    </div>
                  )}
                </div>
              )}

              {/* Bookmarks */}
              {sideTab === 'BOOKMARKS' &&
                (bookmarks.length === 0 ? (
                  <div style={{ fontSize: 12.5, color: 'var(--text-muted)', textAlign: 'center', padding: 20 }}>
                    No hay marcadores guardados. Presioná <strong>B</strong> o tocá el ícono de marcador.
                  </div>
                ) : (
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 7 }}>
                    {[...bookmarks]
                      .sort((a, b) => a.pageIndex - b.pageIndex)
                      .map((bm) => (
                        <div
                          key={bm.id}
                          style={{
                            padding: '9px 10px',
                            borderRadius: 10,
                            background: 'var(--surface-2)',
                            display: 'flex',
                            alignItems: 'center',
                            gap: 8,
                          }}
                        >
                          {editingBmPage === bm.pageIndex ? (
                            <input
                              className="input"
                              autoFocus
                              style={{ padding: '4px 8px', fontSize: 12.5 }}
                              value={editingBmLabel}
                              onChange={(e) => setEditingBmLabel(e.target.value)}
                              onBlur={() => {
                                if (editingBmLabel.trim()) onRenameBookmark(documentRecord.id, bm.pageIndex, editingBmLabel.trim());
                                setEditingBmPage(null);
                              }}
                              onKeyDown={(e) => {
                                if (e.key === 'Enter') {
                                  if (editingBmLabel.trim()) onRenameBookmark(documentRecord.id, bm.pageIndex, editingBmLabel.trim());
                                  setEditingBmPage(null);
                                }
                              }}
                            />
                          ) : (
                            <div style={{ flex: 1, cursor: 'pointer' }} onClick={() => jumpToPage(bm.pageIndex, true)}>
                              <div style={{ fontSize: 13, fontWeight: 600 }}>{bm.label}</div>
                              <div style={{ fontSize: 11.5, color: 'var(--text-muted)' }}>Página {bm.pageIndex + 1}</div>
                            </div>
                          )}
                          <button
                            type="button"
                            className="icon-btn"
                            style={{ width: 26, height: 26 }}
                            onClick={() => {
                              setEditingBmPage(bm.pageIndex);
                              setEditingBmLabel(bm.label);
                            }}
                          >
                            <Pen size={13} />
                          </button>
                          <button
                            type="button"
                            className="icon-btn"
                            style={{ width: 26, height: 26, color: 'var(--danger)' }}
                            onClick={() => onDeleteBookmark(documentRecord.id, bm.pageIndex)}
                          >
                            <Trash2 size={13} />
                          </button>
                        </div>
                      ))}
                  </div>
                ))}

              {/* Annotations & Color Filter */}
              {sideTab === 'ANNOTATIONS' && (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexWrap: 'wrap' }}>
                    <button
                      type="button"
                      className={`chip ${colorFilter === null ? 'active' : ''}`}
                      style={{ padding: '3px 8px', fontSize: 11.5 }}
                      onClick={() => setColorFilter(null)}
                    >
                      Todos
                    </button>
                    {LUMEN_MARKER_COLORS.map((c) => (
                      <button
                        key={c.name}
                        type="button"
                        className={`swatch ${colorFilter === c.argb ? 'active' : ''}`}
                        style={{ background: c.hex, width: 18, height: 18 }}
                        title={`Filtrar por ${c.name}`}
                        onClick={() => setColorFilter(colorFilter === c.argb ? null : c.argb)}
                      />
                    ))}
                  </div>

                  <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                    <button type="button" className="btn" style={{ flex: 1, fontSize: 11.8 }} onClick={handleExportSummary}>
                      <FileText size={13} /> Resumen (.md)
                    </button>
                    <button type="button" className="btn" style={{ flex: 1, fontSize: 11.8 }} onClick={handleExportAnkiCsv}>
                      <Layers size={13} /> Anki (.csv)
                    </button>
                    <button
                      type="button"
                      className="btn btn-primary"
                      style={{ width: '100%', fontSize: 11.8 }}
                      disabled={notes.length === 0 && bookmarks.length === 0}
                      onClick={async () => {
                        const deckName = `PDF :: ${documentRecord.title}`;
                        let added = 0;
                        for (const n of notes) {
                          if (!n.content.trim()) continue;
                          await window.lumenApi.ankiCreateCard({
                            deckName,
                            front: `${documentRecord.title} — Página ${n.pageIndex + 1}`,
                            back: n.content.trim(),
                            tags: ['lumenpdf', `pag-${n.pageIndex + 1}`],
                          });
                          added++;
                        }
                        if (added === 0) {
                          for (const bm of bookmarks) {
                            await window.lumenApi.ankiCreateCard({
                              deckName,
                              front: `${documentRecord.title} — Marcador pág. ${bm.pageIndex + 1}`,
                              back: bm.label,
                              tags: ['lumenpdf', 'marcador'],
                            });
                            added++;
                          }
                        }
                        onNotify(`Se crearon ${added} tarjetas en Anki Studio ("${deckName}")`);
                      }}
                    >
                      <Layers size={13} /> Crear mazo en Anki Studio ({notes.length || bookmarks.length})
                    </button>
                  </div>

                  {annotatedPages
                    .filter((ap) => colorFilter === null || ap.colors.includes(colorFilter))
                    .map((ap) => (
                      <div
                        key={ap.pageIndex}
                        onClick={() => jumpToPage(ap.pageIndex, true)}
                        style={{
                          padding: 10,
                          borderRadius: 10,
                          background: 'var(--surface-2)',
                          cursor: 'pointer',
                        }}
                      >
                        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                          <strong style={{ fontSize: 13 }}>Página {ap.pageIndex + 1}</strong>
                          <div style={{ display: 'flex', gap: 4 }}>
                            {ap.colors.slice(0, 5).map((col) => (
                              <span key={col} style={{ width: 10, height: 10, borderRadius: 99, background: argbToHex(col) }} />
                            ))}
                          </div>
                        </div>
                        <div style={{ fontSize: 11.5, color: 'var(--text-muted)', marginTop: 2 }}>
                          {ap.strokeCount} trazos • {ap.noteCount} notas
                        </div>
                        {ap.firstNote && (
                          <div style={{ fontSize: 12, marginTop: 4, fontStyle: 'italic', color: 'var(--text)' }}>
                            &ldquo;{ap.firstNote.slice(0, 80)}&rdquo;
                          </div>
                        )}
                      </div>
                    ))}
                </div>
              )}
            </div>
          </aside>
        )}

        {/* PDF Scroll / Pager Viewport */}
        <div
          ref={viewportRef}
          className={`reader-viewport theme-${preferences.readingTheme}`}
          onScroll={handleViewportScroll}
          onWheel={handleWheel}
        >
          {loading ? (
            <div style={{ margin: 'auto', color: 'var(--text-muted)', fontSize: 14 }}>Cargando PDF...</div>
          ) : needsPassword ? (
            <div
              className="modal-card"
              style={{ margin: 'auto', maxWidth: 420, textAlign: 'center' }}
            >
              <Lock size={34} color="var(--primary)" style={{ marginBottom: 8 }} />
              <h3 style={{ margin: '0 0 6px' }}>PDF protegido con contraseña</h3>
              <p style={{ margin: '0 0 14px', fontSize: 13, color: 'var(--text-muted)' }}>
                Ingresá la contraseña para desbloquear y leer <strong>{documentRecord.title}</strong>.
              </p>
              <input
                className="input"
                type="password"
                autoFocus
                value={pdfPassword}
                onChange={(e) => setPdfPassword(e.target.value)}
                placeholder="Contraseña del documento"
                onKeyDown={(e) => {
                  if (e.key === 'Enter' && pdfPassword) {
                    setSubmittedPassword(pdfPassword);
                  }
                }}
              />
              {passwordError && (
                <div style={{ color: 'var(--danger)', fontSize: 12.5, marginTop: 8 }}>{passwordError}</div>
              )}
              <button
                type="button"
                className="btn btn-primary"
                style={{ marginTop: 14, width: '100%' }}
                disabled={!pdfPassword}
                onClick={() => setSubmittedPassword(pdfPassword)}
              >
                Desbloquear PDF
              </button>
            </div>
          ) : errorMsg ? (
            <div style={{ margin: 'auto', color: 'var(--danger)', maxWidth: 420, textAlign: 'center' }}>
              {errorMsg}
            </div>
          ) : pdfDoc ? (
            preferences.readingMode === 'VERTICAL_SCROLL' ? (
              Array.from({ length: pageCount }, (_, i) => (
                <PdfPageSurface
                  key={i}
                  pdfDoc={pdfDoc}
                  pageIndex={i}
                  displayWidth={pageDisplayWidth}
                  cropScale={preferences.cropMarginsEnabled ? cropScale : 1}
                  rotation={viewRotation}
                  readingTheme={preferences.readingTheme}
                  activeTool={preferences.activeTool}
                  activeColorArgb={preferences.activeColorArgb}
                  activeStrokeWidthNorm={activeStrokeWidth}
                  activeHighlighterAlpha={preferences.highlighterAlpha}
                  strokes={strokesByPage.get(i) || []}
                  notes={notesByPage.get(i) || []}
                  searchQuery={activeSearchHighlight}
                  onCommitStroke={handleCommitStroke}
                  onEraseAt={handleEraseAt}
                  onCreateNoteAt={(p, nx, ny, initialText, kind = 'PIN') => {
                    setNoteDraft({ pageIndex: p, normX: nx, normY: ny, initialText, kind });
                    setNoteText(initialText || '');
                    setNoteColor(preferences.activeColorArgb);
                  }}
                  onStampSignatureAt={handleStampSignatureAt}
                  onClickNote={(n) => {
                    setNoteDraft({
                      pageIndex: n.pageIndex,
                      normX: n.normX,
                      normY: n.normY,
                      existing: n,
                      kind: n.kind === 'TEXT' ? 'TEXT' : 'PIN',
                    });
                    setNoteText(n.content);
                    setNoteColor(n.colorArgb);
                  }}
                  onCopiedText={() => onNotify('Texto copiado al portapapeles')}
                  registerPageEl={registerPageEl}
                />
              ))
            ) : preferences.readingMode === 'SINGLE_PAGE' ? (
              <PdfPageSurface
                key={currentPage}
                pdfDoc={pdfDoc}
                pageIndex={currentPage}
                displayWidth={pageDisplayWidth}
                cropScale={preferences.cropMarginsEnabled ? cropScale : 1}
                rotation={viewRotation}
                readingTheme={preferences.readingTheme}
                activeTool={preferences.activeTool}
                activeColorArgb={preferences.activeColorArgb}
                activeStrokeWidthNorm={activeStrokeWidth}
                activeHighlighterAlpha={preferences.highlighterAlpha}
                strokes={strokesByPage.get(currentPage) || []}
                notes={notesByPage.get(currentPage) || []}
                searchQuery={activeSearchHighlight}
                onCommitStroke={handleCommitStroke}
                onEraseAt={handleEraseAt}
                onCreateNoteAt={(p, nx, ny, initialText, kind = 'PIN') => {
                  setNoteDraft({ pageIndex: p, normX: nx, normY: ny, initialText, kind });
                  setNoteText(initialText || '');
                  setNoteColor(preferences.activeColorArgb);
                }}
                onStampSignatureAt={handleStampSignatureAt}
                onClickNote={(n) => {
                  setNoteDraft({
                    pageIndex: n.pageIndex,
                    normX: n.normX,
                    normY: n.normY,
                    existing: n,
                    kind: n.kind === 'TEXT' ? 'TEXT' : 'PIN',
                  });
                  setNoteText(n.content);
                  setNoteColor(n.colorArgb);
                }}
                onCopiedText={() => onNotify('Texto copiado al portapapeles')}
              />
            ) : (
              /* Double Page Spread (Open Book!) */
              <div style={{ display: 'flex', gap: 14, alignItems: 'flex-start', justifyContent: 'center' }}>
                {[currentPage, currentPage + 1]
                  .filter((p) => p < pageCount)
                  .map((p) => (
                    <PdfPageSurface
                      key={p}
                      pdfDoc={pdfDoc}
                      pageIndex={p}
                      displayWidth={pageDisplayWidth}
                      cropScale={preferences.cropMarginsEnabled ? cropScale : 1}
                      rotation={viewRotation}
                      readingTheme={preferences.readingTheme}
                      activeTool={preferences.activeTool}
                      activeColorArgb={preferences.activeColorArgb}
                      activeStrokeWidthNorm={activeStrokeWidth}
                      activeHighlighterAlpha={preferences.highlighterAlpha}
                      strokes={strokesByPage.get(p) || []}
                      notes={notesByPage.get(p) || []}
                      searchQuery={activeSearchHighlight}
                      onCommitStroke={handleCommitStroke}
                      onEraseAt={handleEraseAt}
                      onCreateNoteAt={(pg, nx, ny, initialText, kind = 'PIN') => {
                        setNoteDraft({ pageIndex: pg, normX: nx, normY: ny, initialText, kind });
                        setNoteText(initialText || '');
                        setNoteColor(preferences.activeColorArgb);
                      }}
                      onStampSignatureAt={handleStampSignatureAt}
                      onClickNote={(n) => {
                        setNoteDraft({
                          pageIndex: n.pageIndex,
                          normX: n.normX,
                          normY: n.normY,
                          existing: n,
                          kind: n.kind === 'TEXT' ? 'TEXT' : 'PIN',
                        });
                        setNoteText(n.content);
                        setNoteColor(n.colorArgb);
                      }}
                      onCopiedText={() => onNotify('Texto copiado al portapapeles')}
                    />
                  ))}
              </div>
            )
          ) : null}
        </div>

        {/* Floating Pills: Jump Return, TTS Audio Player, Auto-Scroll */}
        <div
          style={{
            position: 'absolute',
            bottom: 18,
            right: 22,
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'flex-end',
            gap: 8,
            zIndex: 25,
          }}
        >
          {jumpReturnPage !== null && (
            <button
              type="button"
              className="floating-pill"
              style={{ background: 'var(--primary)', color: 'var(--primary-fg)', border: 'none', cursor: 'pointer' }}
              onClick={() => {
                const back = jumpReturnPage;
                setJumpReturnPage(null);
                jumpToPage(back, false);
              }}
            >
              <Undo2 size={14} /> Volver a pág. {jumpReturnPage + 1}
            </button>
          )}

          {ttsSnap.isSpeaking && (
            <div className="floating-pill">
              <Headphones size={15} color="var(--primary)" />
              <span>Voz • Pág. {ttsSnap.pageIndex + 1}</span>
              <button type="button" className="icon-btn" style={{ width: 26, height: 26 }} onClick={handleToggleTts}>
                {ttsSnap.isPaused ? <Play size={14} /> : <Pause size={14} />}
              </button>
              <button
                type="button"
                className="btn btn-ghost"
                style={{ padding: '2px 6px', fontSize: 12 }}
                onClick={() => {
                  const rates = [0.85, 1.0, 1.25, 1.5, 1.75];
                  const next = rates[(rates.findIndex((r) => Math.abs(r - preferences.ttsSpeechRate) < 0.08) + 1) % rates.length];
                  onUpdatePreferences({ ttsSpeechRate: next });
                }}
              >
                {preferences.ttsSpeechRate}x
              </button>
              <button type="button" className="icon-btn" style={{ width: 26, height: 26 }} onClick={() => ttsRef.current?.stop()}>
                <Square size={13} />
              </button>
            </div>
          )}

          {isAutoScrolling && (
            <div className="floating-pill">
              <button
                type="button"
                className="icon-btn"
                style={{ width: 24, height: 24 }}
                onClick={() => onUpdatePreferences({ autoScrollSpeedPxPerSec: Math.max(25, preferences.autoScrollSpeedPxPerSec - 20) })}
              >
                <Minus size={14} />
              </button>
              <span>Auto-scroll {Math.round(preferences.autoScrollSpeedPxPerSec)}</span>
              <button
                type="button"
                className="icon-btn"
                style={{ width: 24, height: 24 }}
                onClick={() => onUpdatePreferences({ autoScrollSpeedPxPerSec: Math.min(260, preferences.autoScrollSpeedPxPerSec + 20) })}
              >
                <Plus size={14} />
              </button>
              <button type="button" className="icon-btn" style={{ width: 24, height: 24 }} onClick={() => setIsAutoScrolling(false)}>
                <Square size={13} />
              </button>
            </div>
          )}
        </div>

        {/* Brightness & Comfort Popover */}
        {showComfort && (
          <ComfortPopover
            preferences={preferences}
            isAutoScrolling={isAutoScrolling}
            onUpdate={onUpdatePreferences}
            onApplyProfile={(profile) => {
              onApplyProfile(profile);
              setShowComfort(false);
            }}
            onToggleAutoScroll={() => {
              if (!isAutoScrolling && preferences.readingMode !== 'VERTICAL_SCROLL') {
                onUpdatePreferences({ readingMode: 'VERTICAL_SCROLL' });
              }
              setIsAutoScrolling((v) => !v);
            }}
            onClose={() => setShowComfort(false)}
          />
        )}
      </div>

      {/* Sticky Note / Inline Text Box Modal */}
      {noteDraft && (
        <div className="modal-backdrop" onClick={() => setNoteDraft(null)}>
          <div className="modal-card" style={{ maxWidth: 440 }} onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 10 }}>
              <h3 style={{ margin: 0 }}>
                {noteDraft.kind === 'TEXT'
                  ? noteDraft.existing
                    ? `Texto en PDF — Pág. ${noteDraft.pageIndex + 1}`
                    : `Cuadro de texto — Pág. ${noteDraft.pageIndex + 1}`
                  : noteDraft.existing
                    ? `Nota — Pág. ${noteDraft.pageIndex + 1}`
                    : `Nueva nota — Pág. ${noteDraft.pageIndex + 1}`}
              </h3>
              {noteDraft.existing && (
                <button
                  type="button"
                  className="icon-btn"
                  style={{ color: 'var(--danger)' }}
                  onClick={() => {
                    onDeleteNote(noteDraft.existing!.id);
                    setNoteDraft(null);
                  }}
                >
                  <Trash2 size={17} />
                </button>
              )}
            </div>
            <textarea
              className="input"
              autoFocus
              rows={noteDraft.kind === 'TEXT' ? 3 : 5}
              value={noteText}
              onChange={(e) => setNoteText(e.target.value)}
              placeholder={
                noteDraft.kind === 'TEXT'
                  ? 'Escribí texto directo sobre el documento (formularios, etiquetas, respuestas)...'
                  : 'Escribí tu nota, resumen o recordatorio (usá "::" para dividir Pregunta :: Respuesta en Anki)...'
              }
              style={{ resize: 'vertical' }}
            />
            <div style={{ display: 'flex', gap: 8, margin: '12px 0 16px' }}>
              {LUMEN_MARKER_COLORS.map((c) => (
                <button
                  key={c.name}
                  type="button"
                  className={`swatch ${noteColor === c.argb ? 'active' : ''}`}
                  style={{ background: c.hex, width: 24, height: 24 }}
                  onClick={() => setNoteColor(c.argb)}
                />
              ))}
            </div>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
              <button type="button" className="btn" onClick={() => setNoteDraft(null)}>
                Cancelar
              </button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={!noteText.trim()}
                onClick={() => {
                  const now = Date.now();
                  onSaveNote({
                    id: noteDraft.existing?.id || crypto.randomUUID(),
                    documentId: documentRecord.id,
                    pageIndex: noteDraft.pageIndex,
                    normX: noteDraft.existing?.normX ?? noteDraft.normX,
                    normY: noteDraft.existing?.normY ?? noteDraft.normY,
                    colorArgb: noteColor,
                    content: noteText.trim(),
                    kind: noteDraft.kind,
                    createdAt: noteDraft.existing?.createdAt ?? now,
                    updatedAt: now,
                  });
                  setNoteDraft(null);
                }}
              >
                {noteDraft.kind === 'TEXT' ? 'Colocar texto' : 'Guardar nota'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Saved Signature Pad Modal */}
      {showSignatureModal && (
        <SignaturePadModal
          existingSignature={savedSignature}
          onSave={(sig) => {
            onSaveSignature(sig);
            setShowSignatureModal(false);
            if (pendingSignatureSpot) {
              stampSignatureNow(sig, pendingSignatureSpot.pageIndex, pendingSignatureSpot.normX, pendingSignatureSpot.normY);
              setPendingSignatureSpot(null);
            } else {
              onNotify('Firma guardada. Hacé clic en cualquier lugar del PDF para estamparla.');
            }
          }}
          onDelete={() => {
            onSaveSignature(null);
            onNotify('Firma eliminada');
          }}
          onClose={() => {
            setShowSignatureModal(false);
            setPendingSignatureSpot(null);
          }}
        />
      )}

      {/* Export Progress Modal */}
      {isExporting && (
        <div className="modal-backdrop">
          <div className="modal-card" style={{ maxWidth: 400, textAlign: 'center' }}>
            <h3 style={{ marginTop: 0 }}>Exportando PDF vectorial...</h3>
            <p style={{ fontSize: 13, color: 'var(--text-muted)' }}>
              Grabando tus resaltados, recuadros y notas ({Math.round(exportProgress * 100)}%)
            </p>
            <div className="progress-track" style={{ height: 7 }}>
              <div className="progress-fill" style={{ width: `${Math.round(exportProgress * 100)}%` }} />
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
