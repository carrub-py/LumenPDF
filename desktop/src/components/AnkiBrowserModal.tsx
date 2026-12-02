import React, { useCallback, useEffect, useState } from 'react';
import {
  ChevronLeft,
  ChevronRight,
  Flag,
  PauseCircle,
  PlayCircle,
  Search,
  Trash2,
  X,
} from 'lucide-react';
import type { AnkiBrowseFilter, AnkiCardView, AnkiDeckSummary } from '../types/anki';
import { renderAnkiCard } from '../utils/ankiTemplate';

interface AnkiBrowserModalProps {
  decks: AnkiDeckSummary[];
  initialDeckId?: string | null;
  onClose: () => void;
  onChanged: () => void;
}

const STATUS_OPTIONS: Array<{ id: NonNullable<AnkiBrowseFilter['status']>; label: string }> = [
  { id: 'ALL', label: 'Todas' },
  { id: 'DUE', label: 'Pendientes' },
  { id: 'NEW', label: 'Nuevas' },
  { id: 'MATURE', label: 'Maduras' },
  { id: 'FLAGGED', label: 'Marcadas' },
  { id: 'SUSPENDED', label: 'Suspendidas' },
];

export const AnkiBrowserModal: React.FC<AnkiBrowserModalProps> = ({
  decks,
  initialDeckId = null,
  onClose,
  onChanged,
}) => {
  const [deckId, setDeckId] = useState<string>(initialDeckId ?? '');
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState<NonNullable<AnkiBrowseFilter['status']>>('ALL');
  const [offset, setOffset] = useState(0);
  const [total, setTotal] = useState(0);
  const [cards, setCards] = useState<AnkiCardView[]>([]);
  const [selectedCard, setSelectedCard] = useState<AnkiCardView | null>(null);
  const [loading, setLoading] = useState(false);

  const pageSize = 40;

  const loadPage = useCallback(async () => {
    setLoading(true);
    try {
      const res = await window.lumenApi.ankiBrowseCards({
        deckId: deckId || null,
        query,
        status,
        offset,
        limit: pageSize,
      });
      setTotal(res.total);
      setCards(res.cards);
      setSelectedCard((prev) => {
        if (!prev) return res.cards[0] ?? null;
        return res.cards.find((c) => c.id === prev.id) ?? res.cards[0] ?? null;
      });
    } finally {
      setLoading(false);
    }
  }, [deckId, query, status, offset]);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      loadPage();
    }, 150);
    return () => window.clearTimeout(timer);
  }, [loadPage]);

  const handleFlag = async (card: AnkiCardView) => {
    await window.lumenApi.ankiToggleFlag(card.id);
    await loadPage();
    onChanged();
  };

  const handleSuspend = async (card: AnkiCardView) => {
    await window.lumenApi.ankiToggleSuspend(card.id);
    await loadPage();
    onChanged();
  };

  const handleDelete = async (card: AnkiCardView) => {
    if (!window.confirm('¿Eliminar esta tarjeta permanentemente?')) return;
    await window.lumenApi.ankiDeleteCard(card.id);
    await loadPage();
    onChanged();
  };

  const selectedRendered = selectedCard ? renderAnkiCard(selectedCard) : null;
  const pageCount = Math.max(1, Math.ceil(total / pageSize));
  const currentPage = Math.floor(offset / pageSize) + 1;

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div
        className="modal-card anki-browser-modal"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="modal-header">
          <div>
            <h3>Explorador de tarjetas Anki</h3>
            <p className="muted" style={{ margin: '2px 0 0', fontSize: 12 }}>
              Búsqueda instantánea paginada en SQLite ({total.toLocaleString()} resultados)
            </p>
          </div>
          <button type="button" className="btn btn-icon" onClick={onClose}>
            <X size={16} />
          </button>
        </div>

        <div className="anki-browser-filters">
          <div className="anki-search-input">
            <Search size={14} />
            <input
              type="text"
              placeholder="Buscar texto, concepto o etiqueta…"
              value={query}
              onChange={(e) => {
                setQuery(e.target.value);
                setOffset(0);
              }}
            />
          </div>

          <select
            className="input-select"
            value={deckId}
            onChange={(e) => {
              setDeckId(e.target.value);
              setOffset(0);
            }}
          >
            <option value="">Todos los mazos</option>
            {decks.map((d) => (
              <option key={d.id} value={d.id}>
                {d.name} ({d.totalCards.toLocaleString()})
              </option>
            ))}
          </select>

          <div className="anki-filter-pills">
            {STATUS_OPTIONS.map((opt) => (
              <button
                key={opt.id}
                type="button"
                className={`anki-pill ${status === opt.id ? 'active' : ''}`}
                onClick={() => {
                  setStatus(opt.id);
                  setOffset(0);
                }}
              >
                {opt.label}
              </button>
            ))}
          </div>
        </div>

        <div className="anki-browser-body">
          <div className="anki-browser-list">
            {loading && cards.length === 0 ? (
              <div className="anki-empty-mini">Buscando tarjetas…</div>
            ) : cards.length === 0 ? (
              <div className="anki-empty-mini">No hay tarjetas que coincidan con el filtro.</div>
            ) : (
              cards.map((card) => {
                const r = renderAnkiCard(card);
                return (
                  <button
                    key={card.id}
                    type="button"
                    className={`anki-browser-row ${selectedCard?.id === card.id ? 'active' : ''} ${card.suspended ? 'suspended' : ''}`}
                    onClick={() => setSelectedCard(card)}
                  >
                    <div className="anki-browser-row-top">
                      <span className={`anki-state-dot state-${card.state.toLowerCase()}`} />
                      <span className="anki-browser-front">{r.plainFrontPreview}</span>
                      {card.flagged && <Flag size={12} color="#f5ba4b" />}
                    </div>
                    <div className="anki-browser-row-meta">
                      <span>{card.deckName.split('::').pop()}</span>
                      <span>
                        {card.suspended
                          ? 'Suspendida'
                          : card.state === 'REVIEW'
                            ? `${Math.round(card.intervalDays)}d`
                            : card.state === 'NEW'
                              ? 'Nueva'
                              : 'Aprendiendo'}
                      </span>
                    </div>
                  </button>
                );
              })
            )}
          </div>

          <div className="anki-browser-preview">
            {selectedCard && selectedRendered ? (
              <>
                <div className="anki-browser-preview-bar">
                  <div>
                    <div style={{ fontWeight: 600, fontSize: 13 }}>{selectedCard.deckName}</div>
                    <div className="muted" style={{ fontSize: 11 }}>
                      {selectedCard.modelName} · Repasos: {selectedCard.reps} · Errores: {selectedCard.lapses}
                    </div>
                  </div>
                  <div style={{ display: 'flex', gap: 6 }}>
                    <button
                      type="button"
                      className={`btn ${selectedCard.flagged ? 'btn-primary' : ''}`}
                      onClick={() => handleFlag(selectedCard)}
                      title="Marcar tarjeta"
                    >
                      <Flag size={13} /> {selectedCard.flagged ? 'Marcada' : 'Marcar'}
                    </button>
                    <button
                      type="button"
                      className="btn"
                      onClick={() => handleSuspend(selectedCard)}
                      title={selectedCard.suspended ? 'Reactivar' : 'Suspender'}
                    >
                      {selectedCard.suspended ? <PlayCircle size={13} /> : <PauseCircle size={13} />}
                      {selectedCard.suspended ? 'Reactivar' : 'Suspender'}
                    </button>
                    <button
                      type="button"
                      className="btn"
                      onClick={() => handleDelete(selectedCard)}
                      title="Eliminar tarjeta"
                      style={{ color: 'var(--danger)' }}
                    >
                      <Trash2 size={13} />
                    </button>
                  </div>
                </div>

                {selectedRendered.scopedCss && <style>{selectedRendered.scopedCss}</style>}
                <div className="anki-preview-section">
                  <div className="anki-preview-label">FRENTE</div>
                  <div
                    className="anki-card-content"
                    dangerouslySetInnerHTML={{ __html: selectedRendered.frontHtml }}
                  />
                </div>
                <div className="anki-preview-section">
                  <div className="anki-preview-label">RESPUESTA</div>
                  <div
                    className="anki-card-content"
                    dangerouslySetInnerHTML={{ __html: selectedRendered.backHtml }}
                  />
                </div>
                {selectedCard.tags.length > 0 && (
                  <div className="anki-tag-row">
                    {selectedCard.tags.map((t) => (
                      <span key={t} className="anki-tag-chip">
                        #{t}
                      </span>
                    ))}
                  </div>
                )}
              </>
            ) : (
              <div className="anki-empty-mini">Seleccioná una tarjeta para previsualizarla.</div>
            )}
          </div>
        </div>

        <div className="anki-browser-footer">
          <span className="muted" style={{ fontSize: 12 }}>
            Página {currentPage} de {pageCount} ({total.toLocaleString()} tarjetas)
          </span>
          <div style={{ display: 'flex', gap: 6 }}>
            <button
              type="button"
              className="btn"
              disabled={offset === 0}
              onClick={() => setOffset((o) => Math.max(0, o - pageSize))}
            >
              <ChevronLeft size={14} /> Anterior
            </button>
            <button
              type="button"
              className="btn"
              disabled={offset + pageSize >= total}
              onClick={() => setOffset((o) => o + pageSize)}
            >
              Siguiente <ChevronRight size={14} />
            </button>
          </div>
        </div>
      </div>
    </div>
  );
};
