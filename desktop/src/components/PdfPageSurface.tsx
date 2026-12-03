import React, { useEffect, useRef, useState } from 'react';
import type { PDFDocumentProxy } from 'pdfjs-dist';
import { TextLayer } from 'pdfjs-dist';
import { Copy, StickyNote as StickyNoteIcon, Underline } from 'lucide-react';
import {
  AnnotationStroke,
  AnnotationTool,
  LUMEN_MARKER_COLORS,
  NormalizedPoint,
  ReadingTheme,
  StickyNote,
} from '../types/lumen';
import {
  argbToHex,
  argbToRgba,
  findSearchMatchRanges,
  normalizeRectPoints,
  PageRotationDegrees,
  rotatePointPageToView,
  rotatePointViewToPage,
  snapStraightLine,
} from '../utils/geometry';

interface SelectionBox {
  text: string;
  anchorX: number;
  anchorY: number;
  lineRects: Array<{ x1: number; x2: number; yMid: number; yBottom: number; heightNorm: number }>;
}

interface PdfPageSurfaceProps {
  pdfDoc: PDFDocumentProxy;
  pageIndex: number;
  displayWidth: number;
  cropScale: number;
  rotation?: PageRotationDegrees;
  readingTheme: ReadingTheme;
  activeTool: AnnotationTool;
  activeColorArgb: number;
  activeStrokeWidthNorm: number;
  activeHighlighterAlpha: number;
  strokes: AnnotationStroke[];
  notes: StickyNote[];
  searchQuery?: string;
  onCommitStroke: (
    pageIndex: number,
    points: NormalizedPoint[],
    toolOverride?: AnnotationStroke['tool'],
    colorOverride?: number,
    widthOverride?: number,
  ) => void;
  onEraseAt: (pageIndex: number, normX: number, normY: number) => void;
  onCreateNoteAt: (
    pageIndex: number,
    normX: number,
    normY: number,
    initialText?: string,
    kind?: 'PIN' | 'TEXT',
  ) => void;
  onStampSignatureAt?: (pageIndex: number, normX: number, normY: number) => void;
  onClickNote: (note: StickyNote) => void;
  onCopiedText?: () => void;
  registerPageEl?: (pageIndex: number, el: HTMLDivElement | null) => void;
}

export const PdfPageSurface: React.FC<PdfPageSurfaceProps> = ({
  pdfDoc,
  pageIndex,
  displayWidth,
  cropScale,
  rotation = 0,
  readingTheme,
  activeTool,
  activeColorArgb,
  activeStrokeWidthNorm,
  activeHighlighterAlpha,
  strokes,
  notes,
  searchQuery,
  onCommitStroke,
  onEraseAt,
  onCreateNoteAt,
  onStampSignatureAt,
  onClickNote,
  onCopiedText,
  registerPageEl,
}) => {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const pdfCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const annotCanvasRef = useRef<HTMLCanvasElement | null>(null);
  const textLayerRef = useRef<HTMLDivElement | null>(null);

  const [isVisible, setIsVisible] = useState(pageIndex < 3);
  const [aspectRatio, setAspectRatio] = useState(0.707);
  const [textLayerVersion, setTextLayerVersion] = useState(0);
  const [livePoints, setLivePoints] = useState<NormalizedPoint[]>([]);
  const [selectionBox, setSelectionBox] = useState<SelectionBox | null>(null);
  const isDrawingRef = useRef(false);
  const startPtRef = useRef<NormalizedPoint | null>(null);

  const displayHeight = Math.max(120, Math.round(displayWidth / Math.max(0.4, aspectRatio)));

  useEffect(() => {
    registerPageEl?.(pageIndex, containerRef.current);
    return () => registerPageEl?.(pageIndex, null);
  }, [pageIndex, registerPageEl]);

  // Virtualized visibility observer: renders nearby pages & releases off-screen 20MB canvas bitmaps on long books
  useEffect(() => {
    const el = containerRef.current;
    if (!el) return;
    const obs = new IntersectionObserver(
      (entries) => {
        const entry = entries[0];
        if (!entry) return;
        setIsVisible(entry.isIntersecting);
      },
      { rootMargin: '1600px 0px' },
    );
    obs.observe(el);
    return () => obs.disconnect();
  }, []);

  // Reclaim GPU/RAM canvas bitmap & TextLayer DOM when scrolled far off-screen
  useEffect(() => {
    if (isVisible) return;
    const canvas = pdfCanvasRef.current;
    if (canvas) {
      canvas.width = 1;
      canvas.height = 1;
    }
    const tlDiv = textLayerRef.current;
    if (tlDiv) {
      tlDiv.innerHTML = '';
    }
  }, [isVisible]);

  // Render PDF page bitmap + native selectable text layer
  useEffect(() => {
    if (!isVisible) return;
    let cancelled = false;
    let renderTask: { cancel: () => void; promise: Promise<void> } | null = null;
    let textLayerInstance: TextLayer | null = null;

    (async () => {
      try {
        const page = await pdfDoc.getPage(pageIndex + 1);
        if (cancelled) return;
        const effectiveRot = ((page.rotate || 0) + rotation) % 360;
        const baseVp = page.getViewport({ scale: 1, rotation: effectiveRot });
        const ratio = baseVp.width / Math.max(1, baseVp.height);
        setAspectRatio(ratio);

        const cssW = displayWidth;
        const cssScale = cssW / Math.max(1, baseVp.width);
        const dpr = Math.min(window.devicePixelRatio || 1, 2.25);
        const renderScale = cssScale * dpr * Math.min(1.4, cropScale);
        const renderVp = page.getViewport({ scale: renderScale, rotation: effectiveRot });

        const canvas = pdfCanvasRef.current;
        if (!canvas || cancelled) return;
        canvas.width = Math.max(1, Math.round(renderVp.width));
        canvas.height = Math.max(1, Math.round(renderVp.height));
        const ctx = canvas.getContext('2d');
        if (!ctx) return;
        ctx.fillStyle = '#FFFFFF';
        ctx.fillRect(0, 0, canvas.width, canvas.height);

        renderTask = page.render({ canvasContext: ctx, viewport: renderVp });
        await renderTask.promise;
        if (cancelled) return;

        // Render PDF.js selectable TextLayer cleanly aligned to CSS dimensions
        const tlDiv = textLayerRef.current;
        if (tlDiv) {
          tlDiv.innerHTML = '';
          const textContent = await page.getTextContent();
          if (cancelled) return;
          const cssVp = page.getViewport({ scale: cssScale, rotation: effectiveRot });
          tlDiv.style.setProperty('--scale-factor', String(cssScale));
          textLayerInstance = new TextLayer({
            textContentSource: textContent,
            container: tlDiv,
            viewport: cssVp,
          });
          await textLayerInstance.render();
          if (!cancelled) setTextLayerVersion((v) => v + 1);
        }
      } catch {
        // Render cancelled during fast scroll/zoom
      }
    })();

    return () => {
      cancelled = true;
      try {
        renderTask?.cancel();
      } catch {
        // Ignore cancellation
      }
      try {
        textLayerInstance?.cancel();
      } catch {
        // Ignore cancellation
      }
    };
  }, [pdfDoc, pageIndex, displayWidth, cropScale, rotation, isVisible]);

  // Highlight active Ctrl+F search matches directly on the rendered PDF text layer
  useEffect(() => {
    const tlDiv = textLayerRef.current;
    if (!tlDiv) return;
    const spans = Array.from(tlDiv.querySelectorAll('span'));
    const needle = (searchQuery || '').trim();
    for (const span of spans) {
      const orig = span.dataset.origText ?? span.textContent ?? '';
      if (span.dataset.origText === undefined) {
        span.dataset.origText = orig;
      }
      if (needle.length < 2) {
        if (span.querySelector('mark.lumen-search-match')) {
          span.textContent = orig;
        }
        continue;
      }
      const ranges = findSearchMatchRanges(orig, needle);
      if (ranges.length === 0) {
        if (span.querySelector('mark.lumen-search-match')) {
          span.textContent = orig;
        }
        continue;
      }
      const frag = document.createDocumentFragment();
      let cursor = 0;
      for (const r of ranges) {
        if (r.start > cursor) {
          frag.appendChild(document.createTextNode(orig.slice(cursor, r.start)));
        }
        const mark = document.createElement('mark');
        mark.className = 'lumen-search-match';
        mark.textContent = orig.slice(r.start, r.end);
        frag.appendChild(mark);
        cursor = r.end;
      }
      if (cursor < orig.length) {
        frag.appendChild(document.createTextNode(orig.slice(cursor)));
      }
      span.textContent = '';
      span.appendChild(frag);
    }
  }, [searchQuery, textLayerVersion]);

  // Draw persisted strokes + live drawing preview onto annotation canvas
  useEffect(() => {
    const canvas = annotCanvasRef.current;
    if (!canvas) return;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const w = Math.max(1, Math.round(displayWidth * dpr));
    const h = Math.max(1, Math.round(displayHeight * dpr));
    if (canvas.width !== w || canvas.height !== h) {
      canvas.width = w;
      canvas.height = h;
    }
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.clearRect(0, 0, w, h);

    const drawStroke = (
      pts: NormalizedPoint[],
      tool: AnnotationStroke['tool'],
      colorArgb: number,
      widthNorm: number,
      alpha: number,
    ) => {
      if (!pts.length) return;
      if (tool === 'RECTANGLE_BOX' && pts.length >= 2) {
        const x1 = Math.min(pts[0].x, pts[1].x) * w;
        const y1 = Math.min(pts[0].y, pts[1].y) * h;
        const rw = Math.max(2, (Math.max(pts[0].x, pts[1].x) - Math.min(pts[0].x, pts[1].x)) * w);
        const rh = Math.max(2, (Math.max(pts[0].y, pts[1].y) - Math.min(pts[0].y, pts[1].y)) * h);
        const rad = Math.max(4, Math.min(12, w * 0.008));
        ctx.save();
        ctx.beginPath();
        ctx.roundRect(x1, y1, rw, rh, rad);
        ctx.fillStyle = argbToRgba(colorArgb, Math.max(0.12, Math.min(0.32, alpha * 0.42)));
        ctx.fill();
        ctx.lineWidth = Math.max(2 * dpr, widthNorm * w);
        ctx.strokeStyle = argbToRgba(colorArgb, 0.92);
        ctx.stroke();
        ctx.restore();
        return;
      }

      const isHighlighter = tool === 'HIGHLIGHTER_FREE' || tool === 'HIGHLIGHTER_STRAIGHT';
      const strokePx = Math.max(2 * dpr, widthNorm * w);
      const effectiveAlpha = isHighlighter
        ? readingTheme === 'NIGHT'
          ? Math.max(0.22, Math.min(0.55, alpha * 0.85))
          : Math.max(0.22, Math.min(0.68, alpha))
        : 0.98;

      ctx.save();
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
      ctx.lineWidth = strokePx;
      ctx.strokeStyle = argbToRgba(colorArgb, effectiveAlpha);
      ctx.fillStyle = argbToRgba(colorArgb, effectiveAlpha);

      if (pts.length === 1) {
        ctx.beginPath();
        ctx.arc(pts[0].x * w, pts[0].y * h, strokePx * 0.5, 0, Math.PI * 2);
        ctx.fill();
      } else {
        ctx.beginPath();
        ctx.moveTo(pts[0].x * w, pts[0].y * h);
        for (let i = 1; i < pts.length; i++) {
          const prev = pts[i - 1];
          const curr = pts[i];
          const midX = ((prev.x + curr.x) * 0.5) * w;
          const midY = ((prev.y + curr.y) * 0.5) * h;
          ctx.quadraticCurveTo(prev.x * w, prev.y * h, midX, midY);
        }
        const last = pts[pts.length - 1];
        ctx.lineTo(last.x * w, last.y * h);
        ctx.stroke();
      }
      ctx.restore();
    };

    for (const s of strokes) {
      const viewPts = rotation === 0 ? s.points : s.points.map((pt) => rotatePointPageToView(pt, rotation));
      drawStroke(viewPts, s.tool, s.colorArgb, s.widthNormalized, s.alpha);
    }

    if (
      livePoints.length > 0 &&
      activeTool !== 'TEXT_SELECT' &&
      activeTool !== 'ERASER' &&
      activeTool !== 'STICKY_NOTE' &&
      activeTool !== 'TEXT_BOX' &&
      activeTool !== 'SIGNATURE'
    ) {
      drawStroke(
        livePoints,
        activeTool,
        activeColorArgb,
        activeStrokeWidthNorm,
        activeHighlighterAlpha,
      );
    }
  }, [
    strokes,
    livePoints,
    displayWidth,
    displayHeight,
    rotation,
    readingTheme,
    activeTool,
    activeColorArgb,
    activeStrokeWidthNorm,
    activeHighlighterAlpha,
  ]);

  const toNormalized = (clientX: number, clientY: number): NormalizedPoint | null => {
    const el = annotCanvasRef.current;
    if (!el) return null;
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return null;
    return {
      x: Math.max(0, Math.min(1, (clientX - rect.left) / rect.width)),
      y: Math.max(0, Math.min(1, (clientY - rect.top) / rect.height)),
    };
  };

  const handlePointerDown = (e: React.PointerEvent<HTMLCanvasElement>) => {
    if (activeTool === 'TEXT_SELECT' || e.button !== 0) return;
    const pt = toNormalized(e.clientX, e.clientY);
    if (!pt) return;

    if (activeTool === 'STICKY_NOTE' || activeTool === 'TEXT_BOX') {
      const canonical = rotatePointViewToPage(pt, rotation);
      onCreateNoteAt(pageIndex, canonical.x, canonical.y, undefined, activeTool === 'TEXT_BOX' ? 'TEXT' : 'PIN');
      return;
    }

    if (activeTool === 'SIGNATURE') {
      const canonical = rotatePointViewToPage(pt, rotation);
      onStampSignatureAt?.(pageIndex, canonical.x, canonical.y);
      return;
    }

    e.currentTarget.setPointerCapture(e.pointerId);
    isDrawingRef.current = true;
    startPtRef.current = pt;

    if (activeTool === 'ERASER') {
      const canonical = rotatePointViewToPage(pt, rotation);
      onEraseAt(pageIndex, canonical.x, canonical.y);
    } else {
      setLivePoints([pt]);
    }
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLCanvasElement>) => {
    if (!isDrawingRef.current || activeTool === 'TEXT_SELECT') return;
    const pt = toNormalized(e.clientX, e.clientY);
    if (!pt) return;

    if (activeTool === 'ERASER') {
      const canonical = rotatePointViewToPage(pt, rotation);
      onEraseAt(pageIndex, canonical.x, canonical.y);
      return;
    }
    const start = startPtRef.current || pt;
    if (activeTool === 'HIGHLIGHTER_STRAIGHT' || activeTool === 'UNDERLINE_STRAIGHT') {
      setLivePoints(snapStraightLine(start, pt));
    } else if (activeTool === 'RECTANGLE_BOX') {
      setLivePoints(normalizeRectPoints(start, pt));
    } else {
      setLivePoints((prev) => [...prev, pt]);
    }
  };

  const handlePointerUp = (e: React.PointerEvent<HTMLCanvasElement>) => {
    if (!isDrawingRef.current) return;
    isDrawingRef.current = false;
    try {
      e.currentTarget.releasePointerCapture(e.pointerId);
    } catch {
      // ignore
    }
    if (
      activeTool !== 'ERASER' &&
      activeTool !== 'TEXT_SELECT' &&
      activeTool !== 'STICKY_NOTE' &&
      activeTool !== 'TEXT_BOX' &&
      activeTool !== 'SIGNATURE' &&
      livePoints.length > 0
    ) {
      const canonicalPts =
        rotation === 0 ? livePoints : livePoints.map((p) => rotatePointViewToPage(p, rotation));
      onCommitStroke(pageIndex, canonicalPts);
    }
    setLivePoints([]);
    startPtRef.current = null;
  };

  // Capture text selection in TEXT_SELECT mode for 1-click exact text highlighting!
  const handleTextMouseUp = () => {
    if (activeTool !== 'TEXT_SELECT') return;
    const sel = window.getSelection();
    if (!sel || sel.isCollapsed || !sel.toString().trim()) {
      setSelectionBox(null);
      return;
    }
    const layer = textLayerRef.current;
    if (!layer || !layer.contains(sel.anchorNode)) {
      setSelectionBox(null);
      return;
    }
    const layerRect = layer.getBoundingClientRect();
    if (layerRect.width <= 0 || layerRect.height <= 0) return;

    const range = sel.getRangeAt(0);
    const rects = Array.from(range.getClientRects()).filter((r) => r.width > 2 && r.height > 2);
    if (rects.length === 0) {
      setSelectionBox(null);
      return;
    }

    // Group horizontal client rects by line Y so multi-span lines become one clean highlight bar
    const grouped: Array<{ left: number; right: number; top: number; bottom: number }> = [];
    for (const r of rects) {
      const existing = grouped.find((g) => Math.abs((g.top + g.bottom) / 2 - (r.top + r.bottom) / 2) < 8);
      if (existing) {
        existing.left = Math.min(existing.left, r.left);
        existing.right = Math.max(existing.right, r.right);
        existing.top = Math.min(existing.top, r.top);
        existing.bottom = Math.max(existing.bottom, r.bottom);
      } else {
        grouped.push({ left: r.left, right: r.right, top: r.top, bottom: r.bottom });
      }
    }

    const lineRects = grouped.map((g) => ({
      x1: Math.max(0, Math.min(1, (g.left - layerRect.left) / layerRect.width)),
      x2: Math.max(0, Math.min(1, (g.right - layerRect.left) / layerRect.width)),
      yMid: Math.max(0, Math.min(1, ((g.top + g.bottom) / 2 - layerRect.top) / layerRect.height)),
      yBottom: Math.max(0, Math.min(1, (g.bottom - layerRect.top) / layerRect.height)),
      heightNorm: Math.max(0.014, Math.min(0.055, ((g.bottom - g.top) / layerRect.width) * 1.08)),
    }));

    const first = grouped[0];
    setSelectionBox({
      text: sel.toString().trim(),
      anchorX: Math.max(120, Math.min(displayWidth - 120, (first.left + first.right) / 2 - layerRect.left)),
      anchorY: Math.max(46, first.top - layerRect.top),
      lineRects,
    });
  };

  const applySelectionHighlight = (colorArgb: number, underlineOnly = false) => {
    if (!selectionBox) return;
    for (const line of selectionBox.lineRects) {
      const y = underlineOnly ? line.yBottom : line.yMid;
      const p1 = rotatePointViewToPage({ x: line.x1, y }, rotation);
      const p2 = rotatePointViewToPage({ x: line.x2, y }, rotation);
      onCommitStroke(
        pageIndex,
        [p1, p2],
        underlineOnly ? 'UNDERLINE_STRAIGHT' : 'HIGHLIGHTER_STRAIGHT',
        colorArgb,
        underlineOnly ? 0.0036 : line.heightNorm,
      );
    }
    window.getSelection()?.removeAllRanges();
    setSelectionBox(null);
  };

  const isInteractiveCanvas = activeTool !== 'TEXT_SELECT';
  const blendClass = readingTheme === 'NIGHT' ? 'blend-screen' : 'blend-multiply';

  return (
    <div
      ref={containerRef}
      className={`pdf-page-frame theme-${readingTheme}`}
      style={{ width: displayWidth, height: displayHeight }}
      onMouseLeave={() => {
        if (!isDrawingRef.current && selectionBox && !window.getSelection()?.toString()) {
          setSelectionBox(null);
        }
      }}
    >
      {/* Scaled inner content box (supports smart white-margin auto-crop!) */}
      <div
        style={{
          position: 'relative',
          width: '100%',
          height: '100%',
          transform: cropScale > 1.01 ? `scale(${cropScale})` : undefined,
          transformOrigin: 'center center',
        }}
      >
        <canvas
          ref={pdfCanvasRef}
          className={`pdf-canvas-filter-${readingTheme}`}
          style={{ width: '100%', height: '100%', display: 'block' }}
        />

        <canvas
          ref={annotCanvasRef}
          className={`lumen-annot-canvas ${blendClass} ${isInteractiveCanvas ? 'interactive' : ''} ${
            activeTool === 'ERASER' ? 'eraser' : ''
          }`}
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={handlePointerUp}
        />

        <div
          ref={textLayerRef}
          className={`lumen-text-layer ${activeTool !== 'TEXT_SELECT' ? 'disabled' : ''}`}
          onMouseUp={handleTextMouseUp}
        />

        {/* Sticky Note Pins & Inline Free Text Boxes */}
        {notes.map((note) => {
          const viewPos = rotatePointPageToView({ x: note.normX, y: note.normY }, rotation);
          if (note.kind === 'TEXT') {
            return (
              <button
                key={note.id}
                type="button"
                className="inline-text-box"
                title="Clic para editar o borrar cuadro de texto"
                style={{
                  left: `${viewPos.x * 100}%`,
                  top: `${viewPos.y * 100}%`,
                  borderColor: argbToHex(note.colorArgb),
                }}
                onClick={(e) => {
                  e.stopPropagation();
                  onClickNote(note);
                }}
              >
                {note.content}
              </button>
            );
          }
          return (
            <button
              key={note.id}
              type="button"
              className="note-pin"
              title={note.content}
              style={{
                left: `${viewPos.x * 100}%`,
                top: `${viewPos.y * 100}%`,
                background: argbToHex(note.colorArgb),
              }}
              onClick={(e) => {
                e.stopPropagation();
                onClickNote(note);
              }}
            >
              <StickyNoteIcon size={14} />
            </button>
          );
        })}

        {/* Floating Text-Selection Action Bar */}
        {selectionBox && activeTool === 'TEXT_SELECT' && (
          <div
            className="selection-popup"
            style={{ left: selectionBox.anchorX, top: selectionBox.anchorY }}
            onMouseDown={(e) => e.preventDefault()}
          >
            {LUMEN_MARKER_COLORS.map((c) => (
              <button
                key={c.name}
                type="button"
                className="swatch"
                title={`Resaltar en ${c.name}`}
                style={{ background: c.hex, width: 20, height: 20 }}
                onClick={() => applySelectionHighlight(c.argb, false)}
              />
            ))}
            <div className="divider-v" />
            <button
              type="button"
              className="icon-btn"
              style={{ width: 28, height: 28 }}
              title="Subrayar selección"
              onClick={() => applySelectionHighlight(activeColorArgb, true)}
            >
              <Underline size={15} />
            </button>
            <button
              type="button"
              className="icon-btn"
              style={{ width: 28, height: 28 }}
              title="Copiar texto"
              onClick={() => {
                navigator.clipboard.writeText(selectionBox.text);
                window.getSelection()?.removeAllRanges();
                setSelectionBox(null);
                onCopiedText?.();
              }}
            >
              <Copy size={15} />
            </button>
            <button
              type="button"
              className="icon-btn"
              style={{ width: 28, height: 28 }}
              title="Agregar nota con esta cita"
              onClick={() => {
                const first = selectionBox.lineRects[0];
                const quote = `"${selectionBox.text.slice(0, 140)}"\n\n`;
                const canonical = rotatePointViewToPage(
                  { x: Math.min(0.92, first.x2 + 0.02), y: first.yMid },
                  rotation,
                );
                window.getSelection()?.removeAllRanges();
                setSelectionBox(null);
                onCreateNoteAt(pageIndex, canonical.x, canonical.y, quote);
              }}
            >
              <StickyNoteIcon size={15} />
            </button>
          </div>
        )}
      </div>
    </div>
  );
};
