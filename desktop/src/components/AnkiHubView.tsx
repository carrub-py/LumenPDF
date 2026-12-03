import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  Flame,
  HelpCircle,
  Image as ImageIcon,
  Layers,
  Play,
  Plus,
  RotateCcw,
  Search,
  Sparkles,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import type {
  AnkiDeckSummary,
  AnkiImportProgress,
  AnkiStudyMode,
  AnkiStudyStats,
} from '../types/anki';
import { AnkiStudyView } from './AnkiStudyView';
import { AnkiBrowserModal } from './AnkiBrowserModal';

interface AnkiHubViewProps {
  compact?: boolean;
  shortcutsEnabled?: boolean;
  externalImportPaths?: string[];
  onExternalImportsConsumed?: () => void;
  onNotify: (msg: string) => void;
  onDueCountChanged?: (dueCount: number) => void;
}

export const AnkiHubView: React.FC<AnkiHubViewProps> = ({
  compact = false,
  shortcutsEnabled = true,
  externalImportPaths,
  onExternalImportsConsumed,
  onNotify,
  onDueCountChanged,
}) => {
  const [decks, setDecks] = useState<AnkiDeckSummary[]>([]);
  const [stats, setStats] = useState<AnkiStudyStats | null>(null);
  const [searchQuery, setSearchQuery] = useState('');
  const [importProgress, setImportProgress] = useState<AnkiImportProgress | null>(null);
  const [activeStudy, setActiveStudy] = useState<{
    deck: AnkiDeckSummary;
    mode: AnkiStudyMode;
  } | null>(null);
  const [browserDeckId, setBrowserDeckId] = useState<string | null | undefined>(undefined);
  const [showCreateCard, setShowCreateCard] = useState(false);

  // Quick Card Creator form
  const [newDeckName, setNewDeckName] = useState('');
  const [newFront, setNewFront] = useState('');
  const [newBack, setNewBack] = useState('');
  const [newTags, setNewTags] = useState('');
  const [newIsCloze, setNewIsCloze] = useState(false);

  const refreshData = useCallback(async () => {
    const [d, s] = await Promise.all([
      window.lumenApi.ankiListDecks(),
      window.lumenApi.ankiGetStats(),
    ]);
    setDecks(d);
    setStats(s);
    onDueCountChanged?.(s.dueToday);
  }, [onDueCountChanged]);

  useEffect(() => {
    refreshData();
    const unsub = window.lumenApi.onAnkiImportProgress((p) => {
      setImportProgress(p);
    });
    return unsub;
  }, [refreshData]);

  const importFiles = useCallback(
    async (paths: string[]) => {
      if (paths.length === 0) return;
      for (const fp of paths) {
        try {
          const res = await window.lumenApi.ankiImportPackage(fp);
          onNotify(
            `Mazo importado: ${res.importedCards.toLocaleString()} tarjetas en ${res.deckCount} mazo(s) (${res.importedMedia.toLocaleString()} archivos multimedia).`,
          );
          await refreshData();
        } catch (err) {
          onNotify(`Error al importar Anki: ${(err as Error).message}`);
        }
      }
      window.setTimeout(() => setImportProgress(null), 2600);
    },
    [onNotify, refreshData],
  );

  // Trigger imports forwarded from double-click or global drag-and-drop
  useEffect(() => {
    if (externalImportPaths && externalImportPaths.length > 0) {
      const batch = [...externalImportPaths];
      onExternalImportsConsumed?.();
      importFiles(batch);
    }
  }, [externalImportPaths, onExternalImportsConsumed, importFiles]);

  const handlePickPackages = async () => {
    const picked = await window.lumenApi.ankiPickPackages();
    if (picked.length > 0) {
      await importFiles(picked);
    }
  };

  const handleResetDeck = async (deck: AnkiDeckSummary) => {
    if (!window.confirm(`¿Reiniciar el progreso SRS de "${deck.name}"? Todas las tarjetas volverán a estado Nueva.`)) {
      return;
    }
    const count = await window.lumenApi.ankiResetDeck(deck.id);
    onNotify(`Se reiniciaron ${count.toLocaleString()} tarjetas en "${deck.shortName}".`);
    await refreshData();
  };

  const handleDeleteDeck = async (deck: AnkiDeckSummary) => {
    if (
      !window.confirm(
        `¿Eliminar el mazo "${deck.name}" y sus ${deck.totalCards.toLocaleString()} tarjetas?`,
      )
    ) {
      return;
    }
    await window.lumenApi.ankiDeleteDeck(deck.id);
    onNotify(`Mazo "${deck.shortName}" eliminado.`);
    await refreshData();
  };

  const handleCreateManualCard = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newFront.trim()) return;
    const deckName = newDeckName.trim() || decks[0]?.name || 'Mis Flashcards Lumen';
    await window.lumenApi.ankiCreateCard({
      deckName,
      front: newFront.trim(),
      back: newBack.trim(),
      tags: newTags
        .split(/[,\s]+/)
        .map((t) => t.trim())
        .filter(Boolean),
      isCloze: newIsCloze,
    });
    setNewFront('');
    setNewBack('');
    setNewTags('');
    setShowCreateCard(false);
    onNotify(`Tarjeta agregada a "${deckName}".`);
    await refreshData();
  };

  const filteredDecks = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return decks;
    return decks.filter(
      (d) =>
        d.name.toLowerCase().includes(q) ||
        d.sourceFileName.toLowerCase().includes(q),
    );
  }, [decks, searchQuery]);

  if (activeStudy) {
    return (
      <AnkiStudyView
        deck={activeStudy.deck}
        initialMode={activeStudy.mode}
        compact={compact}
        shortcutsEnabled={shortcutsEnabled}
        onExit={() => {
          setActiveStudy(null);
          refreshData();
        }}
        onStatsChanged={refreshData}
      />
    );
  }

  return (
    <div className={`anki-hub-root ${compact ? 'compact' : ''}`}>
      {/* Hero Header */}
      <div className="anki-hub-hero">
        <div>
          <div className="anki-hub-eyebrow">
            <Sparkles size={13} /> ANKI STUDIO EN LUMENPDF
          </div>
          <h1 className="anki-hub-title">Tus mazos interactivos</h1>
          <p className="anki-hub-sub">
            Importá archivos <strong>.apkg</strong> o <strong>.colpkg</strong> de cualquier tamaño (incluso varios GB, formato clásico o moderno zstd) con estudio 3D, Quiz, audio y pizarra.
          </p>
        </div>
        <div className="anki-hub-actions">
          <button
            type="button"
            className="btn btn-primary"
            onClick={handlePickPackages}
            disabled={Boolean(importProgress && importProgress.stage !== 'DONE' && importProgress.stage !== 'ERROR')}
          >
            <Upload size={15} /> Importar .apkg / .colpkg
          </button>
          <button
            type="button"
            className="btn"
            onClick={() => {
              if (!newDeckName && decks[0]) setNewDeckName(decks[0].name);
              setShowCreateCard(true);
            }}
          >
            <Plus size={15} /> Nueva tarjeta
          </button>
          <button
            type="button"
            className="btn"
            onClick={() => setBrowserDeckId(null)}
            disabled={decks.length === 0}
          >
            <Search size={15} /> Explorar
          </button>
        </div>
      </div>

      {/* Live Streaming Import Progress Card */}
      {importProgress && (
        <div className={`anki-import-banner stage-${importProgress.stage.toLowerCase()}`}>
          <div className="anki-import-top">
            <div>
              <strong>{importProgress.fileName}</strong>
              <span className="muted" style={{ marginLeft: 10, fontSize: 12 }}>
                {importProgress.message}
              </span>
            </div>
            <strong>{importProgress.percent}%</strong>
          </div>
          <div className="anki-import-track">
            <div
              className="anki-import-fill"
              style={{ width: `${Math.max(3, importProgress.percent)}%` }}
            />
          </div>
        </div>
      )}

      {/* Visual Stats & 90-day Heatmap */}
      {stats && stats.totalCards > 0 && (
        <div className="anki-stats-panel">
          <div className="anki-kpi-row">
            <div className="anki-kpi-card">
              <span className="anki-kpi-label">Pendientes hoy</span>
              <span className="anki-kpi-value accent-amber">{stats.dueToday.toLocaleString()}</span>
            </div>
            <div className="anki-kpi-card">
              <span className="anki-kpi-label">Repasadas hoy</span>
              <span className="anki-kpi-value accent-blue">{stats.studiedToday.toLocaleString()}</span>
            </div>
            <div className="anki-kpi-card">
              <span className="anki-kpi-label">Precisión</span>
              <span className="anki-kpi-value accent-green">
                {stats.studiedToday > 0 ? `${stats.accuracyPercent}%` : '—'}
              </span>
            </div>
            <div className="anki-kpi-card">
              <span className="anki-kpi-label">Racha</span>
              <span className="anki-kpi-value">
                <Flame size={16} color="#f5ba4b" style={{ verticalAlign: 'text-bottom' }} />{' '}
                {stats.streakDays}d
              </span>
            </div>
            <div className="anki-kpi-card">
              <span className="anki-kpi-label">Total tarjetas</span>
              <span className="anki-kpi-value">{stats.totalCards.toLocaleString()}</span>
            </div>
          </div>

          {!compact && (
            <div className="anki-heatmap-wrap">
              <div className="anki-heatmap-header">
                <span>Actividad de los últimos 90 días</span>
                <span className="muted">
                  Maduras: {stats.matureCards.toLocaleString()} · Aprendiendo:{' '}
                  {stats.learningCards.toLocaleString()} · Nuevas: {stats.newCards.toLocaleString()}
                </span>
              </div>
              <div className="anki-heatmap-grid">
                {stats.heatmap.map((day) => {
                  const lvl =
                    day.count === 0
                      ? 0
                      : day.count < 10
                        ? 1
                        : day.count < 30
                          ? 2
                          : day.count < 70
                            ? 3
                            : 4;
                  return (
                    <div
                      key={day.dayKey}
                      className={`anki-heat-cell lvl-${lvl}`}
                      title={`${day.dayKey}: ${day.count} repasos (${day.correct} aciertos)`}
                    />
                  );
                })}
              </div>
            </div>
          )}
        </div>
      )}

      {/* Deck Search Bar */}
      {decks.length > 0 && (
        <div className="anki-hub-toolbar">
          <div className="anki-search-input" style={{ maxWidth: 360 }}>
            <Search size={14} />
            <input
              type="text"
              placeholder="Filtrar mazos por nombre…"
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
            />
          </div>
          <span className="muted" style={{ fontSize: 12 }}>
            {filteredDecks.length} mazo{filteredDecks.length === 1 ? '' : 's'} · Arrastrá cualquier{' '}
            <code>.apkg</code> o <code>.colpkg</code> aquí para importar
          </span>
        </div>
      )}

      {/* Decks Grid or Empty Dropzone */}
      {decks.length === 0 ? (
        <div className="anki-empty-dropzone" onClick={handlePickPackages}>
          <div className="anki-empty-icon">
            <Layers size={38} />
          </div>
          <h3>Todavía no importaste ningún mazo Anki</h3>
          <p className="muted">
            Hacé clic aquí o arrastrá un archivo <strong>.apkg</strong> o <strong>.colpkg</strong> (sin límite de tamaño). Se guarda en SQLite local con carga streaming para que vuele incluso con mazos de miles de imágenes y audios.
          </p>
          <button type="button" className="btn btn-primary" style={{ marginTop: 10 }}>
            <Upload size={15} /> Elegir archivo .apkg / .colpkg
          </button>
        </div>
      ) : (
        <div className="anki-deck-grid">
          {filteredDecks.map((deck) => {
            const dueNow = deck.reviewDueCount + deck.learningCount;
            return (
              <div key={deck.id} className="anki-deck-card">
                <div className="anki-deck-card-top">
                  <div className="anki-deck-titles">
                    {deck.parentName && (
                      <div className="anki-deck-breadcrumb">{deck.parentName}</div>
                    )}
                    <h3 className="anki-deck-name" title={deck.name}>
                      {deck.shortName}
                    </h3>
                  </div>
                  <div className="anki-deck-mastery" title="Dominio estimado del mazo">
                    {deck.masteryPercent}%
                  </div>
                </div>

                <div className="anki-deck-progress">
                  <div
                    className="anki-deck-progress-fill"
                    style={{ width: `${deck.masteryPercent}%` }}
                  />
                </div>

                <div className="anki-deck-counts">
                  <span className="count-pill pill-new" title="Tarjetas nuevas">
                    {deck.newCount.toLocaleString()} nuevas
                  </span>
                  <span className="count-pill pill-learn" title="En aprendizaje">
                    {deck.learningCount.toLocaleString()} aprend.
                  </span>
                  <span className="count-pill pill-due" title="Pendientes de repaso">
                    {dueNow.toLocaleString()} repasar
                  </span>
                </div>

                <div className="anki-deck-meta">
                  <span>{deck.totalCards.toLocaleString()} tarjetas</span>
                  {deck.mediaCount > 0 && (
                    <span>
                      <ImageIcon size={11} style={{ verticalAlign: 'middle' }} />{' '}
                      {deck.mediaCount.toLocaleString()} media
                    </span>
                  )}
                </div>

                <div className="anki-deck-actions">
                  <button
                    type="button"
                    className="btn btn-primary"
                    style={{ flex: 1 }}
                    onClick={() => setActiveStudy({ deck, mode: 'SRS' })}
                  >
                    <Play size={14} /> Estudiar
                  </button>
                  <button
                    type="button"
                    className="btn"
                    onClick={() => setActiveStudy({ deck, mode: 'QUIZ' })}
                    title="Modo Quiz de opción múltiple"
                  >
                    <HelpCircle size={14} /> Quiz
                  </button>
                  <button
                    type="button"
                    className="btn btn-icon"
                    onClick={() => setActiveStudy({ deck, mode: 'CRAM' })}
                    title="Repaso libre sin alterar fechas SRS"
                  >
                    <RotateCcw size={14} />
                  </button>
                  <button
                    type="button"
                    className="btn btn-icon"
                    onClick={() => setBrowserDeckId(deck.id)}
                    title="Explorar tarjetas del mazo"
                  >
                    <Search size={14} />
                  </button>
                  <button
                    type="button"
                    className="btn btn-icon"
                    onClick={() => handleResetDeck(deck)}
                    title="Reiniciar progreso SRS"
                  >
                    <Layers size={14} />
                  </button>
                  <button
                    type="button"
                    className="btn btn-icon"
                    style={{ color: 'var(--danger)' }}
                    onClick={() => handleDeleteDeck(deck)}
                    title="Eliminar mazo"
                  >
                    <Trash2 size={14} />
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}

      {/* Card Browser Modal */}
      {browserDeckId !== undefined && (
        <AnkiBrowserModal
          decks={decks}
          initialDeckId={browserDeckId}
          onClose={() => setBrowserDeckId(undefined)}
          onChanged={refreshData}
        />
      )}

      {/* Quick Create Card Modal */}
      {showCreateCard && (
        <div className="modal-backdrop" onClick={() => setShowCreateCard(false)}>
          <div className="modal-card" style={{ width: 520 }} onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3>Nueva tarjeta interactiva</h3>
              <button
                type="button"
                className="btn btn-icon"
                onClick={() => setShowCreateCard(false)}
              >
                <X size={16} />
              </button>
            </div>
            <form className="anki-create-form" onSubmit={handleCreateManualCard}>
              <label>
                Mazo destino
                <input
                  type="text"
                  list="anki-deck-suggestions"
                  value={newDeckName}
                  onChange={(e) => setNewDeckName(e.target.value)}
                  placeholder="Ej. Anatomía :: Sistema Nervioso"
                />
                <datalist id="anki-deck-suggestions">
                  {decks.map((d) => (
                    <option key={d.id} value={d.name} />
                  ))}
                </datalist>
              </label>

              <label className="anki-checkbox-row">
                <input
                  type="checkbox"
                  checked={newIsCloze}
                  onChange={(e) => setNewIsCloze(e.target.checked)}
                />
                <span>
                  Usar huecos Cloze (ej. <code>{'{{c1::respuesta::pista}}'}</code>)
                </span>
              </label>

              <label>
                {newIsCloze ? 'Texto con huecos Cloze' : 'Frente (pregunta)'}
                <textarea
                  rows={3}
                  required
                  value={newFront}
                  onChange={(e) => setNewFront(e.target.value)}
                  placeholder={
                    newIsCloze
                      ? 'La capital de Japón es {{c1::Tokio::ciudad}}.'
                      : '¿Cuál es la función de las mitocondrias?'
                  }
                />
              </label>

              <label>
                {newIsCloze ? 'Nota extra (opcional)' : 'Dorso (respuesta)'}
                <textarea
                  rows={3}
                  value={newBack}
                  onChange={(e) => setNewBack(e.target.value)}
                  placeholder="Admite texto, HTML y fórmulas LaTeX como \\(E = mc^2\\)"
                />
              </label>

              <label>
                Etiquetas (opcional)
                <input
                  type="text"
                  value={newTags}
                  onChange={(e) => setNewTags(e.target.value)}
                  placeholder="parcial biologia capitulo2"
                />
              </label>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 6 }}>
                <button
                  type="button"
                  className="btn"
                  onClick={() => setShowCreateCard(false)}
                >
                  Cancelar
                </button>
                <button type="submit" className="btn btn-primary">
                  <Plus size={14} /> Guardar tarjeta
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
};
