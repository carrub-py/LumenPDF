import {
  AnnotationStroke,
  LumenBackupPayload,
  LumenDatabaseState,
  NormalizedPoint,
} from '../types/lumen';

export interface BidirectionalMergeResult {
  nextState: LumenDatabaseState;
  collectionsMerged: number;
  annotationsAddedOrUpdated: number;
  bookmarksMerged: number;
}

const NINETY_DAYS_MS = 90 * 24 * 60 * 60 * 1000;

/**
 * Conflict-free bidirectional sync merge between local LumenPDF state and a remote
 * LumenBackupPayload (from Google Drive, OneDrive, Wi-Fi LAN, or Android).
 * - Honors `deletedIds` tombstones so erased highlights, notes, bookmarks, and collections never resurrect!
 * - Keeps latest note edits by `updatedAt`.
 * - Keeps furthest reading progress and highest daily reading time.
 * - Matches documents by id, sourceUri, or case-insensitive title across Windows/Android paths.
 */
export function mergeBidirectionalSync(
  local: LumenDatabaseState,
  remote: LumenBackupPayload,
): BidirectionalMergeResult {
  const now = Date.now();
  const deletedIds: Record<string, number> = { ...(local.deletedIds || {}) };
  for (const [id, ts] of Object.entries(remote.deletedIds || {})) {
    if (typeof ts === 'number' && ts > (deletedIds[id] || 0)) {
      deletedIds[id] = ts;
    }
  }
  // Prune tombstones older than 90 days if map grows large
  const delEntries = Object.entries(deletedIds);
  if (delEntries.length > 4000) {
    for (const [id, ts] of delEntries) {
      if (now - ts > NINETY_DAYS_MS) {
        delete deletedIds[id];
      }
    }
  }

  const isDeleted = (id: string, itemTimestamp = 0): boolean => {
    const delAt = deletedIds[id];
    if (!delAt) return false;
    return itemTimestamp <= delAt;
  };

  const colMap = new Map(
    local.collections
      .filter((c) => !isDeleted(c.id, c.createdAt))
      .map((c) => [c.id, c]),
  );
  for (const c of remote.collections || []) {
    if (isDeleted(c.id, c.createdAt)) continue;
    const existing = colMap.get(c.id);
    if (!existing || c.createdAt >= existing.createdAt) {
      colMap.set(c.id, { id: c.id, name: c.name, colorArgb: c.colorArgb, createdAt: c.createdAt });
    }
  }

  const readingDays = { ...local.readingDays };
  for (const [day, sec] of Object.entries(remote.readingDays || {})) {
    readingDays[day] = Math.max(readingDays[day] || 0, sec || 0);
  }

  const docs = local.documents.map((d) => ({
    ...d,
    collectionId: d.collectionId && colMap.has(d.collectionId) ? d.collectionId : null,
  }));
  const remoteToLocalDocId = new Map<string, string>();

  for (const rDoc of remote.documents || []) {
    const match =
      docs.find((d) => d.id === rDoc.id) ||
      docs.find((d) => rDoc.sourceUri && d.sourceUri === rDoc.sourceUri) ||
      docs.find((d) => d.title.trim().toLowerCase() === rDoc.title.trim().toLowerCase());

    if (match) {
      remoteToLocalDocId.set(rDoc.id, match.id);
      if (rDoc.isFavorite) match.isFavorite = true;
      if (rDoc.collectionId && !match.collectionId && colMap.has(rDoc.collectionId)) {
        match.collectionId = rDoc.collectionId;
      }
      if (
        (rDoc.currentPage || 0) > match.currentPage &&
        (match.pageCount === 0 || (rDoc.currentPage || 0) < match.pageCount)
      ) {
        match.currentPage = rDoc.currentPage || 0;
      }
      match.totalReadSeconds = Math.max(match.totalReadSeconds || 0, rDoc.totalReadSeconds || 0);
    }
  }

  const validTools = new Set([
    'HIGHLIGHTER_FREE',
    'HIGHLIGHTER_STRAIGHT',
    'UNDERLINE_STRAIGHT',
    'RECTANGLE_BOX',
    'PEN',
  ]);
  const strokeMap = new Map(
    local.strokes
      .filter((s) => !isDeleted(s.id, s.createdAt))
      .map((s) => [s.id, s]),
  );
  let annotationsAddedOrUpdated = 0;

  for (const s of remote.strokes || []) {
    if (isDeleted(s.id, s.createdAt)) continue;
    const targetDocId = remoteToLocalDocId.get(s.documentId);
    if (!targetDocId) continue;
    if (strokeMap.has(s.id)) continue;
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
    annotationsAddedOrUpdated++;
  }

  const noteMap = new Map(
    local.notes
      .filter((n) => !isDeleted(n.id, n.updatedAt))
      .map((n) => [n.id, n]),
  );
  for (const n of remote.notes || []) {
    if (isDeleted(n.id, n.updatedAt)) continue;
    const targetDocId = remoteToLocalDocId.get(n.documentId);
    if (!targetDocId) continue;
    const existing = noteMap.get(n.id);
    if (!existing || n.updatedAt > existing.updatedAt) {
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
      annotationsAddedOrUpdated++;
    }
  }

  const bmMap = new Map(
    local.bookmarks
      .filter((b) => !isDeleted(b.id, b.createdAt))
      .map((b) => [`${b.documentId}:${b.pageIndex}`, b]),
  );
  let bookmarksMerged = 0;
  for (const b of remote.bookmarks || []) {
    if (isDeleted(b.id, b.createdAt)) continue;
    const targetDocId = remoteToLocalDocId.get(b.documentId);
    if (!targetDocId) continue;
    const key = `${targetDocId}:${b.pageIndex}`;
    const existing = bmMap.get(key);
    if (!existing || b.createdAt > existing.createdAt) {
      bmMap.set(key, {
        id: b.id,
        documentId: targetDocId,
        pageIndex: b.pageIndex,
        label: b.label,
        createdAt: b.createdAt,
      });
      if (!existing) bookmarksMerged++;
    }
  }

  return {
    nextState: {
      ...local,
      collections: Array.from(colMap.values()),
      documents: docs,
      strokes: Array.from(strokeMap.values()),
      notes: Array.from(noteMap.values()),
      bookmarks: Array.from(bmMap.values()),
      readingDays,
      deletedIds,
    },
    collectionsMerged: colMap.size,
    annotationsAddedOrUpdated,
    bookmarksMerged,
  };
}
