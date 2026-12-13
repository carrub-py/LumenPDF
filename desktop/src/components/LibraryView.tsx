import React, { useEffect, useMemo, useState } from 'react';
import {
  BookOpen,
  Bookmark,
  CloudDownload,
  CloudUpload,
  FileText,
  Flame,
  FolderOpen,
  FolderPlus,
  Grid2X2,
  History,
  Info,
  List,
  Moon,
  PenTool,
  Play,
  Plus,
  Search,
  Sparkles,
  Star,
  Sun,
  Trash2,
  Wrench,
  X,
} from 'lucide-react';
import {
  isMarkdownDocument,
  LUMEN_COLLECTION_COLORS,
  LibrarySection,
  LibrarySort,
  LumenDatabaseState,
  PdfCollection,
  PdfDocumentRecord,
} from '../types/lumen';
import {
  argbToHex,
  computeReadingStats,
  formatFileSize,
  formatReadingDuration,
} from '../utils/geometry';

interface LibraryViewProps {
  db: LumenDatabaseState;
  onOpenDocument: (docId: string) => void;
  onImportPdfs: (collectionId: string | null) => void;
  onImportFolder: (collectionId: string | null) => void;
  onCreateSampleGuide: () => void;
  onToggleFavorite: (docId: string) => void;
  onRenameDocument: (docId: string, newTitle: string) => void;
  onAssignCollection: (docId: string, collectionId: string | null) => void;
  onDeleteDocument: (doc: PdfDocumentRecord) => void;
  onCreateCollection: (name: string, colorArgb: number) => void;
  onDeleteCollection: (collectionId: string) => void;
  onToggleAppTheme: () => void;
  onExportBackup: () => void;
  onImportBackup: () => void;
  onOpenToolbox: () => void;
}

export const LibraryView: React.FC<LibraryViewProps> = ({
  db,
  onOpenDocument,
  onImportPdfs,
  onImportFolder,
  onCreateSampleGuide,
  onToggleFavorite,
  onRenameDocument,
  onAssignCollection,
  onDeleteDocument,
  onCreateCollection,
  onDeleteCollection,
  onToggleAppTheme,
  onExportBackup,
  onImportBackup,
  onOpenToolbox,
}) => {
  const [section, setSection] = useState<LibrarySection>('ALL');
  const [selectedCollectionId, setSelectedCollectionId] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [sort, setSort] = useState<LibrarySort>('RECENT');
  const [isGrid, setIsGrid] = useState(true);
  const [thumbnails, setThumbnails] = useState<Record<string, string>>({});

  // Dialog states
  const [showNewColModal, setShowNewColModal] = useState(false);
  const [newColName, setNewColName] = useState('');
  const [newColColor, setNewColColor] = useState(LUMEN_COLLECTION_COLORS[0]);
  const [showStatsModal, setShowStatsModal] = useState(false);
  const [renameTarget, setRenameTarget] = useState<PdfDocumentRecord | null>(null);
  const [renameText, setRenameText] = useState('');
  const [moveTarget, setMoveTarget] = useState<PdfDocumentRecord | null>(null);
  const [inspectTarget, setInspectTarget] = useState<PdfDocumentRecord | null>(null);

  const stats = useMemo(() => computeReadingStats(db), [db]);

  const countsByDoc = useMemo(() => {
    const strokes = new Map<string, number>();
    const notes = new Map<string, number>();
    const bookmarks = new Map<string, number>();
    db.strokes.forEach((s) => strokes.set(s.documentId, (strokes.get(s.documentId) || 0) + 1));
    db.notes.forEach((n) => notes.set(n.documentId, (notes.get(n.documentId) || 0) + 1));
    db.bookmarks.forEach((b) => bookmarks.set(b.documentId, (bookmarks.get(b.documentId) || 0) + 1));
    return { strokes, notes, bookmarks };
  }, [db.strokes, db.notes, db.bookmarks]);

  // Load cached cover thumbnails lazily
  useEffect(() => {
    let active = true;
    (async () => {
      for (const doc of db.documents) {
        if (thumbnails[doc.id]) continue;
        const dataUrl = await window.lumenApi.readThumbnail(doc.id);
        if (active && dataUrl) {
          setThumbnails((prev) => ({ ...prev, [doc.id]: dataUrl }));
        }
      }
    })();
    return () => {
      active = false;
    };
  }, [db.documents]);

  const filteredDocs = useMemo(() => {
    const q = search.trim().toLowerCase();
    const list = db.documents.filter((doc) => {
      const annCount = (countsByDoc.strokes.get(doc.id) || 0) + (countsByDoc.notes.get(doc.id) || 0);
      const bmCount = countsByDoc.bookmarks.get(doc.id) || 0;
      const matchesSection = selectedCollectionId
        ? doc.collectionId === selectedCollectionId
        : section === 'ALL'
          ? true
          : section === 'RECENT'
            ? doc.lastOpenedAt > 0
            : section === 'FAVORITES'
              ? doc.isFavorite
              : annCount > 0 || bmCount > 0;
      const matchesQuery = !q || doc.title.toLowerCase().includes(q);
      return matchesSection && matchesQuery;
    });

    return [...list].sort((a, b) => {
      if (sort === 'TITLE') return a.title.localeCompare(b.title);
      if (sort === 'ADDED') return b.addedAt - a.addedAt;
      if (sort === 'PROGRESS') {
        const pa = a.pageCount > 0 ? (a.currentPage + 1) / a.pageCount : 0;
        const pb = b.pageCount > 0 ? (b.currentPage + 1) / b.pageCount : 0;
        return pb - pa;
      }
      return b.lastOpenedAt - a.lastOpenedAt || b.addedAt - a.addedAt;
    });
  }, [db.documents, section, selectedCollectionId, search, sort, countsByDoc]);

  const continueDoc = useMemo(() => {
    if (selectedCollectionId || search.trim() || (section !== 'ALL' && section !== 'RECENT')) return null;
    if (db.documents.length === 0) return null;
    return [...db.documents].sort((a, b) => b.lastOpenedAt - a.lastOpenedAt)[0];
  }, [db.documents, selectedCollectionId, search, section]);

  const progressOf = (doc: PdfDocumentRecord) =>
    doc.pageCount > 0 ? Math.min(1, (doc.currentPage + 1) / doc.pageCount) : 0;

  return (
    <div className="library-layout">
      {/* Left Sidebar */}
      <aside className="library-sidebar">
        <div className="brand-row">
          <div className="brand-badge">
            <BookOpen size={20} />
          </div>
          <div>
            <div style={{ fontSize: 17, fontWeight: 700, letterSpacing: '-0.2px' }}>LumenPDF PC</div>
            <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
              {db.documents.length} documento{db.documents.length === 1 ? '' : 's'}
            </div>
          </div>
        </div>

        <button
          type="button"
          className="btn btn-primary"
          style={{ width: '100%', height: 40 }}
          onClick={() => onImportPdfs(selectedCollectionId)}
        >
          <Plus size={17} /> Agregar PDF / MD
        </button>

        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 6 }}>
          <button
            type="button"
            className="btn"
            style={{ fontSize: 12, padding: '7px 8px' }}
            onClick={() => onImportFolder(selectedCollectionId)}
          >
            <FolderOpen size={14} /> Carpeta
          </button>
          <button
            type="button"
            className="btn"
            style={{ fontSize: 12, padding: '7px 8px' }}
            onClick={onOpenToolbox}
          >
            <Wrench size={14} /> Herram.
          </button>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 2, marginTop: 4 }}>
          {(
            [
              ['ALL', 'Biblioteca', FileText],
              ['RECENT', 'Recientes', History],
              ['FAVORITES', 'Favoritos', Star],
              ['ANNOTATED', 'Con marcas', PenTool],
            ] as const
          ).map(([id, label, IconComp]) => (
            <button
              key={id}
              type="button"
              className={`nav-item ${!selectedCollectionId && section === id ? 'active' : ''}`}
              onClick={() => {
                setSelectedCollectionId(null);
                setSection(id);
              }}
            >
              <IconComp size={16} />
              <span>{label}</span>
            </button>
          ))}
        </div>

        <div style={{ height: 1, background: 'var(--border)', margin: '4px 0' }} />

        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', padding: '0 6px' }}>
          <span style={{ fontSize: 11, fontWeight: 700, color: 'var(--text-muted)', letterSpacing: '0.6px' }}>
            COLECCIONES
          </span>
          <button
            type="button"
            className="icon-btn"
            style={{ width: 26, height: 26, color: 'var(--primary)' }}
            title="Nueva colección"
            onClick={() => setShowNewColModal(true)}
          >
            <FolderPlus size={15} />
          </button>
        </div>

        <div style={{ flex: 1, overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: 2 }}>
          {db.collections.length === 0 ? (
            <div style={{ fontSize: 12, color: 'var(--text-muted)', padding: '6px 8px', lineHeight: 1.45 }}>
              Agrupá tus apuntes, libros o trabajos por colección.
            </div>
          ) : (
            db.collections.map((col: PdfCollection) => {
              const count = db.documents.filter((d) => d.collectionId === col.id).length;
              const active = selectedCollectionId === col.id;
              return (
                <div
                  key={col.id}
                  className={`nav-item ${active ? 'active' : ''}`}
                  style={{ justifyContent: 'space-between', padding: '7px 10px' }}
                  onClick={() => setSelectedCollectionId(col.id)}
                >
                  <span style={{ display: 'flex', alignItems: 'center', gap: 9, minWidth: 0 }}>
                    <span
                      style={{
                        width: 10,
                        height: 10,
                        borderRadius: 99,
                        background: argbToHex(col.colorArgb),
                        flexShrink: 0,
                      }}
                    />
                    <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                      {col.name}
                    </span>
                  </span>
                  <span style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
                    {count > 0 && <span style={{ fontSize: 11.5, color: 'var(--text-muted)' }}>{count}</span>}
                    <button
                      type="button"
                      className="tab-close"
                      title="Eliminar colección"
                      onClick={(e) => {
                        e.stopPropagation();
                        if (selectedCollectionId === col.id) setSelectedCollectionId(null);
                        onDeleteCollection(col.id);
                      }}
                    >
                      <X size={13} />
                    </button>
                  </span>
                </div>
              );
            })
          )}
        </div>

        {/* Reading Stats & Android Sync Widget */}
        <div
          onClick={() => setShowStatsModal(true)}
          style={{
            padding: 12,
            borderRadius: 14,
            background: 'var(--surface-2)',
            border: '1px solid var(--border)',
            cursor: 'pointer',
            display: 'flex',
            flexDirection: 'column',
            gap: 5,
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
            <strong style={{ fontSize: 12.5 }}>Tu lectura y Sync</strong>
            {stats.streakDays > 0 && (
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 3, fontSize: 12, color: '#FF9800', fontWeight: 700 }}>
                <Flame size={14} /> {stats.streakDays}d
              </span>
            )}
          </div>
          <div style={{ fontSize: 11.5, color: 'var(--text-muted)' }}>
            Hoy: {formatReadingDuration(stats.todaySeconds)} • Total: {formatReadingDuration(stats.totalSeconds)}
          </div>
          <div style={{ fontSize: 11.5, color: 'var(--primary)', fontWeight: 600 }}>
            Respaldo / Sync Android →
          </div>
        </div>
      </aside>

      {/* Main Content */}
      <div className="library-main">
        <div className="library-toolbar">
          <div style={{ position: 'relative', flex: 1, maxWidth: 460 }}>
            <Search
              size={16}
              style={{
                position: 'absolute',
                left: 11,
                top: '50%',
                transform: 'translateY(-50%)',
                color: 'var(--text-muted)',
              }}
            />
            <input
              className="input"
              style={{ paddingLeft: 34 }}
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              placeholder="Buscar PDFs o Markdown (.md)... (o arrastrá archivos acá)"
            />
          </div>

          <select
            className="input"
            style={{ width: 155 }}
            value={sort}
            onChange={(e) => setSort(e.target.value as LibrarySort)}
          >
            <option value="RECENT">Más recientes</option>
            <option value="TITLE">Nombre A–Z</option>
            <option value="ADDED">Últimos agregados</option>
            <option value="PROGRESS">Mayor progreso</option>
          </select>

          <button
            type="button"
            className="icon-btn"
            title={isGrid ? 'Cambiar a lista' : 'Cambiar a cuadrícula'}
            onClick={() => setIsGrid((v) => !v)}
          >
            {isGrid ? <List size={18} /> : <Grid2X2 size={18} />}
          </button>

          <button
            type="button"
            className="icon-btn"
            title="Cambiar tema claro/oscuro"
            onClick={onToggleAppTheme}
          >
            {db.preferences.appDarkMode ? <Sun size={18} /> : <Moon size={18} />}
          </button>
        </div>

        <div className="library-scroll">
          {continueDoc && (
            <div className="continue-card" onClick={() => onOpenDocument(continueDoc.id)}>
              <div
                style={{
                  width: 68,
                  height: 92,
                  borderRadius: 10,
                  overflow: 'hidden',
                  background: 'var(--surface-2)',
                  flexShrink: 0,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                }}
              >
                {thumbnails[continueDoc.id] ? (
                  <img src={thumbnails[continueDoc.id]} alt="" style={{ width: '100%', height: '100%', objectFit: 'cover' }} />
                ) : (
                  <FileText size={28} color="var(--primary)" />
                )}
              </div>
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ fontSize: 11, fontWeight: 700, color: 'var(--primary)', letterSpacing: '0.6px' }}>
                  CONTINUAR LEYENDO
                </div>
                <div style={{ fontSize: 17, fontWeight: 700, margin: '4px 0', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                  {continueDoc.title}
                </div>
                <div style={{ fontSize: 12.5, color: 'var(--text-muted)', marginBottom: 10 }}>
                  Página {continueDoc.currentPage + 1} de {continueDoc.pageCount || '?'}
                  {continueDoc.totalReadSeconds >= 60 ? `  •  ${formatReadingDuration(continueDoc.totalReadSeconds)}` : ''}
                  {((countsByDoc.strokes.get(continueDoc.id) || 0) + (countsByDoc.notes.get(continueDoc.id) || 0)) > 0
                    ? `  •  ${(countsByDoc.strokes.get(continueDoc.id) || 0) + (countsByDoc.notes.get(continueDoc.id) || 0)} marcas`
                    : ''}
                </div>
                <div className="progress-track" style={{ height: 6 }}>
                  <div className="progress-fill" style={{ width: `${Math.round(progressOf(continueDoc) * 100)}%` }} />
                </div>
              </div>
              <button type="button" className="btn btn-primary" style={{ height: 40, padding: '0 18px' }}>
                <Play size={15} /> Abrir
              </button>
            </div>
          )}

          {filteredDocs.length === 0 ? (
            <div style={{ textAlign: 'center', padding: '72px 24px', color: 'var(--text-muted)' }}>
              <BookOpen size={54} style={{ opacity: 0.45, marginBottom: 12 }} color="var(--primary)" />
              <h3 style={{ margin: '0 0 8px', color: 'var(--text)' }}>
                {search ? 'No se encontraron PDFs con ese nombre' : 'Tu biblioteca de PC está lista'}
              </h3>
              <p style={{ margin: '0 auto 18px', maxWidth: 440, fontSize: 13.5, lineHeight: 1.5 }}>
                {search
                  ? 'Probá con otra palabra o limpiá el buscador.'
                  : 'Arrastrá cualquier PDF desde el Explorador de Windows acá mismo, o usá los botones para importar archivos o carpetas.'}
              </p>
              {!search && (
                <div style={{ display: 'flex', justifyContent: 'center', gap: 10, flexWrap: 'wrap' }}>
                  <button type="button" className="btn btn-primary" onClick={() => onImportPdfs(selectedCollectionId)}>
                    <Plus size={16} /> Agregar PDFs
                  </button>
                  <button type="button" className="btn" onClick={() => onImportFolder(selectedCollectionId)}>
                    <FolderOpen size={16} /> Importar carpeta
                  </button>
                  <button type="button" className="btn" onClick={onCreateSampleGuide}>
                    <Sparkles size={16} /> Abrir guía de práctica
                  </button>
                </div>
              )}
            </div>
          ) : isGrid ? (
            <div className="pdf-grid">
              {filteredDocs.map((doc) => {
                const ann = (countsByDoc.strokes.get(doc.id) || 0) + (countsByDoc.notes.get(doc.id) || 0);
                const bms = countsByDoc.bookmarks.get(doc.id) || 0;
                const col = db.collections.find((c) => c.id === doc.collectionId);
                return (
                  <div key={doc.id} className="pdf-card" onClick={() => onOpenDocument(doc.id)}>
                    <div className="pdf-thumb-box">
                      {thumbnails[doc.id] ? (
                        <img src={thumbnails[doc.id]} alt={doc.title} />
                      ) : (
                        <FileText size={40} color="var(--primary)" style={{ opacity: 0.5 }} />
                      )}

                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          onToggleFavorite(doc.id);
                        }}
                        style={{
                          position: 'absolute',
                          top: 8,
                          right: 8,
                          width: 30,
                          height: 30,
                          borderRadius: 99,
                          border: 'none',
                          background: 'rgba(10,14,22,0.58)',
                          color: doc.isFavorite ? '#FFD54F' : '#FFFFFF',
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          cursor: 'pointer',
                        }}
                        title="Favorito"
                      >
                        <Star size={15} fill={doc.isFavorite ? '#FFD54F' : 'none'} />
                      </button>

                      {(ann > 0 || bms > 0) && (
                        <div
                          style={{
                            position: 'absolute',
                            bottom: 8,
                            left: 8,
                            display: 'flex',
                            gap: 6,
                            padding: '3px 7px',
                            borderRadius: 7,
                            background: 'rgba(10,14,22,0.72)',
                            color: '#fff',
                            fontSize: 11,
                            fontWeight: 600,
                          }}
                        >
                          {ann > 0 && (
                            <span style={{ display: 'inline-flex', alignItems: 'center', gap: 3 }}>
                              <PenTool size={11} color="#FFEB3B" /> {ann}
                            </span>
                          )}
                          {bms > 0 && (
                            <span style={{ display: 'inline-flex', alignItems: 'center', gap: 3 }}>
                              <Bookmark size={11} color="#82B1FF" /> {bms}
                            </span>
                          )}
                        </div>
                      )}

                      <div className="progress-track" style={{ position: 'absolute', bottom: 0, left: 0, borderRadius: 0 }}>
                        <div className="progress-fill" style={{ width: `${Math.round(progressOf(doc) * 100)}%` }} />
                      </div>
                    </div>

                    <div style={{ padding: '10px 12px 11px', display: 'flex', flexDirection: 'column', gap: 4 }}>
                      <div
                        style={{
                          fontSize: 13.5,
                          fontWeight: 600,
                          lineHeight: 1.3,
                          display: '-webkit-box',
                          WebkitLineClamp: 2,
                          WebkitBoxOrient: 'vertical',
                          overflow: 'hidden',
                          minHeight: 35,
                        }}
                      >
                        {doc.title}
                      </div>
                      <div style={{ fontSize: 11.5, color: 'var(--text-muted)', display: 'flex', alignItems: 'center', gap: 6 }}>
                        {isMarkdownDocument(doc) && <span className="doc-format-badge">MD</span>}
                        <span>
                          {isMarkdownDocument(doc) ? 'Sec.' : 'Pág.'} {doc.currentPage + 1}/{doc.pageCount || '?'}
                          {doc.fileSizeBytes ? ` • ${formatFileSize(doc.fileSizeBytes)}` : ''}
                        </span>
                      </div>
                      {col && (
                        <div style={{ fontSize: 11, color: argbToHex(col.colorArgb), fontWeight: 600 }}>
                          ● {col.name}
                        </div>
                      )}
                      <div
                        style={{ display: 'flex', justifyContent: 'flex-end', gap: 2, marginTop: 4 }}
                        onClick={(e) => e.stopPropagation()}
                      >
                        <button type="button" className="icon-btn" style={{ width: 26, height: 26 }} title="Detalles" onClick={() => setInspectTarget(doc)}>
                          <Info size={13} />
                        </button>
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ width: 26, height: 26 }}
                          title="Renombrar"
                          onClick={() => {
                            setRenameTarget(doc);
                            setRenameText(doc.title);
                          }}
                        >
                          <PenTool size={13} />
                        </button>
                        <button type="button" className="icon-btn" style={{ width: 26, height: 26 }} title="Mover a colección" onClick={() => setMoveTarget(doc)}>
                          <FolderOpen size={13} />
                        </button>
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ width: 26, height: 26, color: 'var(--danger)' }}
                          title="Quitar de biblioteca"
                          onClick={() => onDeleteDocument(doc)}
                        >
                          <Trash2 size={13} />
                        </button>
                      </div>
                    </div>
                  </div>
                );
              })}
            </div>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              {filteredDocs.map((doc) => {
                const ann = (countsByDoc.strokes.get(doc.id) || 0) + (countsByDoc.notes.get(doc.id) || 0);
                return (
                  <div
                    key={doc.id}
                    onClick={() => onOpenDocument(doc.id)}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: 14,
                      padding: '10px 14px',
                      borderRadius: 12,
                      background: 'var(--surface)',
                      border: '1px solid var(--border)',
                      cursor: 'pointer',
                    }}
                  >
                    {isMarkdownDocument(doc) ? (
                      <span className="doc-format-badge">MD</span>
                    ) : (
                      <FileText size={22} color="var(--primary)" />
                    )}
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <div style={{ fontWeight: 600, fontSize: 14, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                        {doc.title}
                      </div>
                      <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                        {isMarkdownDocument(doc) ? 'Sec.' : 'Pág.'} {doc.currentPage + 1}/{doc.pageCount || '?'} • {formatFileSize(doc.fileSizeBytes)}
                        {ann > 0 ? ` • ${ann} marcas` : ''}
                      </div>
                    </div>
                    <div style={{ width: 120 }}>
                      <div className="progress-track">
                        <div className="progress-fill" style={{ width: `${Math.round(progressOf(doc) * 100)}%` }} />
                      </div>
                    </div>
                    <div style={{ display: 'flex', gap: 4 }} onClick={(e) => e.stopPropagation()}>
                      <button type="button" className="icon-btn" onClick={() => onToggleFavorite(doc.id)}>
                        <Star size={16} color={doc.isFavorite ? '#FFD54F' : 'var(--text-muted)'} fill={doc.isFavorite ? '#FFD54F' : 'none'} />
                      </button>
                      <button type="button" className="icon-btn" onClick={() => setInspectTarget(doc)}>
                        <Info size={16} />
                      </button>
                      <button type="button" className="icon-btn" style={{ color: 'var(--danger)' }} onClick={() => onDeleteDocument(doc)}>
                        <Trash2 size={16} />
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      </div>

      {/* Create Collection Modal */}
      {showNewColModal && (
        <div className="modal-backdrop" onClick={() => setShowNewColModal(false)}>
          <div className="modal-card" style={{ maxWidth: 420 }} onClick={(e) => e.stopPropagation()}>
            <h3 style={{ marginTop: 0 }}>Nueva colección</h3>
            <input
              className="input"
              autoFocus
              value={newColName}
              onChange={(e) => setNewColName(e.target.value)}
              placeholder="Ej. Facultad, Libros, Trabajo..."
              onKeyDown={(e) => {
                if (e.key === 'Enter' && newColName.trim()) {
                  onCreateCollection(newColName.trim(), newColColor);
                  setNewColName('');
                  setShowNewColModal(false);
                }
              }}
            />
            <div style={{ display: 'flex', gap: 10, margin: '14px 0 18px' }}>
              {LUMEN_COLLECTION_COLORS.map((argb) => (
                <button
                  key={argb}
                  type="button"
                  className={`swatch ${newColColor === argb ? 'active' : ''}`}
                  style={{ background: argbToHex(argb), width: 28, height: 28 }}
                  onClick={() => setNewColColor(argb)}
                />
              ))}
            </div>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
              <button type="button" className="btn" onClick={() => setShowNewColModal(false)}>
                Cancelar
              </button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={!newColName.trim()}
                onClick={() => {
                  onCreateCollection(newColName.trim(), newColColor);
                  setNewColName('');
                  setShowNewColModal(false);
                }}
              >
                Crear
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Rename Modal */}
      {renameTarget && (
        <div className="modal-backdrop" onClick={() => setRenameTarget(null)}>
          <div className="modal-card" style={{ maxWidth: 420 }} onClick={(e) => e.stopPropagation()}>
            <h3 style={{ marginTop: 0 }}>Renombrar PDF</h3>
            <input
              className="input"
              autoFocus
              value={renameText}
              onChange={(e) => setRenameText(e.target.value)}
            />
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8, marginTop: 16 }}>
              <button type="button" className="btn" onClick={() => setRenameTarget(null)}>
                Cancelar
              </button>
              <button
                type="button"
                className="btn btn-primary"
                disabled={!renameText.trim()}
                onClick={() => {
                  onRenameDocument(renameTarget.id, renameText.trim());
                  setRenameTarget(null);
                }}
              >
                Guardar
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Move to Collection Modal */}
      {moveTarget && (
        <div className="modal-backdrop" onClick={() => setMoveTarget(null)}>
          <div className="modal-card" style={{ maxWidth: 420 }} onClick={(e) => e.stopPropagation()}>
            <h3 style={{ marginTop: 0 }}>Mover a colección</h3>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 6, marginBottom: 14 }}>
              <button
                type="button"
                className={`nav-item ${moveTarget.collectionId === null ? 'active' : ''}`}
                onClick={() => {
                  onAssignCollection(moveTarget.id, null);
                  setMoveTarget(null);
                }}
              >
                Sin colección
              </button>
              {db.collections.map((c) => (
                <button
                  key={c.id}
                  type="button"
                  className={`nav-item ${moveTarget.collectionId === c.id ? 'active' : ''}`}
                  onClick={() => {
                    onAssignCollection(moveTarget.id, c.id);
                    setMoveTarget(null);
                  }}
                >
                  <span style={{ width: 10, height: 10, borderRadius: 99, background: argbToHex(c.colorArgb) }} />
                  {c.name}
                </button>
              ))}
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between' }}>
              <button
                type="button"
                className="btn"
                onClick={() => {
                  setMoveTarget(null);
                  setShowNewColModal(true);
                }}
              >
                + Nueva colección
              </button>
              <button type="button" className="btn" onClick={() => setMoveTarget(null)}>
                Cerrar
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Document Details Modal */}
      {inspectTarget && (
        <div className="modal-backdrop" onClick={() => setInspectTarget(null)}>
          <div className="modal-card" style={{ maxWidth: 480 }} onClick={(e) => e.stopPropagation()}>
            <h3 style={{ marginTop: 0 }}>{inspectTarget.title}</h3>
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8, fontSize: 13.5, marginBottom: 16 }}>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>Páginas</span>
                <strong>{inspectTarget.pageCount}</strong>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>Progreso</span>
                <strong>
                  Pág. {inspectTarget.currentPage + 1} ({Math.round(progressOf(inspectTarget) * 100)}%)
                </strong>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>Tiempo leído</span>
                <strong>{formatReadingDuration(inspectTarget.totalReadSeconds)}</strong>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>Tamaño</span>
                <strong>{formatFileSize(inspectTarget.fileSizeBytes) || '—'}</strong>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>Trazos / Notas / Marcadores</span>
                <strong>
                  {countsByDoc.strokes.get(inspectTarget.id) || 0} / {countsByDoc.notes.get(inspectTarget.id) || 0} /{' '}
                  {countsByDoc.bookmarks.get(inspectTarget.id) || 0}
                </strong>
              </div>
              <div style={{ fontSize: 11.5, color: 'var(--text-muted)', wordBreak: 'break-all', marginTop: 4 }}>
                {inspectTarget.filePath}
              </div>
            </div>
            <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
              <button
                type="button"
                className="btn"
                onClick={() => window.lumenApi.revealFile(inspectTarget.filePath)}
              >
                Ver en carpeta
              </button>
              <div style={{ display: 'flex', gap: 8 }}>
                <button type="button" className="btn" onClick={() => setInspectTarget(null)}>
                  Cerrar
                </button>
                <button
                  type="button"
                  className="btn btn-primary"
                  onClick={() => {
                    onOpenDocument(inspectTarget.id);
                    setInspectTarget(null);
                  }}
                >
                  Abrir PDF
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* Stats & Android Sync Backup Modal */}
      {showStatsModal && (
        <div className="modal-backdrop" onClick={() => setShowStatsModal(false)}>
          <div className="modal-card" style={{ maxWidth: 480 }} onClick={(e) => e.stopPropagation()}>
            <h3 style={{ marginTop: 0 }}>Estadísticas y Sincronización con Android</h3>
            <div
              style={{
                padding: 14,
                borderRadius: 14,
                background: 'var(--surface-2)',
                display: 'flex',
                flexDirection: 'column',
                gap: 8,
                fontSize: 13.5,
                marginBottom: 14,
              }}
            >
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>Lectura hoy</span>
                <strong>{formatReadingDuration(stats.todaySeconds)}</strong>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>Tiempo total leído</span>
                <strong>{formatReadingDuration(stats.totalSeconds)}</strong>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>Racha activa</span>
                <strong>{stats.streakDays} día{stats.streakDays === 1 ? '' : 's'}</strong>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ color: 'var(--text-muted)' }}>PDFs / Anotaciones guardadas</span>
                <strong>
                  {stats.totalDocuments} / {stats.totalAnnotations}
                </strong>
              </div>
            </div>
            <p style={{ fontSize: 12.5, color: 'var(--text-muted)', lineHeight: 1.5, marginTop: 0 }}>
              El archivo de respaldo <code>.json</code> usa el <strong>mismo formato que LumenPDF en Android (celular o tablet)</strong>. Podés exportar tus marcas en tu Android (por Drive o cable) e importarlas acá, o al revés.
            </p>
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10, marginBottom: 14 }}>
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => {
                  setShowStatsModal(false);
                  onExportBackup();
                }}
              >
                <CloudUpload size={16} /> Exportar respaldo
              </button>
              <button
                type="button"
                className="btn"
                onClick={() => {
                  setShowStatsModal(false);
                  onImportBackup();
                }}
              >
                <CloudDownload size={16} /> Importar respaldo
              </button>
            </div>
            <div style={{ display: 'flex', justifyContent: 'flex-end' }}>
              <button type="button" className="btn" onClick={() => setShowStatsModal(false)}>
                Cerrar
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
