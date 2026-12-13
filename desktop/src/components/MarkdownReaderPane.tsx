import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Bookmark,
  BookmarkCheck,
  Columns2,
  FileDown,
  Layers,
  ListTree,
  MessageSquarePlus,
  Pause,
  Play,
  RefreshCw,
  Search,
  Sparkles,
  SunMedium,
  Trash2,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import {
  ComfortProfile,
  LUMEN_MARKER_COLORS,
  PdfBookmark,
  PdfDocumentRecord,
  ReaderPreferences,
  StickyNote,
} from '../types/lumen';
import {
  extractAnkiCardsFromMarkdown,
  ExtractedMarkdownCard,
  parseMarkdownDocument,
} from '../utils/markdownEngine';
import { convertMarkdownToPdfBytes } from '../pdf/markdownToPdf';
import { DesktopTtsController, TtsSnapshot } from '../pdf/ttsEngine';
import { ComfortPopover } from './ComfortPopover';

interface MarkdownReaderPaneProps {
  documentRecord: PdfDocumentRecord;
  isPrimaryPane: boolean;
  isSplitActive: boolean;
  shortcutsEnabled?: boolean;
  preferences: ReaderPreferences;
  handoffTargetPage?: number | null;
  notes: StickyNote[];
  bookmarks: PdfBookmark[];
  onUpdatePreferences: (patch: Partial<ReaderPreferences>) => void;
  onApplyProfile: (profile: ComfortProfile) => void;
  onUpdateProgress: (docId: string, currentSection: number, totalSections: number) => void;
  onSaveNote: (note: StickyNote) => void;
  onDeleteNote: (noteId: string) => void;
  onToggleBookmark: (docId: string, sectionIndex: number, customLabel?: string) => void;
  onDeleteBookmark: (docId: string, sectionIndex: number) => void;
  onConvertAndOpenPdf: (pdfBytes: Uint8Array, title: string) => Promise<void>;
  onAnkiCardsCreated?: () => void;
  onToggleSplitView?: () => void;
  onCloseSplitPane?: () => void;
  onNotify: (msg: string) => void;
}

export const MarkdownReaderPane: React.FC<MarkdownReaderPaneProps> = ({
  documentRecord,
  isPrimaryPane,
  isSplitActive,
  shortcutsEnabled = true,
  preferences,
  handoffTargetPage,
  notes,
  bookmarks,
  onUpdatePreferences,
  onApplyProfile,
  onUpdateProgress,
  onSaveNote,
  onDeleteNote,
  onToggleBookmark,
  onDeleteBookmark,
  onConvertAndOpenPdf,
  onAnkiCardsCreated,
  onToggleSplitView,
  onCloseSplitPane,
  onNotify,
}) => {
  const [rawMarkdown, setRawMarkdown] = useState<string>('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [fontSizePx, setFontSizePx] = useState(17);
  const [maxWidthPx, setMaxWidthPx] = useState<740 | 920 | 1160>(820 as 740 | 920 | 1160);
  const [sidebarTab, setSidebarTab] = useState<'TOC' | 'NOTES' | null>('TOC');
  const [showComfort, setShowComfort] = useState(false);
  const [showSearch, setShowSearch] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [currentSection, setCurrentSection] = useState(documentRecord.currentPage || 0);
  const [selectedQuote, setSelectedQuote] = useState('');
  const [newNoteInput, setNewNoteInput] = useState('');
  const [convertingPdf, setConvertingPdf] = useState(false);

  // 1-Click Markdown -> Anki Studio modal state
  const [showAnkiModal, setShowAnkiModal] = useState(false);
  const [ankiDeckName, setAnkiDeckName] = useState(documentRecord.title);
  const [extractedCards, setExtractedCards] = useState<ExtractedMarkdownCard[]>([]);
  const [selectedCardIndices, setSelectedCardIndices] = useState<Set<number>>(new Set());
  const [savingAnki, setSavingAnki] = useState(false);

  // Offline TTS & Auto-scroll
  const [ttsStatus, setTtsStatus] = useState<TtsSnapshot>({
    isSpeaking: false,
    isPaused: false,
    pageIndex: -1,
  });
  const [autoScrolling, setAutoScrolling] = useState(false);

  const viewportRef = useRef<HTMLDivElement | null>(null);
  const articleRef = useRef<HTMLDivElement | null>(null);
  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const ttsRef = useRef<DesktopTtsController | null>(null);
  const taskCheckOverridesRef = useRef<Map<number, boolean>>(new Map());
  const initialScrollRestoredRef = useRef(false);

  const loadFileContent = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const text = await window.lumenApi.readTextFile(documentRecord.filePath);
      setRawMarkdown(text);
    } catch (err) {
      setError((err as Error).message || 'No se pudo leer el archivo Markdown.');
    } finally {
      setLoading(false);
    }
  }, [documentRecord.filePath]);

  useEffect(() => {
    initialScrollRestoredRef.current = false;
    taskCheckOverridesRef.current.clear();
    loadFileContent();
  }, [loadFileContent]);

  const parsed = useMemo(() => parseMarkdownDocument(rawMarkdown), [rawMarkdown]);

  // Report virtual page / section count once parsed
  useEffect(() => {
    if (!loading && !error && parsed.virtualPageCount > 0 && documentRecord.pageCount !== parsed.virtualPageCount) {
      onUpdateProgress(
        documentRecord.id,
        Math.min(currentSection, parsed.virtualPageCount - 1),
        parsed.virtualPageCount,
      );
    }
  }, [loading, error, parsed.virtualPageCount, documentRecord.id, documentRecord.pageCount]);

  // Restore saved section / scroll position on open or Wi-Fi Handoff
  const scrollToSection = useCallback(
    (sectionIdx: number) => {
      const vp = viewportRef.current;
      if (!vp) return;
      const clamped = Math.max(0, Math.min(parsed.virtualPageCount - 1, sectionIdx));
      setCurrentSection(clamped);
      const heading = parsed.headings[clamped];
      if (heading) {
        const el = vp.querySelector<HTMLElement>(`#${CSS.escape(heading.id)}`);
        if (el) {
          el.scrollIntoView({ behavior: 'smooth', block: 'start' });
          return;
        }
      }
      if (parsed.virtualPageCount > 1) {
        const frac = clamped / (parsed.virtualPageCount - 1);
        vp.scrollTo({ top: frac * Math.max(0, vp.scrollHeight - vp.clientHeight), behavior: 'smooth' });
      }
    },
    [parsed.headings, parsed.virtualPageCount],
  );

  useEffect(() => {
    if (loading || error || initialScrollRestoredRef.current) return;
    initialScrollRestoredRef.current = true;
    const target = typeof handoffTargetPage === 'number' ? handoffTargetPage : documentRecord.currentPage;
    if (target > 0) {
      window.setTimeout(() => scrollToSection(target), 60);
    }
  }, [loading, error, handoffTargetPage, documentRecord.currentPage, scrollToSection]);

  useEffect(() => {
    if (typeof handoffTargetPage === 'number' && initialScrollRestoredRef.current) {
      scrollToSection(handoffTargetPage);
    }
  }, [handoffTargetPage, scrollToSection]);

  // Setup Offline TTS Controller
  useEffect(() => {
    const ctrl = new DesktopTtsController(
      (st) => setTtsStatus(st),
      (finishedIdx) => {
        const nextIdx = finishedIdx + 1;
        if (nextIdx < parsed.sectionsPlainText.length) {
          scrollToSection(nextIdx);
          ctrl.speakPage(nextIdx, parsed.sectionsPlainText[nextIdx]);
        } else {
          ctrl.stop();
          onNotify('Lectura en voz alta finalizada');
        }
      },
    );
    ctrl.setRate(preferences.ttsSpeechRate);
    ttsRef.current = ctrl;
    return () => ctrl.stop();
  }, [parsed.sectionsPlainText]);

  useEffect(() => {
    ttsRef.current?.setRate(preferences.ttsSpeechRate);
  }, [preferences.ttsSpeechRate]);

  // Smooth Auto-scroll loop
  useEffect(() => {
    if (!autoScrolling) return;
    let last = performance.now();
    let rafId = 0;
    const step = (now: number) => {
      const dt = (now - last) / 1000;
      last = now;
      const vp = viewportRef.current;
      if (vp) {
        vp.scrollTop += preferences.autoScrollSpeedPxPerSec * dt;
        if (vp.scrollTop + vp.clientHeight >= vp.scrollHeight - 2) {
          setAutoScrolling(false);
          return;
        }
      }
      rafId = requestAnimationFrame(step);
    };
    rafId = requestAnimationFrame(step);
    return () => cancelAnimationFrame(rafId);
  }, [autoScrolling, preferences.autoScrollSpeedPxPerSec]);

  // Keyboard shortcuts (Ctrl+F search, Ctrl+ +/- font zoom, B bookmark)
  useEffect(() => {
    if (!shortcutsEnabled) return;
    const onKey = (e: KeyboardEvent) => {
      const target = e.target as HTMLElement | null;
      const tag = target?.tagName;
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target?.isContentEditable) {
        if (e.key === 'Escape' && showSearch) {
          setShowSearch(false);
        }
        return;
      }
      if (document.querySelector('.modal-backdrop')) return;

      if (e.ctrlKey && e.key.toLowerCase() === 'f') {
        e.preventDefault();
        setShowSearch(true);
        window.setTimeout(() => searchInputRef.current?.focus(), 30);
      } else if (e.ctrlKey && (e.key === '+' || e.key === '=')) {
        e.preventDefault();
        setFontSizePx((s) => Math.min(28, s + 1));
      } else if (e.ctrlKey && e.key === '-') {
        e.preventDefault();
        setFontSizePx((s) => Math.max(13, s - 1));
      } else if (e.ctrlKey && e.key === '0') {
        e.preventDefault();
        setFontSizePx(17);
      } else if (!e.ctrlKey && !e.altKey && e.key.toLowerCase() === 'b') {
        e.preventDefault();
        const label = parsed.headings[currentSection]?.text || `Sección ${currentSection + 1}`;
        onToggleBookmark(documentRecord.id, currentSection, label);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [shortcutsEnabled, showSearch, currentSection, parsed.headings, documentRecord.id, onToggleBookmark]);

  // Re-apply interactive task checkbox states after HTML render
  useEffect(() => {
    const root = articleRef.current;
    if (!root) return;
    taskCheckOverridesRef.current.forEach((checked, idx) => {
      const box = root.querySelector<HTMLInputElement>(`input.md-task-checkbox[data-task-idx="${idx}"]`);
      if (box) box.checked = checked;
    });
  }, [parsed.html]);

  // Track active section while scrolling
  const handleScroll = useCallback(() => {
    const vp = viewportRef.current;
    if (!vp) return;
    let nextSec = 0;
    if (parsed.headings.length > 0) {
      const vpTop = vp.getBoundingClientRect().top + 110;
      for (let idx = 0; idx < parsed.headings.length; idx++) {
        const el = vp.querySelector<HTMLElement>(`#${CSS.escape(parsed.headings[idx].id)}`);
        if (el && el.getBoundingClientRect().top <= vpTop) {
          nextSec = idx;
        }
      }
    } else if (parsed.virtualPageCount > 1) {
      const maxScroll = Math.max(1, vp.scrollHeight - vp.clientHeight);
      nextSec = Math.min(
        parsed.virtualPageCount - 1,
        Math.floor((vp.scrollTop / maxScroll) * parsed.virtualPageCount),
      );
    }
    if (nextSec !== currentSection) {
      setCurrentSection(nextSec);
      onUpdateProgress(documentRecord.id, nextSec, parsed.virtualPageCount);
    }
  }, [parsed.headings, parsed.virtualPageCount, currentSection, documentRecord.id, onUpdateProgress]);

  // Delegated click handlers inside rendered Markdown (Copy Code, External Links, Anchors, Checkboxes)
  const handleArticleClick = useCallback(
    (e: React.MouseEvent<HTMLDivElement>) => {
      const target = e.target as HTMLElement | null;
      if (!target) return;

      const copyBtn = target.closest<HTMLButtonElement>('.md-copy-code-btn');
      if (copyBtn) {
        const codeId = copyBtn.getAttribute('data-copy-target');
        const codeEl = codeId ? articleRef.current?.querySelector(`#${CSS.escape(codeId)}`) : null;
        if (codeEl?.textContent) {
          navigator.clipboard?.writeText(codeEl.textContent).catch(() => {});
          copyBtn.textContent = '¡Copiado!';
          window.setTimeout(() => {
            copyBtn.textContent = 'Copiar';
          }, 1400);
          onNotify('Código copiado al portapapeles');
        }
        return;
      }

      if (target instanceof HTMLInputElement && target.classList.contains('md-task-checkbox')) {
        const idx = Number(target.getAttribute('data-task-idx'));
        if (!Number.isNaN(idx)) {
          taskCheckOverridesRef.current.set(idx, target.checked);
        }
        return;
      }

      const link = target.closest<HTMLAnchorElement>('a.md-link');
      if (link) {
        e.preventDefault();
        const href = link.getAttribute('href') || '';
        if (href.startsWith('#')) {
          const slug = href.slice(1).toLowerCase();
          const matchHeading = parsed.headings.find(
            (h) =>
              h.id.toLowerCase() === slug ||
              h.text.toLowerCase().replace(/[^a-z0-9]+/g, '-') === slug,
          );
          if (matchHeading) scrollToSection(matchHeading.index);
        } else if (href.startsWith('https://') || href.startsWith('http://')) {
          window.lumenApi.openExternal(href);
        }
      }
    },
    [parsed.headings, scrollToSection, onNotify],
  );

  // Capture text selection for instant quote notes or Anki card creation
  const handleMouseUp = useCallback(() => {
    const sel = window.getSelection()?.toString().trim() || '';
    setSelectedQuote(sel.length >= 3 ? sel.slice(0, 600) : '');
  }, []);

  const searchMatches = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (q.length < 2) return [];
    const results: Array<{ sectionIndex: number; title: string; snippet: string }> = [];
    parsed.sectionsPlainText.forEach((secText, idx) => {
      const pos = secText.toLowerCase().indexOf(q);
      if (pos >= 0) {
        const start = Math.max(0, pos - 36);
        const end = Math.min(secText.length, pos + q.length + 64);
        results.push({
          sectionIndex: idx,
          title: parsed.headings[idx]?.text || `Sección ${idx + 1}`,
          snippet: `${start > 0 ? '…' : ''}${secText.slice(start, end)}${end < secText.length ? '…' : ''}`,
        });
      }
    });
    return results;
  }, [searchQuery, parsed.sectionsPlainText, parsed.headings]);

  const handleOpenAnkiExtractor = () => {
    const cards = extractAnkiCardsFromMarkdown(rawMarkdown, documentRecord.title);
    setExtractedCards(cards);
    setSelectedCardIndices(new Set(cards.map((_, idx) => idx)));
    setAnkiDeckName(parsed.frontmatter.title || documentRecord.title);
    setShowAnkiModal(true);
  };

  const handleCreateSelectedAnkiCards = async () => {
    if (selectedCardIndices.size === 0) return;
    setSavingAnki(true);
    try {
      let created = 0;
      const cleanDeck = ankiDeckName.trim() || documentRecord.title;
      for (const idx of Array.from(selectedCardIndices).sort((a, b) => a - b)) {
        const c = extractedCards[idx];
        if (!c) continue;
        await window.lumenApi.ankiCreateCard({
          deckName: cleanDeck,
          front: c.front,
          back: c.back,
          tags: c.tags,
          isCloze: c.isCloze,
        });
        created++;
      }
      onAnkiCardsCreated?.();
      setShowAnkiModal(false);
      onNotify(`¡${created} tarjeta(s) enviadas a Anki Studio (mazo "${cleanDeck}")!`);
    } catch (err) {
      onNotify(`Error creando tarjetas Anki: ${(err as Error).message}`);
    } finally {
      setSavingAnki(false);
    }
  };

  const handleConvertToPdf = async () => {
    if (convertingPdf || !rawMarkdown) return;
    setConvertingPdf(true);
    try {
      const pdfBytes = await convertMarkdownToPdfBytes(rawMarkdown, documentRecord.title);
      await onConvertAndOpenPdf(pdfBytes, `${documentRecord.title} (PDF)`);
    } catch (err) {
      onNotify(`Error al convertir Markdown a PDF: ${(err as Error).message}`);
    } finally {
      setConvertingPdf(false);
    }
  };

  const handleToggleTts = () => {
    const ctrl = ttsRef.current;
    if (!ctrl) return;
    if (ttsStatus.isSpeaking && !ttsStatus.isPaused) {
      ctrl.pause();
    } else if (ttsStatus.isSpeaking && ttsStatus.isPaused) {
      ctrl.resume();
    } else {
      const sec = Math.min(currentSection, parsed.sectionsPlainText.length - 1);
      ctrl.speakPage(Math.max(0, sec), parsed.sectionsPlainText[Math.max(0, sec)] || parsed.plainText);
    }
  };

  const isSectionBookmarked = bookmarks.some((b) => b.pageIndex === currentSection);

  return (
    <div className="md-reader-shell">
      {/* Top Reader Action Bar */}
      <div className="reader-toolbar">
        <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
          <span className="doc-format-badge">MD</span>
          <button
            type="button"
            className={`icon-btn ${sidebarTab === 'TOC' ? 'active' : ''}`}
            title="Índice de encabezados Markdown"
            onClick={() => setSidebarTab((v) => (v === 'TOC' ? null : 'TOC'))}
          >
            <ListTree size={17} />
          </button>
          <button
            type="button"
            className={`icon-btn ${sidebarTab === 'NOTES' ? 'active' : ''}`}
            title="Notas y marcadores guardados"
            onClick={() => setSidebarTab((v) => (v === 'NOTES' ? null : 'NOTES'))}
          >
            <MessageSquarePlus size={17} />
          </button>
          <span style={{ fontSize: 12.5, color: 'var(--text-muted)', marginLeft: 4 }}>
            {parsed.wordCount.toLocaleString('es-AR')} palabras • ~{parsed.estimatedReadMinutes} min
          </span>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
          <button
            type="button"
            className="btn"
            style={{ height: 30, padding: '0 9px', fontSize: 12 }}
            title="Reducir tamaño de letra (Ctrl -)"
            onClick={() => setFontSizePx((s) => Math.max(13, s - 1))}
          >
            A-
          </button>
          <span style={{ fontSize: 12, fontWeight: 700, minWidth: 38, textAlign: 'center' }}>
            {fontSizePx}px
          </span>
          <button
            type="button"
            className="btn"
            style={{ height: 30, padding: '0 9px', fontSize: 12 }}
            title="Aumentar tamaño de letra (Ctrl +)"
            onClick={() => setFontSizePx((s) => Math.min(28, s + 1))}
          >
            A+
          </button>

          <select
            className="input"
            style={{ height: 30, width: 112, fontSize: 12, padding: '0 8px' }}
            value={maxWidthPx}
            onChange={(e) => setMaxWidthPx(Number(e.target.value) as 740 | 920 | 1160)}
            title="Ancho de columna de lectura"
          >
            <option value={740}>Compacto</option>
            <option value={820}>Cómodo</option>
            <option value={1160}>Ancho</option>
          </select>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: 6, position: 'relative' }}>
          <button
            type="button"
            className="btn"
            style={{ height: 30, padding: '0 10px', fontSize: 12 }}
            title="Generar flashcards para Anki Studio en 1 clic desde este Markdown"
            onClick={handleOpenAnkiExtractor}
          >
            <Layers size={14} color="var(--secondary)" /> Anki (1 clic)
          </button>

          <button
            type="button"
            className="btn btn-primary"
            style={{ height: 30, padding: '0 10px', fontSize: 12 }}
            disabled={convertingPdf}
            title="Convertir este Markdown a un PDF paginado para subrayar y dibujar con lápiz"
            onClick={handleConvertToPdf}
          >
            <FileDown size={14} /> {convertingPdf ? 'Convirtiendo…' : 'Convertir a PDF'}
          </button>

          <div className="divider-v" />

          <button
            type="button"
            className={`icon-btn ${isSectionBookmarked ? 'active' : ''}`}
            title="Marcar sección actual (B)"
            onClick={() => {
              const label = parsed.headings[currentSection]?.text || `Sección ${currentSection + 1}`;
              onToggleBookmark(documentRecord.id, currentSection, label);
            }}
          >
            {isSectionBookmarked ? <BookmarkCheck size={17} color="var(--primary)" /> : <Bookmark size={17} />}
          </button>

          <button
            type="button"
            className={`icon-btn ${showSearch ? 'active' : ''}`}
            title="Buscar en el Markdown (Ctrl+F)"
            onClick={() => {
              setShowSearch((v) => !v);
              window.setTimeout(() => searchInputRef.current?.focus(), 30);
            }}
          >
            <Search size={17} />
          </button>

          <button
            type="button"
            className={`icon-btn ${ttsStatus.isSpeaking ? 'active' : ''}`}
            title="Leer en voz alta (TTS offline)"
            onClick={handleToggleTts}
          >
            {ttsStatus.isSpeaking && !ttsStatus.isPaused ? <Pause size={17} /> : <Volume2 size={17} />}
          </button>
          {ttsStatus.isSpeaking && (
            <button
              type="button"
              className="icon-btn"
              title="Detener lectura en voz alta"
              onClick={() => ttsRef.current?.stop()}
            >
              <VolumeX size={16} />
            </button>
          )}

          <button
            type="button"
            className={`icon-btn ${autoScrolling ? 'active' : ''}`}
            title="Auto-scroll manos libres"
            onClick={() => setAutoScrolling((v) => !v)}
          >
            <Play size={16} />
          </button>

          <button
            type="button"
            className={`icon-btn ${showComfort ? 'active' : ''}`}
            title="Confort visual y temas (Día, Sepia, Noche, Suave)"
            onClick={() => setShowComfort((v) => !v)}
          >
            <SunMedium size={17} />
          </button>

          <button
            type="button"
            className="icon-btn"
            title="Recargar archivo Markdown desde disco"
            onClick={loadFileContent}
          >
            <RefreshCw size={15} />
          </button>

          {isPrimaryPane && onToggleSplitView && (
            <button
              type="button"
              className={`icon-btn ${isSplitActive ? 'active' : ''}`}
              title="Vista dividida"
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

          {showComfort && (
            <ComfortPopover
              preferences={preferences}
              isAutoScrolling={autoScrolling}
              onUpdate={onUpdatePreferences}
              onApplyProfile={onApplyProfile}
              onToggleAutoScroll={() => setAutoScrolling((v) => !v)}
              onClose={() => setShowComfort(false)}
            />
          )}
        </div>
      </div>

      {/* Collapsible Search Bar */}
      {showSearch && (
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 10,
            padding: '8px 16px',
            background: 'var(--surface)',
            borderBottom: '1px solid var(--border)',
          }}
        >
          <Search size={15} color="var(--text-muted)" />
          <input
            ref={searchInputRef}
            className="input"
            style={{ maxWidth: 340, height: 30 }}
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Buscar texto o concepto en este Markdown..."
          />
          <span style={{ fontSize: 12, color: 'var(--text-muted)' }}>
            {searchQuery.trim().length >= 2 ? `${searchMatches.length} sección(es)` : ''}
          </span>
          <div style={{ display: 'flex', gap: 6, overflowX: 'auto', flex: 1 }}>
            {searchMatches.slice(0, 6).map((m) => (
              <button
                key={m.sectionIndex}
                type="button"
                className="btn"
                style={{ height: 26, fontSize: 11.5, padding: '0 9px', whiteSpace: 'nowrap' }}
                onClick={() => scrollToSection(m.sectionIndex)}
              >
                {m.title.slice(0, 28)}
              </button>
            ))}
          </div>
          <button type="button" className="icon-btn" onClick={() => setShowSearch(false)}>
            <X size={15} />
          </button>
        </div>
      )}

      {/* Selection Floating Quick-Action Strip */}
      {selectedQuote && (
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 10,
            padding: '7px 16px',
            background: 'rgba(125, 166, 255, 0.14)',
            borderBottom: '1px solid rgba(125, 166, 255, 0.35)',
            fontSize: 12.5,
          }}
        >
          <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap', flex: 1 }}>
            Cita seleccionada: <em>“{selectedQuote.slice(0, 110)}”</em>
          </span>
          <div style={{ display: 'flex', gap: 6 }}>
            <button
              type="button"
              className="btn"
              style={{ height: 28, fontSize: 12, padding: '0 10px' }}
              onClick={() => {
                const now = Date.now();
                onSaveNote({
                  id: crypto.randomUUID(),
                  documentId: documentRecord.id,
                  pageIndex: currentSection,
                  normX: 0.5,
                  normY: 0.2,
                  colorArgb: LUMEN_MARKER_COLORS[0].argb,
                  content: `“${selectedQuote}”`,
                  createdAt: now,
                  updatedAt: now,
                });
                setSelectedQuote('');
                setSidebarTab('NOTES');
                onNotify('Cita guardada en las notas del documento');
              }}
            >
              <MessageSquarePlus size={13} /> Guardar en Notas
            </button>
            <button
              type="button"
              className="btn btn-primary"
              style={{ height: 28, fontSize: 12, padding: '0 10px' }}
              onClick={async () => {
                const headingTitle = parsed.headings[currentSection]?.text || documentRecord.title;
                await window.lumenApi.ankiCreateCard({
                  deckName: documentRecord.title,
                  front: headingTitle,
                  back: selectedQuote,
                  tags: ['markdown', 'cita'],
                });
                onAnkiCardsCreated?.();
                setSelectedQuote('');
                onNotify(`Tarjeta enviada al mazo "${documentRecord.title}" en Anki Studio`);
              }}
            >
              <Sparkles size={13} /> Enviar cita a Anki
            </button>
            <button type="button" className="icon-btn" style={{ width: 26, height: 26 }} onClick={() => setSelectedQuote('')}>
              <X size={13} />
            </button>
          </div>
        </div>
      )}

      {/* Main Content Area: Optional Sidebar + Themed Markdown Paper */}
      <div className="md-reader-body">
        {sidebarTab && (
          <aside className="md-sidebar">
            <div
              style={{
                display: 'flex',
                borderBottom: '1px solid var(--border)',
                padding: 6,
                gap: 4,
              }}
            >
              <button
                type="button"
                className={`btn ${sidebarTab === 'TOC' ? 'btn-primary' : ''}`}
                style={{ flex: 1, height: 30, fontSize: 12 }}
                onClick={() => setSidebarTab('TOC')}
              >
                Índice ({parsed.headings.length})
              </button>
              <button
                type="button"
                className={`btn ${sidebarTab === 'NOTES' ? 'btn-primary' : ''}`}
                style={{ flex: 1, height: 30, fontSize: 12 }}
                onClick={() => setSidebarTab('NOTES')}
              >
                Notas ({notes.length + bookmarks.length})
              </button>
            </div>

            {sidebarTab === 'TOC' ? (
              <div style={{ flex: 1, overflowY: 'auto', padding: 8, display: 'flex', flexDirection: 'column', gap: 2 }}>
                {parsed.headings.length === 0 ? (
                  <div style={{ padding: 16, fontSize: 12.5, color: 'var(--text-muted)', textAlign: 'center' }}>
                    Este archivo Markdown no tiene encabezados (<code>#</code>, <code>##</code>).
                  </div>
                ) : (
                  parsed.headings.map((h) => (
                    <button
                      key={h.id}
                      type="button"
                      className={`nav-item ${currentSection === h.index ? 'active' : ''}`}
                      style={{
                        paddingLeft: 10 + Math.max(0, h.level - 1) * 12,
                        fontSize: h.level === 1 ? 13 : 12.3,
                        fontWeight: h.level <= 2 ? 600 : 400,
                        textAlign: 'left',
                      }}
                      onClick={() => scrollToSection(h.index)}
                    >
                      <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                        {h.text}
                      </span>
                    </button>
                  ))
                )}
              </div>
            ) : (
              <div style={{ flex: 1, overflowY: 'auto', padding: 10, display: 'flex', flexDirection: 'column', gap: 10 }}>
                <div style={{ display: 'flex', gap: 6 }}>
                  <input
                    className="input"
                    style={{ height: 32, fontSize: 12.5 }}
                    placeholder="Agregar nota en esta sección..."
                    value={newNoteInput}
                    onChange={(e) => setNewNoteInput(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter' && newNoteInput.trim()) {
                        const now = Date.now();
                        onSaveNote({
                          id: crypto.randomUUID(),
                          documentId: documentRecord.id,
                          pageIndex: currentSection,
                          normX: 0.5,
                          normY: 0.5,
                          colorArgb: LUMEN_MARKER_COLORS[0].argb,
                          content: newNoteInput.trim(),
                          createdAt: now,
                          updatedAt: now,
                        });
                        setNewNoteInput('');
                      }
                    }}
                  />
                </div>

                {bookmarks.length > 0 && (
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                    <span style={{ fontSize: 11, fontWeight: 700, color: 'var(--text-muted)' }}>MARCADORES</span>
                    {bookmarks.map((bm) => (
                      <div
                        key={bm.id}
                        style={{
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'space-between',
                          padding: '6px 8px',
                          borderRadius: 8,
                          background: 'var(--surface-2)',
                          fontSize: 12.5,
                          cursor: 'pointer',
                        }}
                        onClick={() => scrollToSection(bm.pageIndex)}
                      >
                        <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                          🔖 {bm.label}
                        </span>
                        <button
                          type="button"
                          className="tab-close"
                          onClick={(e) => {
                            e.stopPropagation();
                            onDeleteBookmark(documentRecord.id, bm.pageIndex);
                          }}
                        >
                          <Trash2 size={12} />
                        </button>
                      </div>
                    ))}
                  </div>
                )}

                <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                  <span style={{ fontSize: 11, fontWeight: 700, color: 'var(--text-muted)' }}>NOTAS Y CITAS</span>
                  {notes.length === 0 ? (
                    <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                      Seleccioná cualquier frase del Markdown para guardar citas o crear flashcards.
                    </div>
                  ) : (
                    notes.map((n) => (
                      <div
                        key={n.id}
                        style={{
                          padding: '8px 10px',
                          borderRadius: 10,
                          background: 'var(--surface-2)',
                          border: '1px solid var(--border)',
                          fontSize: 12.5,
                          cursor: 'pointer',
                        }}
                        onClick={() => scrollToSection(n.pageIndex)}
                      >
                        <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 4 }}>
                          <strong style={{ fontSize: 11, color: 'var(--primary)' }}>
                            {parsed.headings[n.pageIndex]?.text || `Sección ${n.pageIndex + 1}`}
                          </strong>
                          <button
                            type="button"
                            className="tab-close"
                            onClick={(e) => {
                              e.stopPropagation();
                              onDeleteNote(n.id);
                            }}
                          >
                            <Trash2 size={12} />
                          </button>
                        </div>
                        <div style={{ lineHeight: 1.45 }}>{n.content}</div>
                      </div>
                    ))
                  )}
                </div>
              </div>
            )}
          </aside>
        )}

        <div
          ref={viewportRef}
          className="md-viewport"
          onScroll={handleScroll}
          onMouseUp={handleMouseUp}
        >
          {loading ? (
            <div style={{ textAlign: 'center', padding: 64, color: 'var(--text-muted)' }}>
              Abriendo documento Markdown…
            </div>
          ) : error ? (
            <div style={{ textAlign: 'center', padding: 64, color: 'var(--danger)' }}>{error}</div>
          ) : (
            <article
              className={`md-paper theme-${preferences.readingTheme}`}
              style={{ maxWidth: maxWidthPx, fontSize: fontSizePx }}
            >
              {(parsed.frontmatter.title ||
                parsed.frontmatter.author ||
                parsed.frontmatter.date ||
                parsed.frontmatter.tags.length > 0) && (
                <div className="md-frontmatter-bar">
                  {parsed.frontmatter.title && <strong>{parsed.frontmatter.title}</strong>}
                  {parsed.frontmatter.author && <span>• {parsed.frontmatter.author}</span>}
                  {parsed.frontmatter.date && <span>• {parsed.frontmatter.date}</span>}
                  {parsed.frontmatter.tags.map((t) => (
                    <span key={t} className="md-tag-chip">
                      #{t}
                    </span>
                  ))}
                </div>
              )}

              <div
                ref={articleRef}
                className="md-article"
                onClick={handleArticleClick}
                dangerouslySetInnerHTML={{ __html: parsed.html }}
              />
            </article>
          )}
        </div>
      </div>

      {/* 1-Click Markdown -> Anki Studio Modal */}
      {showAnkiModal && (
        <div className="modal-backdrop" onClick={() => setShowAnkiModal(false)}>
          <div
            className="modal-card"
            style={{ maxWidth: 660, maxHeight: '84vh', display: 'flex', flexDirection: 'column' }}
            onClick={(e) => e.stopPropagation()}
          >
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
              <h3 style={{ margin: 0, display: 'flex', alignItems: 'center', gap: 8 }}>
                <Layers size={19} color="var(--secondary)" /> Generar Flashcards Anki desde Markdown
              </h3>
              <button type="button" className="icon-btn" onClick={() => setShowAnkiModal(false)}>
                <X size={17} />
              </button>
            </div>

            <div style={{ display: 'flex', gap: 10, alignItems: 'center', marginBottom: 12 }}>
              <span style={{ fontSize: 12.5, fontWeight: 600 }}>Mazo destino:</span>
              <input
                className="input"
                style={{ flex: 1 }}
                value={ankiDeckName}
                onChange={(e) => setAnkiDeckName(e.target.value)}
                placeholder="Nombre del mazo en Anki Studio"
              />
            </div>

            {extractedCards.length === 0 ? (
              <div style={{ padding: 24, textAlign: 'center', color: 'var(--text-muted)', fontSize: 13.5 }}>
                No se detectaron bloques automáticos todavía. Podés usar encabezados <code>## Pregunta</code> con su
                respuesta debajo, líneas <code>Concepto :: Definición</code>, tablas de 2 columnas o huecos{' '}
                <code>{'{{c1::respuesta}}'}</code> — o seleccionar cualquier frase con el mouse y tocar{' '}
                <strong>Enviar cita a Anki</strong>.
              </div>
            ) : (
              <>
                <div style={{ fontSize: 12.5, color: 'var(--text-muted)', marginBottom: 8 }}>
                  Se detectaron <strong>{extractedCards.length}</strong> tarjetas ({selectedCardIndices.size}{' '}
                  seleccionadas):
                </div>
                <div
                  style={{
                    flex: 1,
                    overflowY: 'auto',
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 8,
                    paddingRight: 4,
                  }}
                >
                  {extractedCards.map((card, idx) => {
                    const checked = selectedCardIndices.has(idx);
                    return (
                      <label
                        key={idx}
                        style={{
                          display: 'flex',
                          gap: 10,
                          alignItems: 'flex-start',
                          padding: '10px 12px',
                          borderRadius: 10,
                          background: 'var(--surface-2)',
                          border: `1px solid ${checked ? 'var(--primary)' : 'var(--border)'}`,
                          cursor: 'pointer',
                          fontSize: 12.5,
                        }}
                      >
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={() => {
                            setSelectedCardIndices((prev) => {
                              const next = new Set(prev);
                              if (next.has(idx)) next.delete(idx);
                              else next.add(idx);
                              return next;
                            });
                          }}
                          style={{ marginTop: 3 }}
                        />
                        <div style={{ flex: 1, minWidth: 0 }}>
                          <div style={{ fontWeight: 700, marginBottom: 4 }}>
                            {card.isCloze ? '🧩 Cloze: ' : '❓ '}
                            <span dangerouslySetInnerHTML={{ __html: card.front }} />
                          </div>
                          <div style={{ color: 'var(--text-muted)', lineHeight: 1.45 }}>
                            <span dangerouslySetInnerHTML={{ __html: card.back }} />
                          </div>
                        </div>
                      </label>
                    );
                  })}
                </div>
              </>
            )}

            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 14 }}>
              <button type="button" className="btn" onClick={() => setShowAnkiModal(false)}>
                Cancelar
              </button>
              {extractedCards.length > 0 && (
                <button
                  type="button"
                  className="btn btn-primary"
                  disabled={savingAnki || selectedCardIndices.size === 0}
                  onClick={handleCreateSelectedAnkiCards}
                >
                  <Sparkles size={14} />{' '}
                  {savingAnki ? 'Guardando…' : `Enviar ${selectedCardIndices.size} tarjeta(s) a Anki Studio`}
                </button>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
