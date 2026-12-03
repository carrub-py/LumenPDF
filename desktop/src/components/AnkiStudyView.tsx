import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  CheckCircle2,
  Eye,
  Flag,
  Flame,
  HelpCircle,
  PauseCircle,
  PenTool,
  RotateCcw,
  Sparkles,
  Undo2,
  Volume2,
  VolumeX,
  X,
  ZoomIn,
  ZoomOut,
} from 'lucide-react';
import type {
  AnkiAnswerResult,
  AnkiCardView,
  AnkiDeckSummary,
  AnkiQuizChoice,
  AnkiRating,
  AnkiStudyMode,
  AnkiStudyTheme,
} from '../types/anki';
import {
  diffTypedAnswer,
  previewIntervalsForCard,
  renderAnkiCard,
  RenderedAnkiAudio,
} from '../utils/ankiTemplate';
import { AnkiScratchpad } from './AnkiScratchpad';

interface AnkiStudyViewProps {
  deck: AnkiDeckSummary;
  initialMode: AnkiStudyMode;
  compact?: boolean;
  shortcutsEnabled?: boolean;
  onExit: () => void;
  onStatsChanged: () => void;
}

interface UndoEntry {
  card: AnkiCardView;
  reviewId: number;
  previousSnapshot: AnkiAnswerResult['previousSnapshot'];
  wasCorrect: boolean;
}

const MODE_LABELS: Record<AnkiStudyMode, string> = {
  SRS: 'Repaso SRS',
  QUIZ: 'Quiz 4 opciones',
  CRAM: 'Repaso libre',
  FLAGGED: 'Marcadas / Difíciles',
};

const THEME_LABELS: Record<AnkiStudyTheme, string> = {
  DARK: 'Oscuro',
  LIGHT: 'Claro',
  SEPIA: 'Sepia',
  OLED: 'OLED',
};

export const AnkiStudyView: React.FC<AnkiStudyViewProps> = ({
  deck,
  initialMode,
  compact = false,
  shortcutsEnabled = true,
  onExit,
  onStatsChanged,
}) => {
  const [mode, setMode] = useState<AnkiStudyMode>(initialMode);
  const [theme, setTheme] = useState<AnkiStudyTheme>('DARK');
  const [queue, setQueue] = useState<AnkiCardView[]>([]);
  const [totalInMode, setTotalInMode] = useState(0);
  const [loading, setLoading] = useState(true);
  const [revealed, setRevealed] = useState(false);
  const [showScratchpad, setShowScratchpad] = useState(false);

  // Typing mode (`{{type:...}}`)
  const [typedInput, setTypedInput] = useState('');

  // Quiz mode
  const [quizChoices, setQuizChoices] = useState<AnkiQuizChoice[]>([]);
  const [selectedQuizIdx, setSelectedQuizIdx] = useState<number | null>(null);

  // Audio playback
  const audioRef = useRef<HTMLAudioElement | null>(null);
  const [playbackRate, setPlaybackRate] = useState(1);
  const [autoPlayAudio, setAutoPlayAudio] = useState(true);
  const [isPlayingAudio, setIsPlayingAudio] = useState(false);

  // Image zoom lightbox
  const [zoomImageSrc, setZoomImageSrc] = useState<string | null>(null);
  const [zoomScale, setZoomScale] = useState(1);

  // Session telemetry + undo
  const [reviewedCount, setReviewedCount] = useState(0);
  const [correctCount, setCorrectCount] = useState(0);
  const [comboStreak, setComboStreak] = useState(0);
  const [bestCombo, setBestCombo] = useState(0);
  const [undoStack, setUndoStack] = useState<UndoEntry[]>([]);
  const cardStartedAtRef = useRef<number>(Date.now());
  const isAnsweringRef = useRef<boolean>(false);
  const frontContentRef = useRef<HTMLDivElement | null>(null);
  const backContentRef = useRef<HTMLDivElement | null>(null);

  const loadQueue = useCallback(
    async (targetMode: AnkiStudyMode) => {
      setLoading(true);
      try {
        const res = await window.lumenApi.ankiGetQueue(deck.id, targetMode, 60);
        setQueue(res.cards);
        setTotalInMode(res.totalInMode);
        setRevealed(false);
        setTypedInput('');
        setSelectedQuizIdx(null);
        cardStartedAtRef.current = Date.now();
      } finally {
        setLoading(false);
      }
    },
    [deck.id],
  );

  useEffect(() => {
    loadQueue(mode);
  }, [mode, loadQueue]);

  const currentCard = queue[0] ?? null;

  const rendered = useMemo(
    () => (currentCard ? renderAnkiCard(currentCard) : null),
    [currentCard],
  );

  const intervals = useMemo(
    () => (currentCard ? previewIntervalsForCard(currentCard) : null),
    [currentCard],
  );

  const typedDiff = useMemo(() => {
    if (!rendered?.expectedTypeAnswer || !revealed) return null;
    return diffTypedAnswer(typedInput, rendered.expectedTypeAnswer);
  }, [rendered?.expectedTypeAnswer, revealed, typedInput]);

  // Load multiple-choice distractors in QUIZ mode
  useEffect(() => {
    if (mode !== 'QUIZ' || !currentCard || !rendered) {
      setQuizChoices([]);
      setSelectedQuizIdx(null);
      return;
    }
    let alive = true;
    window.lumenApi
      .ankiGetQuizChoices(deck.id, currentCard.id, rendered.plainBackPreview)
      .then((choices) => {
        if (alive) {
          setQuizChoices(choices);
          setSelectedQuizIdx(null);
        }
      });
    return () => {
      alive = false;
    };
  }, [mode, currentCard?.id, deck.id, rendered?.plainBackPreview]);

  const playAudioSequence = useCallback(
    (urls: string[], index = 0) => {
      if (index >= urls.length) {
        setIsPlayingAudio(false);
        return;
      }
      try {
        if (audioRef.current) {
          audioRef.current.onended = null;
          audioRef.current.pause();
        }
        const audio = new Audio(urls[index]);
        audio.playbackRate = playbackRate;
        audioRef.current = audio;
        setIsPlayingAudio(true);
        audio.onended = () => {
          if (index + 1 < urls.length) {
            playAudioSequence(urls, index + 1);
          } else {
            setIsPlayingAudio(false);
          }
        };
        audio.onerror = () => setIsPlayingAudio(false);
        audio.play().catch(() => setIsPlayingAudio(false));
      } catch {
        setIsPlayingAudio(false);
      }
    },
    [playbackRate],
  );

  const playAudioUrl = useCallback(
    (url: string) => playAudioSequence([url], 0),
    [playAudioSequence],
  );

  const playSideAudios = useCallback(
    (audios: RenderedAnkiAudio[]) => {
      if (audios.length === 0) return;
      playAudioSequence(
        audios.map((a) => a.url),
        0,
      );
    },
    [playAudioSequence],
  );

  useEffect(() => {
    if (audioRef.current) {
      audioRef.current.playbackRate = playbackRate;
    }
  }, [playbackRate]);

  // Autoplay audio on card change / reveal
  useEffect(() => {
    if (!autoPlayAudio || !rendered) return;
    if (!revealed && rendered.frontAudios.length > 0) {
      playSideAudios(rendered.frontAudios);
    } else if (revealed && rendered.backAudios.length > 0) {
      playSideAudios(rendered.backAudios);
    }
  }, [currentCard?.id, revealed, autoPlayAudio]);

  useEffect(() => {
    return () => {
      audioRef.current?.pause();
    };
  }, []);

  const handleAnswer = useCallback(
    async (rating: AnkiRating) => {
      if (!currentCard || isAnsweringRef.current) return;
      isAnsweringRef.current = true;
      try {
        const durationMs = Math.max(200, Date.now() - cardStartedAtRef.current);
        const res = await window.lumenApi.ankiAnswerCard(currentCard.id, rating, mode, durationMs);
        const isCorrect = rating >= 2;

        setUndoStack((prev) => [
          ...prev.slice(-19),
          {
            card: currentCard,
            reviewId: res.reviewId,
            previousSnapshot: res.previousSnapshot,
            wasCorrect: isCorrect,
          },
        ]);

        setReviewedCount((c) => c + 1);
        if (isCorrect) {
          setCorrectCount((c) => c + 1);
          setComboStreak((s) => {
            const next = s + 1;
            setBestCombo((b) => Math.max(b, next));
            return next;
          });
        } else {
          setComboStreak(0);
        }

        setQueue((prev) => {
          const rest = prev.slice(1);
          if (mode === 'SRS' && rating === 1) {
            const insertAt = Math.min(3, rest.length);
            const nextQueue = [...rest];
            nextQueue.splice(insertAt, 0, res.card);
            return nextQueue;
          }
          return rest;
        });

        setRevealed(false);
        setTypedInput('');
        setSelectedQuizIdx(null);
        cardStartedAtRef.current = Date.now();
        onStatsChanged();
      } finally {
        isAnsweringRef.current = false;
      }
    },
    [currentCard, mode, onStatsChanged],
  );

  const handleUndo = useCallback(async () => {
    if (undoStack.length === 0) return;
    const last = undoStack[undoStack.length - 1];
    await window.lumenApi.ankiUndoReview(last.card.id, last.reviewId, last.previousSnapshot);
    setUndoStack((prev) => prev.slice(0, -1));
    setReviewedCount((c) => Math.max(0, c - 1));
    if (last.wasCorrect) setCorrectCount((c) => Math.max(0, c - 1));
    setQueue((prev) => [last.card, ...prev.filter((c) => c.id !== last.card.id)]);
    setRevealed(false);
    setTypedInput('');
    setSelectedQuizIdx(null);
    cardStartedAtRef.current = Date.now();
    onStatsChanged();
  }, [undoStack, onStatsChanged]);

  const handleToggleFlag = useCallback(async () => {
    if (!currentCard) return;
    const flagged = await window.lumenApi.ankiToggleFlag(currentCard.id);
    setQueue((prev) => prev.map((c, idx) => (idx === 0 ? { ...c, flagged } : c)));
    onStatsChanged();
  }, [currentCard, onStatsChanged]);

  const handleToggleSuspend = useCallback(async () => {
    if (!currentCard) return;
    await window.lumenApi.ankiToggleSuspend(currentCard.id);
    setQueue((prev) => prev.slice(1));
    setRevealed(false);
    setTypedInput('');
    setSelectedQuizIdx(null);
    onStatsChanged();
  }, [currentCard, onStatsChanged]);

  const handleQuizSelect = useCallback(
    (idx: number) => {
      if (selectedQuizIdx !== null || !quizChoices[idx]) return;
      setSelectedQuizIdx(idx);
      setRevealed(true);
    },
    [selectedQuizIdx, quizChoices],
  );

  const handleCardSurfaceClick = (e: React.MouseEvent<HTMLDivElement>) => {
    const target = e.target as HTMLElement | null;
    if (!target) return;

    // 0. Intercept links safely so clicking <a href="..."> never navigates LumenPDF window
    const anchor = target.closest<HTMLAnchorElement>('a[href]');
    if (anchor) {
      const href = anchor.getAttribute('href') || '';
      if (!href.startsWith('#')) {
        e.preventDefault();
        e.stopPropagation();
        if (href.startsWith('https://')) {
          window.lumenApi.openExternal(href);
        }
        return;
      }
    }

    // 1. Inline audio pill button
    const audioBtn = target.closest<HTMLElement>('.lumen-audio-pill');
    if (audioBtn) {
      e.stopPropagation();
      const url = audioBtn.getAttribute('data-audio-url');
      if (url) playAudioUrl(url);
      return;
    }

    // 2. Click-to-peek Cloze blank
    const clozeEl = target.closest<HTMLElement>('.lumen-cloze-hidden');
    if (clozeEl) {
      e.stopPropagation();
      const ans = clozeEl.getAttribute('data-cloze-answer');
      if (ans) {
        if (clozeEl.classList.contains('peeked')) {
          clozeEl.classList.remove('peeked');
          clozeEl.textContent = clozeEl.getAttribute('data-orig-hint') || '[...]';
        } else {
          if (!clozeEl.getAttribute('data-orig-hint')) {
            clozeEl.setAttribute('data-orig-hint', clozeEl.textContent || '[...]');
          }
          clozeEl.classList.add('peeked');
          clozeEl.textContent = ans;
        }
      }
      return;
    }

    // 3. Click any image or SVG diagram to zoom in fullscreen lightbox
    if (target.tagName === 'IMG') {
      const src = (target as HTMLImageElement).src;
      if (src) {
        e.stopPropagation();
        setZoomScale(1);
        setZoomImageSrc(src);
      }
      return;
    }

    const svgEl = target.closest<SVGSVGElement>('svg');
    if (svgEl) {
      e.stopPropagation();
      const serialized = new XMLSerializer().serializeToString(svgEl);
      const dataUrl = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(serialized)}`;
      setZoomScale(1);
      setZoomImageSrc(dataUrl);
    }
  };

  // Keyboard shortcuts
  useEffect(() => {
    if (!shortcutsEnabled) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (zoomImageSrc) {
        if (e.key === 'Escape') setZoomImageSrc(null);
        return;
      }
      if (document.querySelector('.modal-backdrop')) return;
      const targetEl = e.target as HTMLElement | null;
      const tag = targetEl?.tagName;
      const inInput = tag === 'INPUT' || tag === 'TEXTAREA' || Boolean(targetEl?.isContentEditable);

      if (inInput) {
        if (e.key === 'Enter' && !revealed && currentCard) {
          e.preventDefault();
          setRevealed(true);
        }
        return;
      }

      if (!currentCard) return;

      if (e.key === ' ' || e.key === 'Enter') {
        e.preventDefault();
        if (!revealed) {
          setRevealed(true);
        } else if (mode === 'QUIZ' && selectedQuizIdx !== null) {
          const picked = quizChoices[selectedQuizIdx];
          handleAnswer(picked?.isCorrect ? 3 : 1);
        } else {
          handleAnswer(3);
        }
      } else if (e.key === '1') {
        if (mode === 'QUIZ' && !revealed && quizChoices[0]) handleQuizSelect(0);
        else if (revealed) handleAnswer(1);
      } else if (e.key === '2') {
        if (mode === 'QUIZ' && !revealed && quizChoices[1]) handleQuizSelect(1);
        else if (revealed) handleAnswer(2);
      } else if (e.key === '3') {
        if (mode === 'QUIZ' && !revealed && quizChoices[2]) handleQuizSelect(2);
        else if (revealed) handleAnswer(3);
      } else if (e.key === '4') {
        if (mode === 'QUIZ' && !revealed && quizChoices[3]) handleQuizSelect(3);
        else if (revealed) handleAnswer(4);
      } else if (e.key.toLowerCase() === 'r') {
        const list = revealed
          ? rendered?.backAudios.length
            ? rendered.backAudios
            : rendered?.frontAudios ?? []
          : rendered?.frontAudios ?? [];
        if (list.length > 0) playSideAudios(list);
      } else if (e.key.toLowerCase() === 'z' && !e.ctrlKey) {
        handleUndo();
      } else if (e.key.toLowerCase() === 'f') {
        handleToggleFlag();
      } else if (e.key.toLowerCase() === 's') {
        setShowScratchpad((v) => !v);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [
    shortcutsEnabled,
    zoomImageSrc,
    currentCard,
    revealed,
    mode,
    quizChoices,
    selectedQuizIdx,
    rendered,
    handleAnswer,
    handleQuizSelect,
    handleUndo,
    handleToggleFlag,
    playSideAudios,
  ]);

  const activeAudios = rendered
    ? revealed && rendered.backAudios.length > 0
      ? rendered.backAudios
      : rendered.frontAudios
    : [];

  const sessionTotal = reviewedCount + queue.length;
  const sessionPct = sessionTotal > 0 ? Math.round((reviewedCount / sessionTotal) * 100) : 100;
  const accuracyPct = reviewedCount > 0 ? Math.round((correctCount / reviewedCount) * 100) : 100;

  return (
    <div className={`anki-study-root theme-${theme.toLowerCase()} ${compact ? 'compact' : ''}`}>
      {/* Header Bar */}
      <div className="anki-study-header">
        <div className="anki-study-header-left">
          <button type="button" className="btn" onClick={onExit}>
            <ArrowLeft size={15} /> Mazos
          </button>
          <div className="anki-study-deck-title">
            <span className="anki-study-deck-name">{deck.shortName}</span>
            {deck.parentName && <span className="anki-study-deck-sub">{deck.parentName}</span>}
          </div>
        </div>

        <div className="anki-study-modes">
          {(['SRS', 'QUIZ', 'CRAM', 'FLAGGED'] as AnkiStudyMode[]).map((m) => (
            <button
              key={m}
              type="button"
              className={`anki-mode-chip ${mode === m ? 'active' : ''}`}
              onClick={() => setMode(m)}
            >
              {MODE_LABELS[m]}
            </button>
          ))}
        </div>

        <div className="anki-study-header-right">
          {comboStreak >= 2 && (
            <span className="anki-combo-pill" title="Racha de aciertos seguidos">
              <Flame size={14} /> x{comboStreak}
            </span>
          )}
          <div className="anki-theme-switcher" title="Tema de lectura de tarjetas">
            {(['DARK', 'LIGHT', 'SEPIA', 'OLED'] as AnkiStudyTheme[]).map((t) => (
              <button
                key={t}
                type="button"
                className={`anki-theme-dot dot-${t.toLowerCase()} ${theme === t ? 'active' : ''}`}
                onClick={() => setTheme(t)}
                title={`Tema ${THEME_LABELS[t]}`}
              />
            ))}
          </div>
          <button
            type="button"
            className={`btn btn-icon ${showScratchpad ? 'btn-primary' : ''}`}
            onClick={() => setShowScratchpad((v) => !v)}
            title="Pizarra de práctica (S)"
          >
            <PenTool size={15} />
          </button>
          <button
            type="button"
            className="btn btn-icon"
            onClick={handleUndo}
            disabled={undoStack.length === 0}
            title="Deshacer último repaso (Z)"
          >
            <Undo2 size={15} />
          </button>
        </div>
      </div>

      {/* Session Progress Bar */}
      <div className="anki-session-progress-wrap">
        <div className="anki-session-progress-bar">
          <div className="anki-session-progress-fill" style={{ width: `${sessionPct}%` }} />
        </div>
        <div className="anki-session-meta">
          <span>
            {reviewedCount} revisadas · {queue.length} en sesión
            {totalInMode > queue.length ? ` (${totalInMode.toLocaleString()} totales)` : ''}
          </span>
          {reviewedCount > 0 && <span>Precisión: {accuracyPct}%</span>}
        </div>
      </div>

      {/* Main Stage */}
      <div className={`anki-study-stage ${showScratchpad ? 'with-scratchpad' : ''}`}>
        {loading ? (
          <div className="anki-empty-state">
            <Sparkles size={28} />
            <p>Preparando tarjetas del mazo…</p>
          </div>
        ) : !currentCard || !rendered ? (
          <div className="anki-complete-card">
            <div className="anki-complete-icon">
              <CheckCircle2 size={46} />
            </div>
            <h2>
              {reviewedCount > 0 ? '¡Sesión completada!' : '¡Estás al día con este mazo!'}
            </h2>
            <p className="muted">
              {reviewedCount > 0
                ? `Repasaste ${reviewedCount} tarjetas con ${accuracyPct}% de precisión${bestCombo >= 3 ? ` y una racha máxima de ${bestCombo} seguidas` : ''}.`
                : mode === 'FLAGGED'
                  ? 'No tenés tarjetas marcadas o difíciles en este mazo todavía.'
                  : 'No quedan tarjetas pendientes por hoy en modo SRS.'}
            </p>
            <div className="anki-complete-actions">
              <button type="button" className="btn btn-primary" onClick={() => setMode('CRAM')}>
                <RotateCcw size={15} /> Practicar en Repaso libre
              </button>
              <button type="button" className="btn" onClick={() => setMode('QUIZ')}>
                <HelpCircle size={15} /> Jugar Modo Quiz
              </button>
              <button type="button" className="btn" onClick={onExit}>
                Volver a Mazos
              </button>
            </div>
          </div>
        ) : (
          <>
            <div className="anki-card-column">
              {rendered.scopedCss && <style>{rendered.scopedCss}</style>}

              <div className={`anki-flashcard ${revealed ? 'is-revealed' : ''}`}>
                {/* Card Top Meta Strip */}
                <div className="anki-card-top">
                  <div className="anki-card-badges">
                    <span className={`anki-state-badge state-${currentCard.state.toLowerCase()}`}>
                      {currentCard.state === 'NEW'
                        ? 'Nueva'
                        : currentCard.state === 'REVIEW'
                          ? `Repaso · ${Math.round(currentCard.intervalDays)}d`
                          : 'Aprendiendo'}
                    </span>
                    <span className="anki-model-badge">{currentCard.modelName}</span>
                    {currentCard.isCloze && <span className="anki-cloze-badge">Cloze</span>}
                  </div>
                  <div className="anki-card-quick-actions">
                    <button
                      type="button"
                      className={`anki-ghost-btn ${currentCard.flagged ? 'flagged' : ''}`}
                      onClick={handleToggleFlag}
                      title="Marcar para repasar después (F)"
                    >
                      <Flag size={14} />
                    </button>
                    <button
                      type="button"
                      className="anki-ghost-btn"
                      onClick={handleToggleSuspend}
                      title="Suspender tarjeta"
                    >
                      <PauseCircle size={14} />
                    </button>
                  </div>
                </div>

                {/* Dedicated Audio Control Bar (when card has audio) */}
                {activeAudios.length > 0 && (
                  <div className="anki-audio-bar">
                    <button
                      type="button"
                      className="btn btn-primary"
                      style={{ padding: '4px 11px', fontSize: 12 }}
                      onClick={() => playSideAudios(activeAudios)}
                      title="Reproducir / Repetir audio (R)"
                    >
                      <Volume2 size={14} /> {isPlayingAudio ? 'Reproduciendo…' : 'Escuchar (R)'}
                    </button>
                    <div className="anki-speed-pills">
                      {[0.75, 1, 1.25, 1.5].map((spd) => (
                        <button
                          key={spd}
                          type="button"
                          className={`anki-speed-btn ${playbackRate === spd ? 'active' : ''}`}
                          onClick={() => setPlaybackRate(spd)}
                        >
                          {spd}x
                        </button>
                      ))}
                    </div>
                    <button
                      type="button"
                      className="anki-ghost-btn"
                      onClick={() => setAutoPlayAudio((v) => !v)}
                      title={autoPlayAudio ? 'Desactivar reproducción automática' : 'Activar reproducción automática'}
                    >
                      {autoPlayAudio ? <Volume2 size={14} /> : <VolumeX size={14} />}
                    </button>
                  </div>
                )}

                {/* Card Body (Front or Revealed Back) */}
                <div className="anki-card-scroll" onClick={handleCardSurfaceClick}>
                  {!revealed ? (
                    <div className="anki-card-face anki-card-front">
                      <div
                        ref={frontContentRef}
                        className="anki-card-content"
                        dangerouslySetInnerHTML={{ __html: rendered.frontHtml }}
                      />

                      {rendered.expectedTypeAnswer && mode !== 'QUIZ' && (
                        <div className="anki-type-box">
                          <label htmlFor="anki-type-input">Escribí tu respuesta y presioná Enter:</label>
                          <input
                            id="anki-type-input"
                            type="text"
                            autoFocus
                            value={typedInput}
                            onChange={(e) => setTypedInput(e.target.value)}
                            placeholder="Tu respuesta…"
                          />
                        </div>
                      )}
                    </div>
                  ) : (
                    <div className="anki-card-face anki-card-back">
                      {typedDiff && (
                        <div className={`anki-typed-diff-banner ${typedDiff.exactMatch ? 'exact' : 'diff'}`}>
                          <div className="anki-typed-diff-title">
                            {typedDiff.exactMatch
                              ? '¡Exacto! 100% correcto'
                              : `Coincidencia ${typedDiff.similarityPercent}%`}
                          </div>
                          <div className="anki-typed-diff-chars">
                            {typedDiff.segments.map((seg, i) => (
                              <span key={i} className={`diff-${seg.status}`}>
                                {seg.text}
                              </span>
                            ))}
                          </div>
                        </div>
                      )}

                      <div
                        ref={backContentRef}
                        className="anki-card-content"
                        dangerouslySetInnerHTML={{ __html: rendered.backHtml }}
                      />
                    </div>
                  )}
                </div>

                {/* Tags Footer */}
                {currentCard.tags.length > 0 && (
                  <div className="anki-card-tags">
                    {currentCard.tags.slice(0, 6).map((tag) => (
                      <span key={tag} className="anki-tag-chip">
                        #{tag}
                      </span>
                    ))}
                  </div>
                )}
              </div>

              {/* QUIZ Choices Grid */}
              {mode === 'QUIZ' && quizChoices.length > 1 && (
                <div className="anki-quiz-grid">
                  {quizChoices.map((choice, idx) => {
                    const isPicked = selectedQuizIdx === idx;
                    const showOutcome = selectedQuizIdx !== null;
                    let cls = 'anki-quiz-option';
                    if (showOutcome && choice.isCorrect) cls += ' correct';
                    else if (showOutcome && isPicked && !choice.isCorrect) cls += ' wrong';
                    return (
                      <button
                        key={`${choice.cardId}-${idx}`}
                        type="button"
                        className={cls}
                        onClick={() => handleQuizSelect(idx)}
                      >
                        <span className="anki-quiz-letter">{String.fromCharCode(65 + idx)}</span>
                        <span className="anki-quiz-text">{choice.label}</span>
                      </button>
                    );
                  })}
                </div>
              )}

              {/* Bottom Action Dock */}
              <div className="anki-action-dock">
                {!revealed ? (
                  <button
                    type="button"
                    className="btn btn-primary anki-reveal-btn"
                    onClick={() => setRevealed(true)}
                  >
                    <Eye size={17} /> Mostrar respuesta <kbd>Espacio</kbd>
                  </button>
                ) : mode === 'QUIZ' && selectedQuizIdx !== null ? (
                  <button
                    type="button"
                    className="btn btn-primary anki-reveal-btn"
                    onClick={() => handleAnswer(quizChoices[selectedQuizIdx]?.isCorrect ? 3 : 1)}
                  >
                    Siguiente pregunta <kbd>Espacio</kbd>
                  </button>
                ) : (
                  <div className="anki-rating-grid">
                    <button
                      type="button"
                      className="anki-rate-btn rate-again"
                      onClick={() => handleAnswer(1)}
                    >
                      <span className="rate-key">1</span>
                      <span className="rate-label">Otra vez</span>
                      <span className="rate-ivl">{mode === 'SRS' ? intervals?.again : 'Repetir'}</span>
                    </button>
                    <button
                      type="button"
                      className="anki-rate-btn rate-hard"
                      onClick={() => handleAnswer(2)}
                    >
                      <span className="rate-key">2</span>
                      <span className="rate-label">Difícil</span>
                      <span className="rate-ivl">{mode === 'SRS' ? intervals?.hard : 'Cuesta'}</span>
                    </button>
                    <button
                      type="button"
                      className="anki-rate-btn rate-good"
                      onClick={() => handleAnswer(3)}
                    >
                      <span className="rate-key">3</span>
                      <span className="rate-label">Bien</span>
                      <span className="rate-ivl">{mode === 'SRS' ? intervals?.good : 'Correcto'}</span>
                    </button>
                    <button
                      type="button"
                      className="anki-rate-btn rate-easy"
                      onClick={() => handleAnswer(4)}
                    >
                      <span className="rate-key">4</span>
                      <span className="rate-label">Fácil</span>
                      <span className="rate-ivl">{mode === 'SRS' ? intervals?.easy : 'Dominada'}</span>
                    </button>
                  </div>
                )}
              </div>
            </div>

            {showScratchpad && (
              <AnkiScratchpad
                cardId={currentCard.id}
                lightSurface={theme === 'LIGHT' || theme === 'SEPIA'}
              />
            )}
          </>
        )}
      </div>

      {/* Fullscreen Image Lightbox */}
      {zoomImageSrc && (
        <div className="modal-backdrop" onClick={() => setZoomImageSrc(null)}>
          <div className="anki-lightbox" onClick={(e) => e.stopPropagation()}>
            <div className="anki-lightbox-bar">
              <button
                type="button"
                className="btn btn-icon"
                onClick={() => setZoomScale((z) => Math.max(0.5, Number((z - 0.25).toFixed(2))))}
              >
                <ZoomOut size={15} />
              </button>
              <span style={{ fontSize: 12, minWidth: 46, textAlign: 'center' }}>
                {Math.round(zoomScale * 100)}%
              </span>
              <button
                type="button"
                className="btn btn-icon"
                onClick={() => setZoomScale((z) => Math.min(3.5, Number((z + 0.25).toFixed(2))))}
              >
                <ZoomIn size={15} />
              </button>
              <button type="button" className="btn btn-icon" onClick={() => setZoomImageSrc(null)}>
                <X size={16} />
              </button>
            </div>
            <div className="anki-lightbox-canvas">
              <img
                src={zoomImageSrc}
                alt="Zoom tarjeta Anki"
                style={{ transform: `scale(${zoomScale})` }}
              />
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
