import * as fs from 'node:fs';
import * as path from 'node:path';
import * as crypto from 'node:crypto';
import * as yauzl from 'yauzl';
import { Decompress as ZstdStreamingDecompress } from 'fzstd';
import {
  isZstdBuffer,
  parseAnkiMediaManifest,
  parseNotetypeConfigProto,
  parseTemplateConfigProto,
} from './ankiProtobuf';
import type {
  AnkiAnswerResult,
  AnkiBrowseFilter,
  AnkiBrowseResult,
  AnkiCardState,
  AnkiCardView,
  AnkiDeckSummary,
  AnkiHeatmapDay,
  AnkiImportProgress,
  AnkiImportResult,
  AnkiIntervalPreview,
  AnkiQuizChoice,
  AnkiRating,
  AnkiStudyMode,
  AnkiStudyQueueResult,
  AnkiStudyStats,
} from '../src/types/anki';

// Minimal structural typing for Node 22+ built-in `node:sqlite` (works across @types/node versions)
interface SqliteStatementLike {
  run(...params: unknown[]): { changes: number | bigint; lastInsertRowid: number | bigint };
  get(...params: unknown[]): Record<string, unknown> | undefined;
  all(...params: unknown[]): Array<Record<string, unknown>>;
}

interface SqliteDatabaseLike {
  exec(sql: string): void;
  prepare(sql: string): SqliteStatementLike;
  close(): void;
}

interface SqliteModuleLike {
  DatabaseSync: new (location: string, options?: { readOnly?: boolean }) => SqliteDatabaseLike;
}

function loadNodeSqlite(): SqliteModuleLike {
  // eslint-disable-next-line @typescript-eslint/no-require-imports
  return require('node:sqlite') as SqliteModuleLike;
}

const DAY_MS = 24 * 60 * 60 * 1000;
const MINUTE_MS = 60 * 1000;
const FIELD_SEPARATOR = '\x1f';

function formatDayKey(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function formatIntervalLabel(msFromNow: number): string {
  const mins = Math.max(1, Math.round(msFromNow / MINUTE_MS));
  if (mins < 60) return `${mins} min`;
  const hours = mins / 60;
  if (hours < 24) return `${Math.round(hours)} h`;
  const days = msFromNow / DAY_MS;
  if (days < 1.5) return '1 día';
  if (days < 30) return `${Math.round(days)} días`;
  const months = days / 30;
  if (months < 12) return `${months >= 10 ? Math.round(months) : months.toFixed(1).replace('.', ',')} mes${months >= 1.5 ? 'es' : ''}`;
  const years = days / 365;
  return `${years.toFixed(1).replace('.', ',')} año${years >= 1.5 ? 's' : ''}`;
}

export interface ScheduleInput {
  state: AnkiCardState;
  intervalDays: number;
  easeFactor: number;
  reps: number;
  lapses: number;
}

export interface ScheduleOutcome {
  state: AnkiCardState;
  dueAt: number;
  intervalDays: number;
  easeFactor: number;
  reps: number;
  lapses: number;
  delayMs: number;
}

export function computeNextSchedule(
  card: ScheduleInput,
  rating: AnkiRating,
  now = Date.now(),
): ScheduleOutcome {
  const baseEase = Math.max(1.3, card.easeFactor || 2.5);
  const baseInterval = Math.max(0, card.intervalDays || 0);
  const baseReps = Math.max(0, card.reps || 0);
  const baseLapses = Math.max(0, card.lapses || 0);

  if (card.state === 'NEW' || card.state === 'LEARNING' || card.state === 'RELEARNING') {
    if (rating === 1) {
      const delayMs = 1 * MINUTE_MS;
      return {
        state: card.state === 'RELEARNING' ? 'RELEARNING' : 'LEARNING',
        dueAt: now + delayMs,
        intervalDays: card.state === 'RELEARNING' ? Math.max(1, baseInterval) : 0,
        easeFactor: Math.max(1.3, baseEase - 0.15),
        reps: baseReps + 1,
        lapses: card.state === 'RELEARNING' ? baseLapses + 1 : baseLapses,
        delayMs,
      };
    }
    if (rating === 2) {
      const delayMs = (card.state === 'NEW' ? 6 : 10) * MINUTE_MS;
      return {
        state: card.state === 'RELEARNING' ? 'RELEARNING' : 'LEARNING',
        dueAt: now + delayMs,
        intervalDays: baseInterval,
        easeFactor: Math.max(1.3, baseEase - 0.05),
        reps: baseReps + 1,
        lapses: baseLapses,
        delayMs,
      };
    }
    if (rating === 3) {
      if (card.state === 'NEW') {
        const delayMs = 10 * MINUTE_MS;
        return {
          state: 'LEARNING',
          dueAt: now + delayMs,
          intervalDays: 0,
          easeFactor: baseEase,
          reps: baseReps + 1,
          lapses: baseLapses,
          delayMs,
        };
      }
      const nextDays = card.state === 'RELEARNING' ? Math.max(1, Math.round(baseInterval || 1)) : 1;
      const delayMs = nextDays * DAY_MS;
      return {
        state: 'REVIEW',
        dueAt: now + delayMs,
        intervalDays: nextDays,
        easeFactor: baseEase,
        reps: baseReps + 1,
        lapses: baseLapses,
        delayMs,
      };
    }
    // rating === 4 (Easy)
    const easyDays = card.state === 'RELEARNING' ? Math.max(2, Math.round((baseInterval || 1) * 1.5)) : 4;
    const delayMs = easyDays * DAY_MS;
    return {
      state: 'REVIEW',
      dueAt: now + delayMs,
      intervalDays: easyDays,
      easeFactor: Math.min(3.5, baseEase + 0.15),
      reps: baseReps + 1,
      lapses: baseLapses,
      delayMs,
    };
  }

  // REVIEW state
  const ivl = Math.max(1, baseInterval);
  if (rating === 1) {
    const delayMs = 10 * MINUTE_MS;
    return {
      state: 'RELEARNING',
      dueAt: now + delayMs,
      intervalDays: Math.max(1, Math.round(ivl * 0.25)),
      easeFactor: Math.max(1.3, baseEase - 0.2),
      reps: baseReps + 1,
      lapses: baseLapses + 1,
      delayMs,
    };
  }
  if (rating === 2) {
    const nextDays = Math.max(ivl + 1, Math.round(ivl * 1.2));
    const delayMs = nextDays * DAY_MS;
    return {
      state: 'REVIEW',
      dueAt: now + delayMs,
      intervalDays: nextDays,
      easeFactor: Math.max(1.3, baseEase - 0.15),
      reps: baseReps + 1,
      lapses: baseLapses,
      delayMs,
    };
  }
  if (rating === 3) {
    const nextDays = Math.max(ivl + 1, Math.round(ivl * baseEase));
    const delayMs = nextDays * DAY_MS;
    return {
      state: 'REVIEW',
      dueAt: now + delayMs,
      intervalDays: nextDays,
      easeFactor: baseEase,
      reps: baseReps + 1,
      lapses: baseLapses,
      delayMs,
    };
  }
  // Easy
  const nextEase = Math.min(3.5, baseEase + 0.15);
  const nextDays = Math.max(ivl + 2, Math.round(ivl * nextEase * 1.3));
  const delayMs = nextDays * DAY_MS;
  return {
    state: 'REVIEW',
    dueAt: now + delayMs,
    intervalDays: nextDays,
    easeFactor: nextEase,
    reps: baseReps + 1,
    lapses: baseLapses,
    delayMs,
  };
}

export function previewCardIntervals(card: ScheduleInput, now = Date.now()): AnkiIntervalPreview {
  return {
    again: formatIntervalLabel(computeNextSchedule(card, 1, now).delayMs),
    hard: formatIntervalLabel(computeNextSchedule(card, 2, now).delayMs),
    good: formatIntervalLabel(computeNextSchedule(card, 3, now).delayMs),
    easy: formatIntervalLabel(computeNextSchedule(card, 4, now).delayMs),
  };
}

function splitDeckPath(fullName: string): { shortName: string; parentName: string | null } {
  const clean = fullName.replace(/\x1f/g, '::').trim() || 'Mazo sin nombre';
  const parts = clean.split('::').map((p) => p.trim()).filter(Boolean);
  if (parts.length <= 1) return { shortName: clean, parentName: null };
  return {
    shortName: parts[parts.length - 1],
    parentName: parts.slice(0, -1).join(' :: '),
  };
}

function stripHtmlForSnippet(html: string): string {
  return html
    .replace(/\[sound:[^\]]+\]/gi, '')
    .replace(/<style[\s\S]*?<\/style>/gi, ' ')
    .replace(/<script[\s\S]*?<\/script>/gi, ' ')
    .replace(/<br\s*\/?>/gi, ' ')
    .replace(/<[^>]+>/g, ' ')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&amp;/gi, '&')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;/gi, "'")
    .replace(/\{\{c\d+::(.*?)(?:::(.*?))?\}\}/gi, '$1')
    .replace(/\s+/g, ' ')
    .trim();
}

interface ParsedNotetype {
  id: string;
  name: string;
  isCloze: boolean;
  css: string;
  fieldNames: string[];
  templates: Array<{ ord: number; name: string; qfmt: string; afmt: string }>;
}

export class AnkiStore {
  private readonly baseDir: string;
  private readonly mediaRootDir: string;
  private readonly tmpRootDir: string;
  private readonly dbPath: string;
  private db: SqliteDatabaseLike;

  constructor(baseDir: string) {
    this.baseDir = baseDir;
    this.mediaRootDir = path.join(baseDir, 'media');
    this.tmpRootDir = path.join(baseDir, 'tmp');
    this.dbPath = path.join(baseDir, 'lumen-anki.sqlite');
    fs.mkdirSync(this.mediaRootDir, { recursive: true });
    fs.mkdirSync(this.tmpRootDir, { recursive: true });

    const { DatabaseSync } = loadNodeSqlite();
    this.db = new DatabaseSync(this.dbPath);
    this.initSchema();
  }

  close(): void {
    try {
      this.db.close();
    } catch {
      // Ignore close errors
    }
  }

  private initSchema(): void {
    this.db.exec(`
      PRAGMA journal_mode = WAL;
      PRAGMA synchronous = NORMAL;
      PRAGMA foreign_keys = ON;
      PRAGMA temp_store = MEMORY;

      CREATE TABLE IF NOT EXISTS anki_imports (
        id TEXT PRIMARY KEY NOT NULL,
        source_file_name TEXT NOT NULL,
        format_version TEXT NOT NULL,
        media_count INTEGER NOT NULL DEFAULT 0,
        imported_at INTEGER NOT NULL
      );

      CREATE TABLE IF NOT EXISTS anki_decks (
        id TEXT PRIMARY KEY NOT NULL,
        import_id TEXT NOT NULL REFERENCES anki_imports(id) ON DELETE CASCADE,
        anki_deck_id TEXT NOT NULL,
        name TEXT NOT NULL,
        description TEXT NOT NULL DEFAULT '',
        imported_at INTEGER NOT NULL,
        last_studied_at INTEGER NOT NULL DEFAULT 0
      );
      CREATE INDEX IF NOT EXISTS idx_anki_decks_import ON anki_decks(import_id);
      CREATE INDEX IF NOT EXISTS idx_anki_decks_name ON anki_decks(name);

      CREATE TABLE IF NOT EXISTS anki_notetypes (
        id TEXT PRIMARY KEY NOT NULL,
        import_id TEXT NOT NULL REFERENCES anki_imports(id) ON DELETE CASCADE,
        anki_model_id TEXT NOT NULL,
        name TEXT NOT NULL,
        is_cloze INTEGER NOT NULL DEFAULT 0,
        css TEXT NOT NULL DEFAULT '',
        field_names_json TEXT NOT NULL,
        templates_json TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_anki_notetypes_import ON anki_notetypes(import_id);

      CREATE TABLE IF NOT EXISTS anki_cards (
        id TEXT PRIMARY KEY NOT NULL,
        import_id TEXT NOT NULL REFERENCES anki_imports(id) ON DELETE CASCADE,
        deck_id TEXT NOT NULL REFERENCES anki_decks(id) ON DELETE CASCADE,
        notetype_id TEXT NOT NULL REFERENCES anki_notetypes(id) ON DELETE CASCADE,
        note_id TEXT NOT NULL,
        ord INTEGER NOT NULL DEFAULT 0,
        fields_json TEXT NOT NULL,
        tags_text TEXT NOT NULL DEFAULT '',
        search_text TEXT NOT NULL DEFAULT '',
        answer_snippet TEXT NOT NULL DEFAULT '',
        state TEXT NOT NULL DEFAULT 'NEW',
        due_at INTEGER NOT NULL DEFAULT 0,
        interval_days REAL NOT NULL DEFAULT 0,
        ease_factor REAL NOT NULL DEFAULT 2.5,
        reps INTEGER NOT NULL DEFAULT 0,
        lapses INTEGER NOT NULL DEFAULT 0,
        flagged INTEGER NOT NULL DEFAULT 0,
        suspended INTEGER NOT NULL DEFAULT 0,
        created_at INTEGER NOT NULL DEFAULT 0
      );
      CREATE INDEX IF NOT EXISTS idx_anki_cards_deck_state_due ON anki_cards(deck_id, suspended, state, due_at);
      CREATE INDEX IF NOT EXISTS idx_anki_cards_deck_flagged ON anki_cards(deck_id, flagged);
      CREATE INDEX IF NOT EXISTS idx_anki_cards_import ON anki_cards(import_id);

      CREATE TABLE IF NOT EXISTS anki_media (
        import_id TEXT NOT NULL REFERENCES anki_imports(id) ON DELETE CASCADE,
        filename TEXT NOT NULL,
        filename_lower TEXT NOT NULL,
        disk_file TEXT NOT NULL,
        PRIMARY KEY (import_id, filename_lower)
      );

      CREATE TABLE IF NOT EXISTS anki_reviews (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        card_id TEXT NOT NULL,
        deck_id TEXT NOT NULL,
        rating INTEGER NOT NULL,
        study_mode TEXT NOT NULL,
        duration_ms INTEGER NOT NULL DEFAULT 0,
        reviewed_at INTEGER NOT NULL,
        day_key TEXT NOT NULL
      );
      CREATE INDEX IF NOT EXISTS idx_anki_reviews_day ON anki_reviews(day_key);
      CREATE INDEX IF NOT EXISTS idx_anki_reviews_deck ON anki_reviews(deck_id);
    `);
  }

  /**
   * Streams any size `.apkg` or `.colpkg` file directly to disk without loading the archive into RAM.
   * Supports classic Anki (`collection.anki2` / `collection.anki21` + JSON `media`)
   * AND modern Anki 23.10+ (`collection.anki21b` zstd SQLite + zstd Protobuf `media` + zstd media blobs).
   */
  async importPackage(
    packagePath: string,
    onProgress?: (progress: AnkiImportProgress) => void,
  ): Promise<AnkiImportResult> {
    if (!fs.existsSync(packagePath)) {
      throw new Error(`No se encontró el archivo: ${packagePath}`);
    }
    const fileName = path.basename(packagePath);
    const importId = `imp_${Date.now()}_${crypto.randomBytes(4).toString('hex')}`;
    const mediaDir = path.join(this.mediaRootDir, importId);
    const tmpDir = path.join(this.tmpRootDir, importId);
    fs.mkdirSync(mediaDir, { recursive: true });
    fs.mkdirSync(tmpDir, { recursive: true });

    const emit = (p: AnkiImportProgress) => {
      try {
        onProgress?.(p);
      } catch {
        // Never fail import because of progress listener
      }
    };

    emit({
      stage: 'SCANNING',
      fileName,
      percent: 2,
      message: `Abriendo paquete ${fileName}…`,
    });

    const extractedMediaKeys = new Set<string>();
    let dbAnki21bPath: string | null = null;
    let dbAnki21Path: string | null = null;
    let dbAnki2Path: string | null = null;
    let mediaManifestPath: string | null = null;

    try {
      await this.streamExtractZip(
        packagePath,
        tmpDir,
        mediaDir,
        (entryName, savedPath, kind) => {
          if (kind === 'anki21b') dbAnki21bPath = savedPath;
          else if (kind === 'anki21') dbAnki21Path = savedPath;
          else if (kind === 'anki2') dbAnki2Path = savedPath;
          else if (kind === 'media_manifest') mediaManifestPath = savedPath;
          else if (kind === 'media_blob') extractedMediaKeys.add(entryName);
        },
        (processed, total) => {
          const pct = total > 0 ? Math.min(58, 5 + Math.round((processed / total) * 53)) : 25;
          emit({
            stage: 'EXTRACTING',
            fileName,
            percent: pct,
            processedEntries: processed,
            totalEntries: total,
            importedMedia: extractedMediaKeys.size,
            message:
              total > 0
                ? `Extrayendo paquete (${processed.toLocaleString()} / ${total.toLocaleString()} archivos)…`
                : `Extrayendo archivos (${processed.toLocaleString()})…`,
          });
        },
      );

      // Select highest-priority Anki SQLite DB
      let formatVersion: 'LEGACY_V11' | 'MODERN_V18_ZSTD' = 'LEGACY_V11';
      let finalSqlitePath: string | null = null;

      if (dbAnki21bPath && fs.existsSync(dbAnki21bPath)) {
        formatVersion = 'MODERN_V18_ZSTD';
        emit({
          stage: 'PARSING',
          fileName,
          percent: 62,
          message: 'Descomprimiendo base moderna Anki en streaming (zstd)…',
        });
        finalSqlitePath = path.join(tmpDir, 'collection_decompressed.sqlite');
        await this.streamDecompressZstdFile(dbAnki21bPath, finalSqlitePath);
        fs.rmSync(dbAnki21bPath, { force: true });
      } else if (dbAnki21Path && fs.existsSync(dbAnki21Path)) {
        finalSqlitePath = dbAnki21Path;
      } else if (dbAnki2Path && fs.existsSync(dbAnki2Path)) {
        finalSqlitePath = dbAnki2Path;
      }

      if (!finalSqlitePath || !fs.existsSync(finalSqlitePath)) {
        throw new Error(
          'El archivo no contiene una base de datos de Anki válida (collection.anki2 / anki21 / anki21b).',
        );
      }

      // Parse media manifest (JSON or Zstd Protobuf)
      const mediaMap = new Map<string, string>();
      if (mediaManifestPath && fs.existsSync(mediaManifestPath)) {
        const manifestBytes = fs.readFileSync(mediaManifestPath);
        const parsed = parseAnkiMediaManifest(manifestBytes);
        for (const [k, v] of parsed.entries()) {
          if (extractedMediaKeys.has(k)) {
            mediaMap.set(k, v);
          }
        }
      }

      emit({
        stage: 'PARSING',
        fileName,
        percent: 68,
        importedMedia: mediaMap.size,
        message: 'Leyendo mazos, plantillas y tarjetas desde SQLite…',
      });

      const { deckCount, importedCards, createdDeckIds } = this.ingestAnkiSqlite(
        finalSqlitePath,
        importId,
        fileName,
        formatVersion,
        mediaMap,
        (cardsDone, totalCards) => {
          const pct =
            totalCards > 0 ? Math.min(97, 70 + Math.round((cardsDone / totalCards) * 27)) : 85;
          emit({
            stage: 'INDEXING',
            fileName,
            percent: pct,
            importedCards: cardsDone,
            importedMedia: mediaMap.size,
            message: `Indexando tarjetas (${cardsDone.toLocaleString()} / ${totalCards.toLocaleString()})…`,
          });
        },
      );

      // Clean up temporary extraction dir
      fs.rmSync(tmpDir, { recursive: true, force: true });

      const allDecks = this.listDecks();
      const importedDecks = allDecks.filter((d) => createdDeckIds.has(d.id));

      emit({
        stage: 'DONE',
        fileName,
        percent: 100,
        importedCards,
        importedMedia: mediaMap.size,
        deckCount,
        message: `¡Listo! ${importedCards.toLocaleString()} tarjetas en ${deckCount} mazo${deckCount === 1 ? '' : 's'}.`,
      });

      return {
        importId,
        sourceFileName: fileName,
        deckCount,
        importedCards,
        importedMedia: mediaMap.size,
        formatVersion,
        decks: importedDecks,
      };
    } catch (err) {
      fs.rmSync(tmpDir, { recursive: true, force: true });
      fs.rmSync(mediaDir, { recursive: true, force: true });
      const message = err instanceof Error ? err.message : String(err);
      emit({
        stage: 'ERROR',
        fileName,
        percent: 0,
        message,
      });
      throw err;
    }
  }

  private streamExtractZip(
    zipPath: string,
    tmpDir: string,
    mediaDir: string,
    onSaved: (
      entryName: string,
      savedPath: string,
      kind: 'anki21b' | 'anki21' | 'anki2' | 'media_manifest' | 'media_blob',
    ) => void,
    onProgress: (processed: number, total: number) => void,
  ): Promise<void> {
    return new Promise((resolve, reject) => {
      yauzl.open(zipPath, { lazyEntries: true, decodeStrings: true }, (openErr, zipfile) => {
        if (openErr || !zipfile) {
          reject(openErr ?? new Error('No se pudo abrir el archivo ZIP (.apkg/.colpkg).'));
          return;
        }

        const totalEntries = zipfile.entryCount || 0;
        let processed = 0;
        let lastEmitAt = 0;
        let finished = false;

        const fail = (err: Error) => {
          if (finished) return;
          finished = true;
          try {
            zipfile.close();
          } catch {
            // ignore
          }
          reject(err);
        };

        zipfile.on('error', fail);
        zipfile.on('end', () => {
          if (!finished) {
            finished = true;
            onProgress(processed, totalEntries);
            resolve();
          }
        });

        zipfile.on('entry', (entry: yauzl.Entry) => {
          processed++;
          const now = Date.now();
          if (processed === 1 || processed % 30 === 0 || now - lastEmitAt > 140) {
            lastEmitAt = now;
            onProgress(processed, totalEntries);
          }

          const rawName = entry.fileName.replace(/\\/g, '/').replace(/^\/+/, '');
          if (!rawName || rawName.endsWith('/')) {
            zipfile.readEntry();
            return;
          }

          const baseName = path.posix.basename(rawName);
          let kind: 'anki21b' | 'anki21' | 'anki2' | 'media_manifest' | 'media_blob' | null = null;
          let targetPath = '';

          if (baseName === 'collection.anki21b') {
            kind = 'anki21b';
            targetPath = path.join(tmpDir, 'collection.anki21b');
          } else if (baseName === 'collection.anki21') {
            kind = 'anki21';
            targetPath = path.join(tmpDir, 'collection.anki21');
          } else if (baseName === 'collection.anki2') {
            kind = 'anki2';
            targetPath = path.join(tmpDir, 'collection.anki2');
          } else if (baseName === 'media') {
            kind = 'media_manifest';
            targetPath = path.join(tmpDir, 'media');
          } else if (/^\d+$/.test(rawName)) {
            kind = 'media_blob';
            targetPath = path.join(mediaDir, `${rawName}.bin`);
          }

          if (!kind) {
            zipfile.readEntry();
            return;
          }

          zipfile.openReadStream(entry, (streamErr, readStream) => {
            if (streamErr || !readStream) {
              fail(streamErr ?? new Error(`Error leyendo entrada ${rawName}`));
              return;
            }

            if (kind === 'media_blob') {
              // Stream directly to disk if raw; decompress via fzstd only if magic bytes match Zstd!
              this.writeMediaEntryStream(readStream, targetPath)
                .then(() => {
                  onSaved(rawName, targetPath, kind!);
                  zipfile.readEntry();
                })
                .catch(fail);
            } else {
              const out = fs.createWriteStream(targetPath);
              readStream.on('error', fail);
              out.on('error', fail);
              out.on('finish', () => {
                onSaved(rawName, targetPath, kind!);
                zipfile.readEntry();
              });
              readStream.pipe(out);
            }
          });
        });

        zipfile.readEntry();
      });
    });
  }

  private streamDecompressZstdFile(srcPath: string, destPath: string): Promise<void> {
    return this.writeMediaEntryStream(fs.createReadStream(srcPath), destPath);
  }

  private writeMediaEntryStream(
    readStream: NodeJS.ReadableStream,
    targetPath: string,
  ): Promise<void> {
    return new Promise((resolve, reject) => {
      let decided = false;
      let isZstd = false;
      let headerBuf: Buffer<ArrayBufferLike> = Buffer.alloc(0);
      let zstdStream: ZstdStreamingDecompress | null = null;
      let writeStream: fs.WriteStream | null = null;
      let settled = false;

      const doneErr = (err: Error) => {
        if (settled) return;
        settled = true;
        try {
          writeStream?.destroy();
        } catch {
          // ignore
        }
        reject(err);
      };

      const ensureWriteStream = () => {
        if (!writeStream) {
          writeStream = fs.createWriteStream(targetPath);
          writeStream.on('error', doneErr);
          writeStream.on('finish', () => {
            if (!settled) {
              settled = true;
              resolve();
            }
          });
        }
        return writeStream;
      };

      const writeWithBackpressure = (outChunk: Uint8Array) => {
        const ws = ensureWriteStream();
        if (!ws.write(outChunk)) {
          readStream.pause();
          ws.once('drain', () => readStream.resume());
        }
      };

      readStream.on('error', doneErr);
      readStream.on('data', (chunk: Buffer | Uint8Array) => {
        if (settled) return;
        const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
        if (!decided) {
          headerBuf = headerBuf.length === 0 ? buf : Buffer.concat([headerBuf, buf]);
          if (headerBuf.length >= 4) {
            decided = true;
            isZstd = isZstdBuffer(headerBuf);
            ensureWriteStream();
            if (isZstd) {
              try {
                zstdStream = new ZstdStreamingDecompress((outChunk) => {
                  writeWithBackpressure(outChunk);
                });
                zstdStream.push(headerBuf);
              } catch (err) {
                doneErr(err as Error);
                return;
              }
            } else {
              writeWithBackpressure(headerBuf);
            }
            headerBuf = Buffer.alloc(0);
          }
          return;
        }

        if (isZstd && zstdStream) {
          try {
            zstdStream.push(buf);
          } catch (err) {
            doneErr(err as Error);
          }
        } else {
          writeWithBackpressure(buf);
        }
      });

      readStream.on('end', () => {
        if (settled) return;
        if (!decided) {
          try {
            fs.writeFileSync(targetPath, headerBuf);
            settled = true;
            resolve();
          } catch (err) {
            doneErr(err as Error);
          }
          return;
        }
        if (isZstd && zstdStream) {
          try {
            zstdStream.push(new Uint8Array(0), true);
            writeStream?.end();
          } catch (err) {
            doneErr(err as Error);
          }
        } else if (writeStream) {
          writeStream.end();
        } else {
          settled = true;
          resolve();
        }
      });
    });
  }

  private ingestAnkiSqlite(
    sqlitePath: string,
    importId: string,
    sourceFileName: string,
    formatVersion: 'LEGACY_V11' | 'MODERN_V18_ZSTD',
    mediaMap: Map<string, string>,
    onProgress: (cardsDone: number, totalCards: number) => void,
  ): { deckCount: number; importedCards: number; createdDeckIds: Set<string> } {
    const { DatabaseSync } = loadNodeSqlite();
    const src = new DatabaseSync(sqlitePath, { readOnly: true });
    const now = Date.now();
    const createdDeckIds = new Set<string>();

    try {
      const tableRows = src
        .prepare("SELECT name FROM sqlite_master WHERE type = 'table'")
        .all();
      const tables = new Set(tableRows.map((r) => String(r.name ?? '')));

      const deckNameByAnkiId = new Map<string, { name: string; description: string }>();
      const notetypeByAnkiId = new Map<string, ParsedNotetype>();

      // 1. Read Decks (modern v18 `decks` table OR legacy `col.decks` JSON)
      if (tables.has('decks')) {
        const rows = src.prepare('SELECT id, name FROM decks').all();
        for (const r of rows) {
          const ankiId = String(r.id ?? '');
          const cleanName = String(r.name ?? 'Default').replace(/\x1f/g, '::').trim() || 'Default';
          deckNameByAnkiId.set(ankiId, { name: cleanName, description: '' });
        }
      }
      if (deckNameByAnkiId.size === 0 && tables.has('col')) {
        const colRow = src.prepare('SELECT decks FROM col LIMIT 1').get();
        if (colRow && typeof colRow.decks === 'string') {
          try {
            const parsed = JSON.parse(colRow.decks) as Record<
              string,
              { id?: number | string; name?: string; desc?: string }
            >;
            for (const [k, v] of Object.entries(parsed)) {
              const id = String(v.id ?? k);
              const cleanName = String(v.name ?? 'Default').replace(/\x1f/g, '::').trim() || 'Default';
              deckNameByAnkiId.set(id, {
                name: cleanName,
                description: typeof v.desc === 'string' ? v.desc : '',
              });
            }
          } catch {
            // Ignore malformed JSON
          }
        }
      }

      // 2. Read Notetypes / Models (modern v18 `notetypes`/`fields`/`templates` OR legacy `col.models`)
      if (tables.has('notetypes') && tables.has('fields') && tables.has('templates')) {
        const ntRows = src.prepare('SELECT id, name, config FROM notetypes').all();
        const fieldRows = src.prepare('SELECT ntid, ord, name FROM fields ORDER BY ntid, ord').all();
        const tmplCols = new Set(
          src
            .prepare('PRAGMA table_info(templates)')
            .all()
            .map((c) => String(c.name ?? '')),
        );
        const hasConfigCol = tmplCols.has('config');
        const hasQfmtCol = tmplCols.has('qfmt');
        const tmplSql = hasConfigCol
          ? 'SELECT ntid, ord, name, config FROM templates ORDER BY ntid, ord'
          : hasQfmtCol
            ? 'SELECT ntid, ord, name, qfmt, afmt FROM templates ORDER BY ntid, ord'
            : 'SELECT ntid, ord, name FROM templates ORDER BY ntid, ord';
        const tmplRows = src.prepare(tmplSql).all();

        const fieldsByNt = new Map<string, string[]>();
        for (const f of fieldRows) {
          const ntid = String(f.ntid ?? '');
          const list = fieldsByNt.get(ntid) ?? [];
          list.push(String(f.name ?? `Field ${list.length + 1}`));
          fieldsByNt.set(ntid, list);
        }

        const tmplsByNt = new Map<
          string,
          Array<{ ord: number; name: string; qfmt: string; afmt: string }>
        >();
        for (const t of tmplRows) {
          const ntid = String(t.ntid ?? '');
          const ord = Number(t.ord ?? 0);
          const name = String(t.name ?? `Card ${ord + 1}`);
          let qfmt = '';
          let afmt = '';
          if (hasConfigCol && t.config instanceof Uint8Array) {
            const parsedCfg = parseTemplateConfigProto(t.config);
            qfmt = parsedCfg.qfmt;
            afmt = parsedCfg.afmt;
          } else {
            qfmt = String(t.qfmt ?? '');
            afmt = String(t.afmt ?? '');
          }
          const list = tmplsByNt.get(ntid) ?? [];
          list.push({ ord, name, qfmt, afmt });
          tmplsByNt.set(ntid, list);
        }

        for (const nt of ntRows) {
          const id = String(nt.id ?? '');
          const name = String(nt.name ?? 'Basic');
          const cfg =
            nt.config instanceof Uint8Array
              ? parseNotetypeConfigProto(nt.config)
              : { kind: 0, css: '' };
          const fieldNames = fieldsByNt.get(id) ?? ['Front', 'Back'];
          const templates = tmplsByNt.get(id) ?? [
            {
              ord: 0,
              name: 'Card 1',
              qfmt: `{{${fieldNames[0] ?? 'Front'}}}`,
              afmt: `{{FrontSide}}<hr id=answer>{{${fieldNames[1] ?? fieldNames[0] ?? 'Back'}}}`,
            },
          ];
          const isCloze =
            cfg.kind === 1 ||
            name.toLowerCase().includes('cloze') ||
            templates.some((tm) => /\{\{cloze:/i.test(tm.qfmt));
          notetypeByAnkiId.set(id, {
            id,
            name,
            isCloze,
            css: cfg.css,
            fieldNames,
            templates,
          });
        }
      }

      if (notetypeByAnkiId.size === 0 && tables.has('col')) {
        const colRow = src.prepare('SELECT models FROM col LIMIT 1').get();
        if (colRow && typeof colRow.models === 'string') {
          try {
            const parsed = JSON.parse(colRow.models) as Record<
              string,
              {
                id?: number | string;
                name?: string;
                type?: number;
                css?: string;
                flds?: Array<{ name?: string; ord?: number }>;
                tmpls?: Array<{ name?: string; ord?: number; qfmt?: string; afmt?: string }>;
              }
            >;
            for (const [k, m] of Object.entries(parsed)) {
              const id = String(m.id ?? k);
              const name = String(m.name ?? 'Basic');
              const sortedFlds = [...(m.flds ?? [])].sort((a, b) => (a.ord ?? 0) - (b.ord ?? 0));
              const fieldNames = sortedFlds.map((f, idx) => f.name || `Field ${idx + 1}`);
              const sortedTmpls = [...(m.tmpls ?? [])].sort((a, b) => (a.ord ?? 0) - (b.ord ?? 0));
              const templates = sortedTmpls.map((t, idx) => ({
                ord: t.ord ?? idx,
                name: t.name || `Card ${idx + 1}`,
                qfmt: t.qfmt || `{{${fieldNames[0] ?? 'Front'}}}`,
                afmt:
                  t.afmt ||
                  `{{FrontSide}}<hr id=answer>{{${fieldNames[1] ?? fieldNames[0] ?? 'Back'}}}`,
              }));
              const isCloze =
                m.type === 1 ||
                name.toLowerCase().includes('cloze') ||
                templates.some((tm) => /\{\{cloze:/i.test(tm.qfmt));
              notetypeByAnkiId.set(id, {
                id,
                name,
                isCloze,
                css: typeof m.css === 'string' ? m.css : '',
                fieldNames: fieldNames.length > 0 ? fieldNames : ['Front', 'Back'],
                templates:
                  templates.length > 0
                    ? templates
                    : [
                        {
                          ord: 0,
                          name: 'Card 1',
                          qfmt: '{{Front}}',
                          afmt: '{{FrontSide}}<hr id=answer>{{Back}}',
                        },
                      ],
              });
            }
          } catch {
            // Ignore malformed JSON
          }
        }
      }

      // Check how many cards exist in the Anki package
      const countRow = src.prepare('SELECT COUNT(*) AS cnt FROM cards').get();
      const totalCardsInPkg = Number(countRow?.cnt ?? 0);

      // Check if `cards` has `odid` (original deck id when card was in a Filtered/Custom Study deck)
      const cardCols = new Set(
        src
          .prepare('PRAGMA table_info(cards)')
          .all()
          .map((c) => String(c.name ?? '')),
      );
      const homeDidExpr = cardCols.has('odid')
        ? 'CASE WHEN c.odid != 0 THEN c.odid ELSE c.did END'
        : 'c.did';

      // Count cards per deck so we skip empty "Default" decks when real decks exist
      const usedDeckIds = new Set<string>();
      const deckCounts = src
        .prepare(`SELECT ${homeDidExpr} AS hdid, COUNT(*) AS cnt FROM cards c GROUP BY hdid`)
        .all();
      for (const r of deckCounts) {
        if (Number(r.cnt ?? 0) > 0) {
          usedDeckIds.add(String(r.hdid ?? '1'));
        }
      }

      // Insert import record, decks, notetypes, and media manifest inside transaction
      this.db.exec('BEGIN');
      try {
        this.db
          .prepare(
            `INSERT INTO anki_imports (id, source_file_name, format_version, media_count, imported_at)
             VALUES (?, ?, ?, ?, ?)`,
          )
          .run(importId, sourceFileName, formatVersion, mediaMap.size, now);

        const localDeckIdByAnkiId = new Map<string, string>();
        const insertDeck = this.db.prepare(
          `INSERT INTO anki_decks (id, import_id, anki_deck_id, name, description, imported_at, last_studied_at)
           VALUES (?, ?, ?, ?, ?, ?, 0)`,
        );

        const fallbackBaseName = sourceFileName.replace(/\.(apkg|colpkg)$/i, '').trim() || 'Mazo Anki';

        for (const ankiDid of usedDeckIds) {
          const meta = deckNameByAnkiId.get(ankiDid);
          let deckName = meta?.name || fallbackBaseName;
          if (deckName === 'Default' && usedDeckIds.size === 1) {
            deckName = fallbackBaseName;
          }
          const localDeckId = `deck_${importId}_${ankiDid}`;
          localDeckIdByAnkiId.set(ankiDid, localDeckId);
          createdDeckIds.add(localDeckId);
          insertDeck.run(localDeckId, importId, ankiDid, deckName, meta?.description || '', now);
        }

        const localNotetypeIdByAnkiId = new Map<string, string>();
        const insertNt = this.db.prepare(
          `INSERT INTO anki_notetypes (id, import_id, anki_model_id, name, is_cloze, css, field_names_json, templates_json)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
        );
        for (const [ankiMid, nt] of notetypeByAnkiId.entries()) {
          const localNtId = `nt_${importId}_${ankiMid}`;
          localNotetypeIdByAnkiId.set(ankiMid, localNtId);
          insertNt.run(
            localNtId,
            importId,
            ankiMid,
            nt.name,
            nt.isCloze ? 1 : 0,
            nt.css,
            JSON.stringify(nt.fieldNames),
            JSON.stringify(nt.templates),
          );
        }

        // Insert fallback notetype in case a card references an unknown mid
        const fallbackNtId = `nt_${importId}_fallback`;
        insertNt.run(
          fallbackNtId,
          importId,
          'fallback',
          'Basic',
          0,
          '',
          JSON.stringify(['Front', 'Back']),
          JSON.stringify([
            { ord: 0, name: 'Card 1', qfmt: '{{Front}}', afmt: '{{FrontSide}}<hr id=answer>{{Back}}' },
          ]),
        );

        const insertMedia = this.db.prepare(
          `INSERT OR REPLACE INTO anki_media (import_id, filename, filename_lower, disk_file)
           VALUES (?, ?, ?, ?)`,
        );
        for (const [zipKey, origName] of mediaMap.entries()) {
          insertMedia.run(importId, origName, origName.toLowerCase(), `${zipKey}.bin`);
        }

        this.db.exec('COMMIT');

        // 3. Stream Cards + Notes with O(N) keyset pagination (never loads all cards into RAM!)
        const insertCard = this.db.prepare(
          `INSERT OR REPLACE INTO anki_cards (
            id, import_id, deck_id, notetype_id, note_id, ord,
            fields_json, tags_text, search_text, answer_snippet,
            state, due_at, interval_days, ease_factor, reps, lapses,
            flagged, suspended, created_at
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        );

        const pageSize = 500;
        let lastCardId = Number.MIN_SAFE_INTEGER;
        let importedCards = 0;

        // Read collection creation timestamp (crt, seconds) for relative review due calculation
        let colCrtSec = Math.floor(now / 1000);
        if (tables.has('col')) {
          const crtRow = src.prepare('SELECT crt FROM col LIMIT 1').get();
          if (crtRow && Number(crtRow.crt) > 0) {
            colCrtSec = Number(crtRow.crt);
          }
        }

        const extractClozeTarget = (raw: string, ord: number): string => {
          const targetNum = ord + 1;
          const matches: string[] = [];
          const re = /\{\{c(\d+)::([\s\S]*?)(?:::[^}]*)?\}\}/gi;
          let m: RegExpExecArray | null;
          while ((m = re.exec(raw)) !== null) {
            if (Number.parseInt(m[1], 10) === targetNum) {
              matches.push(stripHtmlForSnippet(m[2]));
            }
          }
          return matches.filter(Boolean).join(' · ');
        };

        const selectBatch = src.prepare(`
          SELECT
            c.id AS cid,
            c.nid AS nid,
            ${homeDidExpr} AS did,
            c.ord AS ord,
            c.type AS ctype,
            c.queue AS cqueue,
            c.due AS cdue,
            c.ivl AS civl,
            c.factor AS cfactor,
            c.reps AS creps,
            c.lapses AS clapses,
            c.flags AS cflags,
            n.mid AS nmid,
            n.flds AS nflds,
            n.tags AS ntags
          FROM cards c
          JOIN notes n ON n.id = c.nid
          WHERE c.id > ?
          ORDER BY c.id ASC
          LIMIT ?
        `);

        while (true) {
          const rows = selectBatch.all(lastCardId, pageSize);
          if (rows.length === 0) break;

          this.db.exec('BEGIN');
          try {
            for (const row of rows) {
              const numCid = Number(row.cid ?? 0);
              if (numCid > lastCardId) lastCardId = numCid;

              const ankiDid = String(row.did ?? '1');
              const localDeckId = localDeckIdByAnkiId.get(ankiDid);
              if (!localDeckId) continue;

              const ankiMid = String(row.nmid ?? '');
              const nt = notetypeByAnkiId.get(ankiMid);
              const localNtId = localNotetypeIdByAnkiId.get(ankiMid) ?? fallbackNtId;

              const rawFields = String(row.nflds ?? '').split(FIELD_SEPARATOR);
              const fieldNames = nt?.fieldNames ?? ['Front', 'Back'];
              const fieldsObj: Record<string, string> = {};
              const len = Math.max(fieldNames.length, rawFields.length);
              for (let i = 0; i < len; i++) {
                const fname = fieldNames[i] ?? `Field${i + 1}`;
                fieldsObj[fname] = rawFields[i] ?? '';
              }

              const ord = Number(row.ord ?? 0);
              const tagsClean = String(row.ntags ?? '').trim();
              const plainFields = rawFields.map((v) => stripHtmlForSnippet(v)).filter(Boolean);
              const searchText = `${plainFields.join(' ')} ${tagsClean}`.slice(0, 1200).toLowerCase();

              // Pick crisp target answer snippet for Quiz mode distractors
              let answerSnippet = '';
              if (nt?.isCloze) {
                answerSnippet =
                  extractClozeTarget(rawFields[0] ?? '', ord) ||
                  stripHtmlForSnippet(rawFields[0] ?? '').slice(0, 140);
              } else {
                answerSnippet = stripHtmlForSnippet(rawFields[1] ?? rawFields[0] ?? '').slice(0, 180);
              }

              const ctype = Number(row.ctype ?? 0);
              const cqueue = Number(row.cqueue ?? 0);
              const civl = Number(row.civl ?? 0);
              const cfactor = Number(row.cfactor ?? 0);
              const creps = Number(row.creps ?? 0);
              const clapses = Number(row.clapses ?? 0);
              const cflags = Number(row.cflags ?? 0);
              const cdue = Number(row.cdue ?? 0);

              // In Anki SQLite, negative ivl means seconds; positive ivl means days
              const ivlInDays = civl < 0 ? Math.abs(civl) / 86400 : civl;

              let state: AnkiCardState = 'NEW';
              let dueAt = 0;
              let intervalDays = 0;
              if (ctype === 2) {
                state = 'REVIEW';
                intervalDays = Math.max(1 / 1440, ivlInDays || 1);
                const dueSec = colCrtSec + cdue * 86400;
                dueAt = cdue >= -36500 && cdue < 100000 ? dueSec * 1000 : now;
              } else if (ctype === 1) {
                state = 'LEARNING';
                intervalDays = ivlInDays;
                dueAt =
                  cqueue === 3 && cdue >= -36500 && cdue < 100000
                    ? (colCrtSec + cdue * 86400) * 1000
                    : cdue > 1_000_000_000
                      ? cdue * 1000
                      : now;
              } else if (ctype === 3) {
                state = 'RELEARNING';
                intervalDays = Math.max(1 / 1440, ivlInDays || 1);
                dueAt =
                  cqueue === 3 && cdue >= -36500 && cdue < 100000
                    ? (colCrtSec + cdue * 86400) * 1000
                    : cdue > 1_000_000_000
                      ? cdue * 1000
                      : now;
              }

              const easeFactor = cfactor >= 1300 ? Math.min(3.5, cfactor / 1000) : 2.5;
              const suspended = cqueue === -1 ? 1 : 0;
              // Anki stores user flags in bits 0..2 (1..7); upper bits are internal/FSRS metadata
              const flagged = (cflags & 0x07) > 0 ? 1 : 0;

              const cardId = `card_${importId}_${String(row.cid)}`;
              insertCard.run(
                cardId,
                importId,
                localDeckId,
                localNtId,
                String(row.nid ?? ''),
                ord,
                JSON.stringify(fieldsObj),
                tagsClean,
                searchText,
                answerSnippet,
                state,
                dueAt,
                intervalDays,
                easeFactor,
                creps,
                clapses,
                flagged,
                suspended,
                now,
              );
              importedCards++;
            }
            this.db.exec('COMMIT');
          } catch (batchErr) {
            this.db.exec('ROLLBACK');
            throw batchErr;
          }

          onProgress(importedCards, totalCardsInPkg);
          if (rows.length < pageSize) break;
        }

        return {
          deckCount: createdDeckIds.size,
          importedCards,
          createdDeckIds,
        };
      } catch (err) {
        try {
          this.db.exec('ROLLBACK');
        } catch {
          // ignore
        }
        throw err;
      }
    } finally {
      src.close();
    }
  }

  listDecks(now = Date.now()): AnkiDeckSummary[] {
    const rows = this.db
      .prepare(
        `SELECT
           d.id,
           d.import_id,
           d.name,
           d.description,
           d.imported_at,
           d.last_studied_at,
           i.source_file_name,
           i.media_count,
           COUNT(c.id) AS total_cards,
           SUM(CASE WHEN c.suspended = 0 AND c.state = 'NEW' THEN 1 ELSE 0 END) AS new_count,
           SUM(CASE WHEN c.suspended = 0 AND c.state IN ('LEARNING', 'RELEARNING') AND c.due_at <= ? THEN 1 ELSE 0 END) AS learning_count,
           SUM(CASE WHEN c.suspended = 0 AND c.state = 'REVIEW' AND c.due_at <= ? THEN 1 ELSE 0 END) AS review_due_count,
           SUM(CASE WHEN c.suspended = 0 AND c.state = 'REVIEW' AND c.interval_days >= 21 THEN 1 ELSE 0 END) AS mature_count,
           SUM(CASE WHEN c.flagged = 1 THEN 1 ELSE 0 END) AS flagged_count,
           SUM(CASE WHEN c.suspended = 1 THEN 1 ELSE 0 END) AS suspended_count
         FROM anki_decks d
         JOIN anki_imports i ON i.id = d.import_id
         LEFT JOIN anki_cards c ON c.deck_id = d.id
         GROUP BY d.id
         ORDER BY d.last_studied_at DESC, d.name COLLATE NOCASE ASC`,
      )
      .all(now + 15 * MINUTE_MS, now);

    return rows.map((r) => {
      const name = String(r.name ?? 'Mazo');
      const { shortName, parentName } = splitDeckPath(name);
      const totalCards = Number(r.total_cards ?? 0);
      const matureCount = Number(r.mature_count ?? 0);
      const learningCount = Number(r.learning_count ?? 0);
      const newCount = Number(r.new_count ?? 0);
      const reviewDueCount = Number(r.review_due_count ?? 0);
      const activeTotal = Math.max(0, totalCards - Number(r.suspended_count ?? 0));
      const studiedNonNew = Math.max(0, activeTotal - newCount);
      const masteryPercent =
        activeTotal === 0
          ? 0
          : Math.min(100, Math.round(((matureCount + studiedNonNew * 0.35) / activeTotal) * 100));

      return {
        id: String(r.id),
        importId: String(r.import_id),
        name,
        shortName,
        parentName,
        description: String(r.description ?? ''),
        totalCards,
        newCount,
        learningCount,
        reviewDueCount,
        matureCount,
        flaggedCount: Number(r.flagged_count ?? 0),
        suspendedCount: Number(r.suspended_count ?? 0),
        masteryPercent,
        importedAt: Number(r.imported_at ?? 0),
        lastStudiedAt: Number(r.last_studied_at ?? 0),
        sourceFileName: String(r.source_file_name ?? ''),
        mediaCount: Number(r.media_count ?? 0),
      };
    });
  }

  private getDeckAndSubdeckIds(deckId: string): { root: AnkiDeckSummary; ids: string[] } {
    const all = this.listDecks();
    const root = all.find((d) => d.id === deckId);
    if (!root) {
      throw new Error('Mazo no encontrado.');
    }
    const prefix = `${root.name}::`;
    const ids = all
      .filter((d) => d.id === root.id || (d.importId === root.importId && d.name.startsWith(prefix)))
      .map((d) => d.id);
    return { root, ids };
  }

  private mapCardRow(r: Record<string, unknown>): AnkiCardView {
    let fields: Record<string, string> = {};
    let fieldOrder: string[] = [];
    let templates: Array<{ ord: number; name: string; qfmt: string; afmt: string }> = [];
    try {
      fields = JSON.parse(String(r.fields_json ?? '{}')) as Record<string, string>;
    } catch {
      fields = {};
    }
    try {
      fieldOrder = JSON.parse(String(r.field_names_json ?? '[]')) as string[];
    } catch {
      fieldOrder = Object.keys(fields);
    }
    try {
      templates = JSON.parse(String(r.templates_json ?? '[]')) as Array<{
        ord: number;
        name: string;
        qfmt: string;
        afmt: string;
      }>;
    } catch {
      templates = [];
    }

    const ord = Number(r.ord ?? 0);
    const isCloze = Number(r.is_cloze ?? 0) === 1;
    // For Cloze notetypes, Anki always uses template 0 with different cloze ord!
    const tpl = isCloze
      ? templates[0]
      : templates.find((t) => t.ord === ord) ?? templates[ord] ?? templates[0];

    const fallbackQ = `{{${fieldOrder[0] ?? 'Front'}}}`;
    const fallbackA = `{{FrontSide}}<hr id=answer>{{${fieldOrder[1] ?? fieldOrder[0] ?? 'Back'}}}`;

    const tags = String(r.tags_text ?? '')
      .split(/\s+/)
      .map((t) => t.trim())
      .filter(Boolean);

    return {
      id: String(r.id),
      deckId: String(r.deck_id),
      importId: String(r.import_id),
      noteId: String(r.note_id ?? ''),
      ord,
      deckName: String(r.deck_name ?? ''),
      modelName: String(r.model_name ?? 'Basic'),
      templateName: tpl?.name ?? `Card ${ord + 1}`,
      isCloze,
      css: String(r.css ?? ''),
      qfmt: tpl?.qfmt || fallbackQ,
      afmt: tpl?.afmt || fallbackA,
      fields,
      fieldOrder,
      tags,
      state: (String(r.state ?? 'NEW') as AnkiCardState) || 'NEW',
      dueAt: Number(r.due_at ?? 0),
      intervalDays: Number(r.interval_days ?? 0),
      easeFactor: Number(r.ease_factor ?? 2.5),
      reps: Number(r.reps ?? 0),
      lapses: Number(r.lapses ?? 0),
      flagged: Number(r.flagged ?? 0) === 1,
      suspended: Number(r.suspended ?? 0) === 1,
    };
  }

  getStudyQueue(
    deckId: string,
    mode: AnkiStudyMode,
    limit = 60,
    now = Date.now(),
  ): AnkiStudyQueueResult {
    const { root, ids } = this.getDeckAndSubdeckIds(deckId);
    const placeholders = ids.map(() => '?').join(', ');

    const baseSelect = `
      SELECT
        c.*,
        d.name AS deck_name,
        n.name AS model_name,
        n.is_cloze,
        n.css,
        n.field_names_json,
        n.templates_json
      FROM anki_cards c
      JOIN anki_decks d ON d.id = c.deck_id
      JOIN anki_notetypes n ON n.id = c.notetype_id
    `;

    let rows: Array<Record<string, unknown>> = [];
    let totalInMode = 0;

    if (mode === 'SRS') {
      const learningAndDue = this.db
        .prepare(
          `${baseSelect}
           WHERE c.deck_id IN (${placeholders})
             AND c.suspended = 0
             AND (
               (c.state IN ('LEARNING', 'RELEARNING') AND c.due_at <= ?)
               OR (c.state = 'REVIEW' AND c.due_at <= ?)
             )
           ORDER BY
             CASE WHEN c.state IN ('LEARNING', 'RELEARNING') THEN 0 ELSE 1 END,
             c.due_at ASC
           LIMIT ?`,
        )
        .all(...ids, now + 15 * MINUTE_MS, now, limit);

      const remaining = Math.max(0, limit - learningAndDue.length);
      const newLimit = Math.min(remaining, 25);
      const newRows =
        newLimit > 0
          ? this.db
              .prepare(
                `${baseSelect}
                 WHERE c.deck_id IN (${placeholders})
                   AND c.suspended = 0
                   AND c.state = 'NEW'
                 ORDER BY c.created_at ASC, c.id ASC
                 LIMIT ?`,
              )
              .all(...ids, newLimit)
          : [];

      rows = [...learningAndDue, ...newRows];

      const cntRow = this.db
        .prepare(
          `SELECT COUNT(*) AS cnt FROM anki_cards
           WHERE deck_id IN (${placeholders})
             AND suspended = 0
             AND (
               state = 'NEW'
               OR (state IN ('LEARNING', 'RELEARNING') AND due_at <= ?)
               OR (state = 'REVIEW' AND due_at <= ?)
             )`,
        )
        .get(...ids, now + 15 * MINUTE_MS, now);
      totalInMode = Number(cntRow?.cnt ?? rows.length);
    } else if (mode === 'FLAGGED') {
      rows = this.db
        .prepare(
          `${baseSelect}
           WHERE c.deck_id IN (${placeholders})
             AND c.suspended = 0
             AND (c.flagged = 1 OR c.lapses >= 2)
           ORDER BY c.flagged DESC, c.lapses DESC, c.due_at ASC
           LIMIT ?`,
        )
        .all(...ids, limit);
      const cntRow = this.db
        .prepare(
          `SELECT COUNT(*) AS cnt FROM anki_cards
           WHERE deck_id IN (${placeholders}) AND suspended = 0 AND (flagged = 1 OR lapses >= 2)`,
        )
        .get(...ids);
      totalInMode = Number(cntRow?.cnt ?? rows.length);
    } else {
      // CRAM or QUIZ: draw varied cards across the deck without mutating SRS schedule
      rows = this.db
        .prepare(
          `${baseSelect}
           WHERE c.deck_id IN (${placeholders})
             AND c.suspended = 0
           ORDER BY RANDOM()
           LIMIT ?`,
        )
        .all(...ids, limit);
      const cntRow = this.db
        .prepare(
          `SELECT COUNT(*) AS cnt FROM anki_cards
           WHERE deck_id IN (${placeholders}) AND suspended = 0`,
        )
        .get(...ids);
      totalInMode = Number(cntRow?.cnt ?? rows.length);
    }

    return {
      deck: root,
      mode,
      cards: rows.map((r) => this.mapCardRow(r)),
      totalInMode,
    };
  }

  getQuizChoices(deckId: string, cardId: string, correctAnswerLabel: string): AnkiQuizChoice[] {
    const { ids } = this.getDeckAndSubdeckIds(deckId);
    const placeholders = ids.map(() => '?').join(', ');
    const cleanCorrect = correctAnswerLabel.trim() || '(Sin texto)';
    const seen = new Set<string>([cleanCorrect.toLowerCase()]);
    const choices: AnkiQuizChoice[] = [
      { cardId, label: cleanCorrect.slice(0, 140), isCorrect: true },
    ];

    const distractorRows = this.db
      .prepare(
        `SELECT id, answer_snippet FROM anki_cards
         WHERE deck_id IN (${placeholders})
           AND id != ?
           AND note_id != COALESCE((SELECT note_id FROM anki_cards WHERE id = ?), '')
           AND suspended = 0
           AND length(trim(answer_snippet)) > 0
         ORDER BY RANDOM()
         LIMIT 24`,
      )
      .all(...ids, cardId, cardId);

    for (const r of distractorRows) {
      if (choices.length >= 4) break;
      const snippet = String(r.answer_snippet ?? '').trim().slice(0, 140);
      if (!snippet) continue;
      const key = snippet.toLowerCase();
      if (seen.has(key)) continue;
      seen.add(key);
      choices.push({ cardId: String(r.id), label: snippet, isCorrect: false });
    }

    // Fisher-Yates shuffle
    for (let i = choices.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [choices[i], choices[j]] = [choices[j], choices[i]];
    }
    return choices;
  }

  answerCard(
    cardId: string,
    rating: AnkiRating,
    studyMode: AnkiStudyMode,
    durationMs = 0,
    now = Date.now(),
  ): AnkiAnswerResult {
    const row = this.db
      .prepare(
        `SELECT
           c.*,
           d.name AS deck_name,
           n.name AS model_name,
           n.is_cloze,
           n.css,
           n.field_names_json,
           n.templates_json
         FROM anki_cards c
         JOIN anki_decks d ON d.id = c.deck_id
         JOIN anki_notetypes n ON n.id = c.notetype_id
         WHERE c.id = ?`,
      )
      .get(cardId);
    if (!row) throw new Error('Tarjeta no encontrada.');

    const current = this.mapCardRow(row);
    const previousSnapshot = {
      state: current.state,
      dueAt: current.dueAt,
      intervalDays: current.intervalDays,
      easeFactor: current.easeFactor,
      reps: current.reps,
      lapses: current.lapses,
    };

    const next =
      studyMode === 'SRS'
        ? computeNextSchedule(previousSnapshot, rating, now)
        : { ...previousSnapshot, delayMs: 0 };

    const dayKey = formatDayKey(new Date(now));
    this.db.exec('BEGIN');
    let reviewId = 0;
    try {
      if (studyMode === 'SRS') {
        this.db
          .prepare(
            `UPDATE anki_cards
             SET state = ?, due_at = ?, interval_days = ?, ease_factor = ?, reps = ?, lapses = ?
             WHERE id = ?`,
          )
          .run(
            next.state,
            next.dueAt,
            next.intervalDays,
            next.easeFactor,
            next.reps,
            next.lapses,
            cardId,
          );
      }

      this.db
        .prepare('UPDATE anki_decks SET last_studied_at = ? WHERE id = ?')
        .run(now, current.deckId);

      const rev = this.db
        .prepare(
          `INSERT INTO anki_reviews (card_id, deck_id, rating, study_mode, duration_ms, reviewed_at, day_key)
           VALUES (?, ?, ?, ?, ?, ?, ?)`,
        )
        .run(cardId, current.deckId, rating, studyMode, Math.max(0, Math.round(durationMs)), now, dayKey);
      reviewId = Number(rev.lastInsertRowid);
      this.db.exec('COMMIT');
    } catch (err) {
      this.db.exec('ROLLBACK');
      throw err;
    }

    return {
      card: {
        ...current,
        state: next.state,
        dueAt: next.dueAt,
        intervalDays: next.intervalDays,
        easeFactor: next.easeFactor,
        reps: next.reps,
        lapses: next.lapses,
      },
      reviewId,
      previousSnapshot,
    };
  }

  undoReview(
    cardId: string,
    reviewId: number,
    previousSnapshot: AnkiAnswerResult['previousSnapshot'],
  ): boolean {
    this.db.exec('BEGIN');
    try {
      this.db
        .prepare(
          `UPDATE anki_cards
           SET state = ?, due_at = ?, interval_days = ?, ease_factor = ?, reps = ?, lapses = ?
           WHERE id = ?`,
        )
        .run(
          previousSnapshot.state,
          previousSnapshot.dueAt,
          previousSnapshot.intervalDays,
          previousSnapshot.easeFactor,
          previousSnapshot.reps,
          previousSnapshot.lapses,
          cardId,
        );
      if (reviewId > 0) {
        this.db.prepare('DELETE FROM anki_reviews WHERE id = ?').run(reviewId);
      }
      this.db.exec('COMMIT');
      return true;
    } catch {
      this.db.exec('ROLLBACK');
      return false;
    }
  }

  toggleCardFlag(cardId: string): boolean {
    const row = this.db.prepare('SELECT flagged FROM anki_cards WHERE id = ?').get(cardId);
    const next = Number(row?.flagged ?? 0) === 1 ? 0 : 1;
    this.db.prepare('UPDATE anki_cards SET flagged = ? WHERE id = ?').run(next, cardId);
    return next === 1;
  }

  toggleCardSuspend(cardId: string): boolean {
    const row = this.db.prepare('SELECT suspended FROM anki_cards WHERE id = ?').get(cardId);
    const next = Number(row?.suspended ?? 0) === 1 ? 0 : 1;
    this.db.prepare('UPDATE anki_cards SET suspended = ? WHERE id = ?').run(next, cardId);
    return next === 1;
  }

  deleteCard(cardId: string): boolean {
    const res = this.db.prepare('DELETE FROM anki_cards WHERE id = ?').run(cardId);
    return Number(res.changes) > 0;
  }

  resetDeckProgress(deckId: string): number {
    const { ids } = this.getDeckAndSubdeckIds(deckId);
    const placeholders = ids.map(() => '?').join(', ');
    const res = this.db
      .prepare(
        `UPDATE anki_cards
         SET state = 'NEW', due_at = 0, interval_days = 0, ease_factor = 2.5, reps = 0, lapses = 0
         WHERE deck_id IN (${placeholders})`,
      )
      .run(...ids);
    return Number(res.changes);
  }

  deleteDeck(deckId: string): boolean {
    const row = this.db.prepare('SELECT import_id FROM anki_decks WHERE id = ?').get(deckId);
    if (!row) return false;
    const importId = String(row.import_id);

    this.db.prepare('DELETE FROM anki_decks WHERE id = ?').run(deckId);
    this.db.prepare('DELETE FROM anki_reviews WHERE deck_id = ?').run(deckId);

    // If no decks remain for that import, delete import row + clean disk media folder!
    const remaining = this.db
      .prepare('SELECT COUNT(*) AS cnt FROM anki_decks WHERE import_id = ?')
      .get(importId);
    if (Number(remaining?.cnt ?? 0) === 0) {
      this.db.prepare('DELETE FROM anki_imports WHERE id = ?').run(importId);
      const mediaDir = path.join(this.mediaRootDir, importId);
      fs.rmSync(mediaDir, { recursive: true, force: true });
    }
    return true;
  }

  createManualCard(input: {
    deckName: string;
    front: string;
    back: string;
    tags?: string[];
    isCloze?: boolean;
  }): AnkiCardView {
    const now = Date.now();
    const cleanDeckName = input.deckName.trim() || 'Mis Flashcards Lumen';
    const isCloze = Boolean(input.isCloze || /\{\{c\d+::/i.test(input.front));

    // Reuse existing deck with same name or create a manual import+deck
    let deckRow = this.db
      .prepare('SELECT id, import_id FROM anki_decks WHERE name = ? COLLATE NOCASE LIMIT 1')
      .get(cleanDeckName);

    let importId: string;
    let deckId: string;

    this.db.exec('BEGIN');
    try {
      if (deckRow) {
        deckId = String(deckRow.id);
        importId = String(deckRow.import_id);
      } else {
        importId = `manual_${now}_${crypto.randomBytes(3).toString('hex')}`;
        deckId = `deck_${importId}`;
        this.db
          .prepare(
            `INSERT INTO anki_imports (id, source_file_name, format_version, media_count, imported_at)
             VALUES (?, 'Creado en LumenPDF', 'LEGACY_V11', 0, ?)`,
          )
          .run(importId, now);
        this.db
          .prepare(
            `INSERT INTO anki_decks (id, import_id, anki_deck_id, name, description, imported_at, last_studied_at)
             VALUES (?, ?, 'manual', ?, 'Mazo creado desde LumenPDF', ?, ?)`,
          )
          .run(deckId, importId, cleanDeckName, now, now);
      }

      const ntId = `nt_${importId}_${isCloze ? 'cloze' : 'basic'}`;
      const existingNt = this.db.prepare('SELECT id FROM anki_notetypes WHERE id = ?').get(ntId);
      if (!existingNt) {
        const fieldNames = isCloze ? ['Text', 'Extra'] : ['Front', 'Back'];
        const templates = isCloze
          ? [
              {
                ord: 0,
                name: 'Cloze',
                qfmt: '{{cloze:Text}}',
                afmt: '{{cloze:Text}}<br><div class="extra">{{Extra}}</div>',
              },
            ]
          : [
              {
                ord: 0,
                name: 'Card 1',
                qfmt: '{{Front}}',
                afmt: '{{FrontSide}}<hr id=answer>{{Back}}',
              },
            ];
        this.db
          .prepare(
            `INSERT INTO anki_notetypes (id, import_id, anki_model_id, name, is_cloze, css, field_names_json, templates_json)
             VALUES (?, ?, ?, ?, ?, '', ?, ?)`,
          )
          .run(
            ntId,
            importId,
            isCloze ? 'cloze' : 'basic',
            isCloze ? 'Lumen Cloze' : 'Lumen Basic',
            isCloze ? 1 : 0,
            JSON.stringify(fieldNames),
            JSON.stringify(templates),
          );
      }

      const fields = isCloze
        ? { Text: input.front, Extra: input.back }
        : { Front: input.front, Back: input.back };
      const tagsText = (input.tags ?? []).join(' ').trim();
      const searchText = `${stripHtmlForSnippet(input.front)} ${stripHtmlForSnippet(input.back)} ${tagsText}`
        .slice(0, 1200)
        .toLowerCase();

      // Deduplicate identical manual cards in the same deck (e.g. re-clicking "Crear mazo en Anki Studio")
      const existingDup = this.db
        .prepare(
          `SELECT
             c.*,
             d.name AS deck_name,
             n.name AS model_name,
             n.is_cloze,
             n.css,
             n.field_names_json,
             n.templates_json
           FROM anki_cards c
           JOIN anki_decks d ON d.id = c.deck_id
           JOIN anki_notetypes n ON n.id = c.notetype_id
           WHERE c.deck_id = ? AND c.fields_json = ?
           LIMIT 1`,
        )
        .get(deckId, JSON.stringify(fields));
      if (existingDup) {
        this.db.exec('COMMIT');
        return this.mapCardRow(existingDup);
      }

      // Extract all distinct Cloze ordinals (c1 -> ord 0, c2 -> ord 1, ...)
      const ords: number[] = [];
      if (isCloze) {
        const seenOrds = new Set<number>();
        const re = /\{\{c(\d+)::/gi;
        let m: RegExpExecArray | null;
        while ((m = re.exec(input.front)) !== null) {
          const ordVal = Math.max(0, Number.parseInt(m[1], 10) - 1);
          if (!seenOrds.has(ordVal)) {
            seenOrds.add(ordVal);
            ords.push(ordVal);
          }
        }
      }
      if (ords.length === 0) ords.push(0);

      const noteId = `note_${now}_${crypto.randomBytes(3).toString('hex')}`;
      const insertStmt = this.db.prepare(
        `INSERT INTO anki_cards (
          id, import_id, deck_id, notetype_id, note_id, ord,
          fields_json, tags_text, search_text, answer_snippet,
          state, due_at, interval_days, ease_factor, reps, lapses,
          flagged, suspended, created_at
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'NEW', 0, 0, 2.5, 0, 0, 0, 0, ?)`,
      );

      let firstCardId = '';
      for (const ord of ords) {
        const cardId = `card_${now}_${ord}_${crypto.randomBytes(4).toString('hex')}`;
        if (!firstCardId) firstCardId = cardId;
        const answerSnippet = isCloze
          ? stripHtmlForSnippet(input.front).slice(0, 140)
          : stripHtmlForSnippet(input.back).slice(0, 180);

        insertStmt.run(
          cardId,
          importId,
          deckId,
          ntId,
          noteId,
          ord,
          JSON.stringify(fields),
          tagsText,
          searchText,
          answerSnippet,
          now,
        );
      }

      this.db.exec('COMMIT');

      const created = this.db
        .prepare(
          `SELECT
             c.*,
             d.name AS deck_name,
             n.name AS model_name,
             n.is_cloze,
             n.css,
             n.field_names_json,
             n.templates_json
           FROM anki_cards c
           JOIN anki_decks d ON d.id = c.deck_id
           JOIN anki_notetypes n ON n.id = c.notetype_id
           WHERE c.id = ?`,
        )
        .get(firstCardId);
      if (!created) throw new Error('Error al crear tarjeta');
      return this.mapCardRow(created);
    } catch (err) {
      this.db.exec('ROLLBACK');
      throw err;
    }
  }

  browseCards(filter: AnkiBrowseFilter, now = Date.now()): AnkiBrowseResult {
    const clauses: string[] = ['1 = 1'];
    const params: unknown[] = [];

    if (filter.deckId) {
      try {
        const { ids } = this.getDeckAndSubdeckIds(filter.deckId);
        clauses.push(`c.deck_id IN (${ids.map(() => '?').join(', ')})`);
        params.push(...ids);
      } catch {
        return { total: 0, offset: 0, limit: filter.limit ?? 50, cards: [] };
      }
    }

    const q = (filter.query ?? '').trim().toLowerCase();
    if (q) {
      clauses.push('(c.search_text LIKE ? OR d.name LIKE ?)');
      params.push(`%${q}%`, `%${q}%`);
    }

    switch (filter.status) {
      case 'NEW':
        clauses.push("c.state = 'NEW' AND c.suspended = 0");
        break;
      case 'DUE':
        clauses.push(
          "c.suspended = 0 AND ((c.state IN ('LEARNING', 'RELEARNING') AND c.due_at <= ?) OR (c.state = 'REVIEW' AND c.due_at <= ?))",
        );
        params.push(now + 15 * MINUTE_MS, now);
        break;
      case 'MATURE':
        clauses.push("c.suspended = 0 AND c.state = 'REVIEW' AND c.interval_days >= 21");
        break;
      case 'FLAGGED':
        clauses.push('c.flagged = 1');
        break;
      case 'SUSPENDED':
        clauses.push('c.suspended = 1');
        break;
      default:
        break;
    }

    const where = clauses.join(' AND ');
    const limit = Math.max(10, Math.min(200, filter.limit ?? 50));
    const offset = Math.max(0, filter.offset ?? 0);

    const countRow = this.db
      .prepare(
        `SELECT COUNT(*) AS cnt
         FROM anki_cards c
         JOIN anki_decks d ON d.id = c.deck_id
         WHERE ${where}`,
      )
      .get(...params);

    const rows = this.db
      .prepare(
        `SELECT
           c.*,
           d.name AS deck_name,
           n.name AS model_name,
           n.is_cloze,
           n.css,
           n.field_names_json,
           n.templates_json
         FROM anki_cards c
         JOIN anki_decks d ON d.id = c.deck_id
         JOIN anki_notetypes n ON n.id = c.notetype_id
         WHERE ${where}
         ORDER BY c.flagged DESC, c.due_at ASC, c.id ASC
         LIMIT ? OFFSET ?`,
      )
      .all(...params, limit, offset);

    return {
      total: Number(countRow?.cnt ?? 0),
      offset,
      limit,
      cards: rows.map((r) => this.mapCardRow(r)),
    };
  }

  resolveMediaFile(importId: string, rawFilename: string): string | null {
    if (!/^[a-zA-Z0-9_-]+$/.test(importId)) return null;
    const cleanName = rawFilename.replace(/^\/+/, '').trim();
    if (!cleanName || cleanName.includes('..')) return null;

    const row = this.db
      .prepare('SELECT disk_file FROM anki_media WHERE import_id = ? AND filename_lower = ? LIMIT 1')
      .get(importId, cleanName.toLowerCase());
    if (!row || typeof row.disk_file !== 'string') return null;

    const rootResolved = path.resolve(this.mediaRootDir);
    const fullPath = path.resolve(this.mediaRootDir, importId, row.disk_file);
    if (!fullPath.startsWith(rootResolved + path.sep)) return null;
    return fs.existsSync(fullPath) ? fullPath : null;
  }

  getStudyStats(now = Date.now()): AnkiStudyStats {
    const decks = this.listDecks(now);
    const totalDecks = decks.length;
    const totalCards = decks.reduce((s, d) => s + d.totalCards, 0);
    const dueToday = decks.reduce((s, d) => s + d.reviewDueCount + d.learningCount, 0);
    const matureCards = decks.reduce((s, d) => s + d.matureCount, 0);
    const learningCards = decks.reduce((s, d) => s + d.learningCount, 0);
    const newCards = decks.reduce((s, d) => s + d.newCount, 0);

    const todayKey = formatDayKey(new Date(now));
    const todayRow = this.db
      .prepare(
        `SELECT
           COUNT(*) AS total,
           SUM(CASE WHEN rating >= 2 THEN 1 ELSE 0 END) AS ok
         FROM anki_reviews
         WHERE day_key = ?`,
      )
      .get(todayKey);

    const studiedToday = Number(todayRow?.total ?? 0);
    const correctToday = Number(todayRow?.ok ?? 0);
    const accuracyPercent = studiedToday > 0 ? Math.round((correctToday / studiedToday) * 100) : 0;

    // 90-day heatmap
    const startDate = new Date(now - 89 * DAY_MS);
    const startKey = formatDayKey(startDate);
    const dayRows = this.db
      .prepare(
        `SELECT
           day_key,
           COUNT(*) AS cnt,
           SUM(CASE WHEN rating >= 2 THEN 1 ELSE 0 END) AS ok
         FROM anki_reviews
         WHERE day_key >= ?
         GROUP BY day_key
         ORDER BY day_key ASC`,
      )
      .all(startKey);

    const byDay = new Map<string, { count: number; correct: number }>();
    for (const r of dayRows) {
      byDay.set(String(r.day_key), {
        count: Number(r.cnt ?? 0),
        correct: Number(r.ok ?? 0),
      });
    }

    const heatmap: AnkiHeatmapDay[] = [];
    for (let i = 89; i >= 0; i--) {
      const key = formatDayKey(new Date(now - i * DAY_MS));
      const stat = byDay.get(key);
      heatmap.push({ dayKey: key, count: stat?.count ?? 0, correct: stat?.correct ?? 0 });
    }

    // Streak days
    let streakDays = 0;
    for (let i = 0; i < 365; i++) {
      const key = formatDayKey(new Date(now - i * DAY_MS));
      const stat = byDay.get(key);
      if (stat && stat.count > 0) {
        streakDays++;
      } else if (i === 0) {
        // Allow today not yet studied if yesterday was studied
        continue;
      } else {
        break;
      }
    }

    return {
      totalDecks,
      totalCards,
      dueToday,
      studiedToday,
      correctToday,
      accuracyPercent,
      streakDays,
      matureCards,
      learningCards,
      newCards,
      heatmap,
    };
  }
}
