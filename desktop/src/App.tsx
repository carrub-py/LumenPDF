import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  ArrowDownCircle,
  BookOpen,
  CheckCircle2,
  Cloud,
  Columns2,
  FileText,
  Keyboard,
  Layers,
  RefreshCw,
  Upload,
  Wifi,
  Wrench,
  X,
} from 'lucide-react';
import {
  AnnotationStroke,
  ComfortProfile,
  DEFAULT_PREFERENCES,
  DEFAULT_SYNC_CONFIG,
  EMPTY_DB_STATE,
  isMarkdownDocument,
  isMarkdownPath,
  LumenBackupPayload,
  LumenDatabaseState,
  PdfDocumentRecord,
  ReaderPreferences,
  SavedSignature,
  StickyNote,
  SyncConfig,
} from './types/lumen';
import type { UpdateCheckResult, WifiServerStatus } from './types/global';
import {
  buildRedmiPadCompatibleBackup,
  todayDayKey,
} from './utils/geometry';
import { mergeBidirectionalSync } from './utils/syncEngine';
import { generateCoverThumbnail, isPdfPasswordError, loadPdfDocument } from './pdf/pdfjsEngine';
import { generateWelcomeGuidePdfBytes } from './pdf/pdfExportAndTools';
import {
  generateMarkdownThumbnailDataUrl,
  parseMarkdownDocument,
} from './utils/markdownEngine';
import { LibraryView } from './components/LibraryView';
import { ReaderPane } from './components/ReaderPane';
import { MarkdownReaderPane } from './components/MarkdownReaderPane';
import { PomodoroControl } from './components/PomodoroControl';
import { PdfToolboxModal } from './components/PdfToolboxModal';
import { DriveSyncModal, SyncHubTab } from './components/DriveSyncModal';
import { AnkiHubView } from './components/AnkiHubView';

export const App: React.FC = () => {
  const [db, setDb] = useState<LumenDatabaseState>(EMPTY_DB_STATE);
  const [ready, setReady] = useState(false);
  const [openTabIds, setOpenTabIds] = useState<string[]>([]);
  const [activeTab, setActiveTab] = useState<'LIBRARY' | 'ANKI' | string>('LIBRARY');
  const [splitDocId, setSplitDocId] = useState<string | null>(null);
  const [splitAnki, setSplitAnki] = useState(false);
  const [focusedSplitArea, setFocusedSplitArea] = useState<'PDF' | 'ANKI'>('PDF');
  const [ankiDueBadge, setAnkiDueBadge] = useState(0);
  const [pendingAnkiImports, setPendingAnkiImports] = useState<string[]>([]);
  const [showToolbox, setShowToolbox] = useState(false);
  const [showDriveSync, setShowDriveSync] = useState(false);
  const [syncModalTab, setSyncModalTab] = useState<SyncHubTab>('WIFI');
  const [wifiStatus, setWifiStatus] = useState<WifiServerStatus | null>(null);
  const [updateInfo, setUpdateInfo] = useState<UpdateCheckResult | null>(null);
  const [handoffPageMap, setHandoffPageMap] = useState<Record<string, number>>({});
  const [showShortcuts, setShowShortcuts] = useState(false);
  const [isSyncing, setIsSyncing] = useState(false);
  const [isDraggingFiles, setIsDraggingFiles] = useState(false);
  const [toast, setToast] = useState<string | null>(null);

  const dbRef = useRef<LumenDatabaseState>(EMPTY_DB_STATE);
  const syncInProgressRef = useRef(false);
  const inFlightImportsRef = useRef<Set<string>>(new Set());
  const toastTimerRef = useRef<number | null>(null);
  const saveTimerRef = useRef<number | null>(null);
  const autoSyncTimerRef = useRef<number | null>(null);

  useEffect(() => {
    dbRef.current = db;
  }, [db]);

  const notify = useCallback((msg: string) => {
    setToast(msg);
    if (toastTimerRef.current) window.clearTimeout(toastTimerRef.current);
    toastTimerRef.current = window.setTimeout(() => setToast(null), 3600);
  }, []);

  useEffect(() => {
    document.documentElement.setAttribute(
      'data-app-theme',
      db.preferences.appDarkMode ? 'dark' : 'light',
    );
  }, [db.preferences.appDarkMode]);

  const persistState = useCallback((next: LumenDatabaseState) => {
    if (saveTimerRef.current) window.clearTimeout(saveTimerRef.current);
    saveTimerRef.current = window.setTimeout(() => {
      window.lumenApi.saveState(next).catch(() => {});
    }, 220);
  }, []);

  const updateDb = useCallback(
    (updater: (prev: LumenDatabaseState) => LumenDatabaseState) => {
      setDb((prev) => {
        const next = updater(prev);
        dbRef.current = next;
        persistState(next);
        return next;
      });
    },
    [persistState],
  );

  const importFilesIntoLibrary = useCallback(
    async (
      files: Array<{ filePath: string; title: string; fileSizeBytes: number }>,
      collectionId: string | null = null,
      openFirst = false,
      silent = false,
    ): Promise<number> => {
      if (files.length === 0) return 0;
      let firstDocId: string | null = null;
      let addedCount = 0;

      for (const f of files) {
        const pathKey = f.filePath.toLowerCase();
        const titleKey = f.title.trim().toLowerCase();
        if (inFlightImportsRef.current.has(pathKey) || inFlightImportsRef.current.has(titleKey)) {
          continue;
        }
        const existing = dbRef.current.documents.find(
          (d) =>
            d.filePath.toLowerCase() === pathKey ||
            d.title.trim().toLowerCase() === titleKey,
        );
        if (existing) {
          if (!firstDocId) firstDocId = existing.id;
          continue;
        }
        inFlightImportsRef.current.add(pathKey);
        inFlightImportsRef.current.add(titleKey);
        try {
          const isMd = isMarkdownPath(f.filePath);
          let pageCount = 1;
          let thumb: string | null = null;
          if (isMd) {
            const mdText = await window.lumenApi.readTextFile(f.filePath);
            const parsedMd = parseMarkdownDocument(mdText);
            pageCount = parsedMd.virtualPageCount;
            thumb = generateMarkdownThumbnailDataUrl(f.title, mdText);
          } else {
            const bytes = await window.lumenApi.readPdfBytes(f.filePath);
            const doc = await loadPdfDocument(bytes);
            pageCount = doc.numPages;
            thumb = await generateCoverThumbnail(doc);
            doc.destroy();
          }

          const id = crypto.randomUUID();
          if (thumb) await window.lumenApi.saveThumbnail(id, thumb);
          const now = Date.now();
          const record: PdfDocumentRecord = {
            id,
            title: f.title,
            filePath: f.filePath,
            sourceUri: f.filePath,
            format: isMd ? 'MARKDOWN' : 'PDF',
            collectionId,
            pageCount,
            currentPage: 0,
            fileSizeBytes: f.fileSizeBytes,
            isFavorite: false,
            addedAt: now,
            lastOpenedAt: now,
            totalReadSeconds: 0,
          };
          updateDb((prev) => {
            if (
              prev.documents.some(
                (d) =>
                  d.filePath.toLowerCase() === pathKey ||
                  d.title.trim().toLowerCase() === titleKey,
              )
            ) {
              return prev;
            }
            return { ...prev, documents: [record, ...prev.documents] };
          });
          if (!firstDocId) firstDocId = id;
          addedCount++;
        } catch (err) {
          if (isPdfPasswordError(err)) {
            const id = crypto.randomUUID();
            const now = Date.now();
            const record: PdfDocumentRecord = {
              id,
              title: f.title,
              filePath: f.filePath,
              sourceUri: f.filePath,
              collectionId,
              pageCount: 0,
              currentPage: 0,
              fileSizeBytes: f.fileSizeBytes,
              isFavorite: false,
              addedAt: now,
              lastOpenedAt: now,
              totalReadSeconds: 0,
            };
            updateDb((prev) => {
              if (
                prev.documents.some(
                  (d) =>
                    d.filePath.toLowerCase() === pathKey ||
                    d.title.trim().toLowerCase() === titleKey,
                )
              ) {
                return prev;
              }
              return { ...prev, documents: [record, ...prev.documents] };
            });
            if (!firstDocId) firstDocId = id;
            addedCount++;
          }
        } finally {
          inFlightImportsRef.current.delete(pathKey);
          inFlightImportsRef.current.delete(titleKey);
        }
      }

      if (!silent && addedCount > 0) {
        notify(
          addedCount === 1
            ? 'Documento agregado a tu biblioteca'
            : `Se agregaron ${addedCount} documentos a tu biblioteca`,
        );
      }
      if (openFirst && firstDocId) {
        setOpenTabIds((prev) => (prev.includes(firstDocId!) ? prev : [...prev, firstDocId!]));
        setActiveTab(firstDocId);
      }
      return addedCount;
    },
    [updateDb, notify],
  );

  // Bidirectional Cloud / Google Drive Sync Runner
  const runCloudSync = useCallback(
    async (overrideConfig?: Partial<SyncConfig>, silent = false) => {
      if (syncInProgressRef.current) return;
      const cfg: SyncConfig = {
        ...DEFAULT_SYNC_CONFIG,
        ...(dbRef.current.syncConfig || {}),
        ...(overrideConfig || {}),
      };
      if (cfg.mode === 'NONE') return;

      syncInProgressRef.current = true;
      setIsSyncing(true);
      try {
        if (cfg.mode === 'FOLDER' && cfg.folderPath) {
          const { remoteJson, discoveredPdfs } = await window.lumenApi.readSyncFolder(cfg.folderPath);
          const importedCount = await importFilesIntoLibrary(discoveredPdfs, null, false, true);

          let mergedAnnotations = 0;
          if (remoteJson) {
            try {
              const remotePayload = JSON.parse(remoteJson) as LumenBackupPayload;
              const merged = mergeBidirectionalSync(dbRef.current, remotePayload);
              mergedAnnotations = merged.annotationsAddedOrUpdated;
              dbRef.current = merged.nextState;
              setDb(merged.nextState);
              persistState(merged.nextState);
            } catch {
              // Ignore malformed remote file and overwrite with clean local backup
            }
          }

          const outPayload = buildRedmiPadCompatibleBackup(dbRef.current);
          const pdfsToMirror = cfg.syncPdfsInFolder
            ? dbRef.current.documents
                .filter((d) => d.id !== 'lumen-welcome-guide-v2')
                .map((d) => ({ filePath: d.filePath, title: d.title }))
            : [];
          const { mirroredCount } = await window.lumenApi.writeSyncFolder(
            cfg.folderPath,
            JSON.stringify(outPayload),
            pdfsToMirror,
          );

          const summary = [
            importedCount > 0 ? `+${importedCount} PDFs` : null,
            mirroredCount > 0 ? `${mirroredCount} subidos` : null,
            mergedAnnotations > 0 ? `+${mergedAnnotations} marcas` : null,
          ]
            .filter(Boolean)
            .join(', ') || 'Todo al día';

          updateDb((prev) => ({
            ...prev,
            syncConfig: {
              ...DEFAULT_SYNC_CONFIG,
              ...(prev.syncConfig || {}),
              ...overrideConfig,
              lastSyncedAt: Date.now(),
              lastSyncSummary: summary,
            },
          }));
          if (!silent) notify(`Carpeta sincronizada (${summary})`);
        } else if (cfg.mode === 'GOOGLE_DRIVE_API') {
          const existingTitlesLower = dbRef.current.documents.map((d) => d.title.trim().toLowerCase());
          const { remoteJson, downloadedPdfs } = await window.lumenApi.googleDrivePull(
            cfg.googleDriveFolderName || 'LumenPDF Sync',
            existingTitlesLower,
          );
          const importedCount = await importFilesIntoLibrary(downloadedPdfs, null, false, true);

          let mergedAnnotations = 0;
          if (remoteJson) {
            try {
              const remotePayload = JSON.parse(remoteJson) as LumenBackupPayload;
              const merged = mergeBidirectionalSync(dbRef.current, remotePayload);
              mergedAnnotations = merged.annotationsAddedOrUpdated;
              dbRef.current = merged.nextState;
              setDb(merged.nextState);
              persistState(merged.nextState);
            } catch {
              // Ignore malformed remote file
            }
          }

          const outPayload = buildRedmiPadCompatibleBackup(dbRef.current);
          const pdfsToUpload = cfg.syncPdfsInFolder
            ? dbRef.current.documents
                .filter((d) => d.id !== 'lumen-welcome-guide-v2')
                .map((d) => ({ filePath: d.filePath, title: d.title }))
            : [];
          const { uploadedPdfCount } = await window.lumenApi.googleDrivePush(
            cfg.googleDriveFolderName || 'LumenPDF Sync',
            JSON.stringify(outPayload),
            pdfsToUpload,
          );

          const summary = [
            importedCount > 0 ? `+${importedCount} PDFs descargados` : null,
            uploadedPdfCount > 0 ? `${uploadedPdfCount} PDFs subidos` : null,
            mergedAnnotations > 0 ? `+${mergedAnnotations} marcas` : null,
          ]
            .filter(Boolean)
            .join(', ') || 'Todo al día';

          updateDb((prev) => ({
            ...prev,
            syncConfig: {
              ...DEFAULT_SYNC_CONFIG,
              ...(prev.syncConfig || {}),
              ...overrideConfig,
              lastSyncedAt: Date.now(),
              lastSyncSummary: summary,
            },
          }));
          if (!silent) notify(`Google Drive sincronizado (${summary})`);
        }
      } catch (err) {
        if (!silent) notify(`Error al sincronizar: ${(err as Error).message}`);
      } finally {
        syncInProgressRef.current = false;
        setIsSyncing(false);
      }
    },
    [importFilesIntoLibrary, persistState, updateDb, notify],
  );

  // Schedule debounced auto-sync after edits when autoSyncEnabled is ON
  const scheduleAutoSync = useCallback(() => {
    const cfg = dbRef.current.syncConfig;
    if (!cfg || cfg.mode === 'NONE' || !cfg.autoSyncEnabled) return;
    if (autoSyncTimerRef.current) window.clearTimeout(autoSyncTimerRef.current);
    autoSyncTimerRef.current = window.setTimeout(() => {
      runCloudSync(undefined, true);
    }, 3800);
  }, [runCloudSync]);

  const updateDbAndSync = useCallback(
    (updater: (prev: LumenDatabaseState) => LumenDatabaseState) => {
      updateDb(updater);
      scheduleAutoSync();
    },
    [updateDb, scheduleAutoSync],
  );

  const refreshAnkiDueBadge = useCallback(() => {
    window.lumenApi
      .ankiGetStats()
      .then((s) => setAnkiDueBadge(s.dueToday))
      .catch(() => {});
  }, []);

  const convertMarkdownAndOpenPdf = useCallback(
    async (pdfBytes: Uint8Array, baseTitle: string) => {
      const id = crypto.randomUUID();
      const saved = await window.lumenApi.saveManagedPdf(id, pdfBytes);
      const pdfDoc = await loadPdfDocument(pdfBytes);
      const thumb = await generateCoverThumbnail(pdfDoc);
      const pageCount = pdfDoc.numPages;
      pdfDoc.destroy();
      if (thumb) await window.lumenApi.saveThumbnail(id, thumb);

      let finalTitle = baseTitle;
      const existingTitles = new Set(dbRef.current.documents.map((d) => d.title.trim().toLowerCase()));
      let suffix = 2;
      while (existingTitles.has(finalTitle.trim().toLowerCase())) {
        finalTitle = `${baseTitle} ${suffix++}`;
      }

      const now = Date.now();
      const record: PdfDocumentRecord = {
        id,
        title: finalTitle,
        filePath: saved.filePath,
        sourceUri: saved.filePath,
        format: 'PDF',
        collectionId: null,
        pageCount,
        currentPage: 0,
        fileSizeBytes: saved.fileSizeBytes,
        isFavorite: false,
        addedAt: now,
        lastOpenedAt: now,
        totalReadSeconds: 0,
      };
      updateDbAndSync((prev) => ({
        ...prev,
        documents: [record, ...prev.documents],
      }));
      setOpenTabIds((prev) => (prev.includes(id) ? prev : [...prev, id]));
      setActiveTab(id);
      notify(`PDF generado (${pageCount} pág.) y abierto listo para subrayar y dibujar`);
    },
    [updateDbAndSync, notify],
  );

  const createWelcomeGuide = useCallback(
    async (openAfter = false) => {
      const id = 'lumen-welcome-guide-v2';
      const bytes = await generateWelcomeGuidePdfBytes();
      const saved = await window.lumenApi.saveManagedPdf(id, bytes);
      const pdfDoc = await loadPdfDocument(bytes);
      const thumb = await generateCoverThumbnail(pdfDoc);
      const pageCount = pdfDoc.numPages;
      pdfDoc.destroy();
      if (thumb) await window.lumenApi.saveThumbnail(id, thumb);

      const now = Date.now();
      const record: PdfDocumentRecord = {
        id,
        title: 'Guía rápida de LumenPDF Desktop 2.3',
        filePath: saved.filePath,
        sourceUri: saved.filePath,
        collectionId: null,
        pageCount,
        currentPage: 0,
        fileSizeBytes: saved.fileSizeBytes,
        isFavorite: true,
        addedAt: now,
        lastOpenedAt: now,
        totalReadSeconds: 0,
      };
      updateDb((prev) => {
        if (prev.documents.some((d) => d.id === id)) return prev;
        return { ...prev, documents: [record, ...prev.documents] };
      });
      if (openAfter) {
        setOpenTabIds((prev) => (prev.includes(id) ? prev : [...prev, id]));
        setActiveTab(id);
      }
    },
    [updateDb],
  );

  // Initial load + welcome guide + folder watcher + startup sync
  useEffect(() => {
    let active = true;
    (async () => {
      const loaded = await window.lumenApi.loadState();
      if (!active) return;
      const merged: LumenDatabaseState = loaded
        ? {
            ...EMPTY_DB_STATE,
            ...loaded,
            preferences: { ...DEFAULT_PREFERENCES, ...(loaded.preferences || {}) },
            syncConfig: { ...DEFAULT_SYNC_CONFIG, ...(loaded.syncConfig || {}) },
          }
        : EMPTY_DB_STATE;
      dbRef.current = merged;
      setDb(merged);
      setReady(true);

      if (merged.documents.length === 0) {
        await createWelcomeGuide(false);
      }

      const pending = await window.lumenApi.getPendingLaunchFiles();
      if (pending.length > 0) {
        await importFilesIntoLibrary(pending, null, true);
      }

      const sc = merged.syncConfig;
      if (sc?.mode === 'FOLDER' && sc.folderPath) {
        await window.lumenApi.watchSyncFolder(sc.folderPath);
        if (sc.autoSyncEnabled) runCloudSync(sc, true);
      } else if (sc?.mode === 'GOOGLE_DRIVE_API' && sc.autoSyncEnabled) {
        runCloudSync(sc, true);
      }

      // Start Wi-Fi LAN Sync server automatically if enabled
      if (merged.wifiSyncEnabled !== false) {
        const ws = await window.lumenApi.wifiToggle(true);
        if (active) setWifiStatus(ws);
      } else {
        const ws = await window.lumenApi.wifiGetStatus();
        if (active) setWifiStatus(ws);
      }

      // Setup local watched folders and scan for newly dropped PDFs
      const watched = merged.watchedFolders || [];
      if (watched.length > 0) {
        await window.lumenApi.setWatchedFolders(watched);
        const found = await window.lumenApi.scanWatchedFolders(watched);
        if (found.length > 0) {
          await importFilesIntoLibrary(found, null, false, true);
        }
      }

      // Silent GitHub Releases update check in background
      window.lumenApi.checkForUpdates().then((info) => {
        if (active) setUpdateInfo(info);
      });
    })();

    const unsubExt = window.lumenApi.onExternalPdfs((files) => {
      if (files.length > 0) importFilesIntoLibrary(files, null, true);
    });
    const unsubWatch = window.lumenApi.onSyncFolderChanged(() => {
      runCloudSync(undefined, true);
    });
    const unsubWatchedFolders = window.lumenApi.onWatchedFolderPdfs((files) => {
      if (files.length > 0) {
        importFilesIntoLibrary(files, null, false, false);
      }
    });
    const unsubWifiMerge = window.lumenApi.onWifiMergeRequest(({ reqId, remoteBackupJson }) => {
      let current = dbRef.current;
      let addedCount = 0;
      if (remoteBackupJson) {
        try {
          const remotePayload = JSON.parse(remoteBackupJson) as LumenBackupPayload;
          const merged = mergeBidirectionalSync(current, remotePayload);
          current = merged.nextState;
          addedCount = merged.annotationsAddedOrUpdated;
          dbRef.current = current;
          setDb(current);
          persistState(current);
        } catch {
          // Ignore malformed remote JSON
        }
      }
      const outJson = JSON.stringify(buildRedmiPadCompatibleBackup(current));
      window.lumenApi.wifiSendMergeResponse(reqId, outJson);
      window.lumenApi.wifiGetStatus().then(setWifiStatus);
      notify(
        addedCount > 0
          ? `Wi-Fi Sync: +${addedCount} marcas/notas sincronizadas con Android`
          : 'Wi-Fi Sync completado con Android',
      );
    });
    const unsubWifiPdf = window.lumenApi.onWifiPdfReceived(async (file) => {
      await importFilesIntoLibrary(
        [{ filePath: file.filePath, title: file.title, fileSizeBytes: file.fileSizeBytes }],
        null,
        Boolean(file.openNow),
        false,
      );
      if (file.openNow && typeof file.pageIndex === 'number') {
        const match = dbRef.current.documents.find(
          (d) => d.title.trim().toLowerCase() === file.title.trim().toLowerCase(),
        );
        if (match) {
          setHandoffPageMap((prev) => ({ ...prev, [match.id]: file.pageIndex! }));
        }
      }
      window.lumenApi.wifiGetStatus().then(setWifiStatus);
    });
    const unsubWifiHandoff = window.lumenApi.onWifiHandoffOpen(({ title, pageIndex }) => {
      const match = dbRef.current.documents.find(
        (d) => d.title.trim().toLowerCase() === title.trim().toLowerCase(),
      );
      if (match) {
        updateDb((prev) => ({
          ...prev,
          documents: prev.documents.map((d) =>
            d.id === match.id ? { ...d, currentPage: pageIndex, lastOpenedAt: Date.now() } : d,
          ),
        }));
        setOpenTabIds((prev) => (prev.includes(match.id) ? prev : [...prev, match.id]));
        setActiveTab(match.id);
        setHandoffPageMap((prev) => ({ ...prev, [match.id]: pageIndex }));
        notify(`Continuando desde Android: ${match.title} (Pág. ${pageIndex + 1})`);
      } else {
        notify(`Handoff recibido para "${title}", pero todavía no se sincronizó el archivo PDF.`);
      }
      window.lumenApi.wifiGetStatus().then(setWifiStatus);
    });

    const unsubExtAnki = window.lumenApi.onExternalAnkiPackages((paths) => {
      if (paths.length > 0) {
        setPendingAnkiImports((prev) => [...prev, ...paths]);
        setActiveTab('ANKI');
      }
    });

    // Preload Anki pending count & any CLI-launched .apkg / .colpkg files
    window.lumenApi.ankiGetPendingFiles().then((files) => {
      if (active && files.length > 0) {
        setPendingAnkiImports((prev) => [...prev, ...files]);
        setActiveTab('ANKI');
      }
    });
    window.lumenApi.ankiGetStats().then((s) => {
      if (active) setAnkiDueBadge(s.dueToday);
    }).catch(() => {});

    return () => {
      active = false;
      unsubExt();
      unsubExtAnki();
      unsubWatch();
      unsubWatchedFolders();
      unsubWifiMerge();
      unsubWifiPdf();
      unsubWifiHandoff();
    };
  }, []);

  // Keep Wi-Fi server snapshot continuously aware of library files + active PDF & page for Handoff
  useEffect(() => {
    if (!ready) return;
    const curDoc =
      activeTab !== 'LIBRARY' && activeTab !== 'ANKI'
        ? db.documents.find((d) => d.id === activeTab) || null
        : null;
    window.lumenApi.wifiUpdateSnapshot(
      db.documents.map((d) => ({
        id: d.id,
        title: d.title,
        filePath: d.filePath,
        format: isMarkdownDocument(d) ? 'MARKDOWN' : 'PDF',
        pageCount: d.pageCount,
        currentPage: d.currentPage,
        fileSizeBytes: d.fileSizeBytes,
      })),
      curDoc?.title || null,
      curDoc?.currentPage || 0,
    );
  }, [ready, db.documents, activeTab]);

  // Periodic background poll for Google Drive API mode every 4 minutes
  useEffect(() => {
    const sc = db.syncConfig;
    if (!sc || sc.mode !== 'GOOGLE_DRIVE_API' || !sc.autoSyncEnabled) return;
    const id = window.setInterval(() => {
      runCloudSync(undefined, true);
    }, 4 * 60 * 1000);
    return () => window.clearInterval(id);
  }, [db.syncConfig?.mode, db.syncConfig?.autoSyncEnabled, runCloudSync]);

  // Track active reading seconds every 15s while a PDF tab is open & window is focused
  useEffect(() => {
    if (activeTab === 'LIBRARY' || activeTab === 'ANKI') return;
    const id = window.setInterval(() => {
      if (document.hidden || !document.hasFocus()) return;
      const day = todayDayKey();
      updateDb((prev) => ({
        ...prev,
        documents: prev.documents.map((d) =>
          d.id === activeTab ? { ...d, totalReadSeconds: (d.totalReadSeconds || 0) + 15 } : d,
        ),
        readingDays: {
          ...prev.readingDays,
          [day]: (prev.readingDays[day] || 0) + 15,
        },
      }));
    }, 15_000);
    return () => window.clearInterval(id);
  }, [activeTab, updateDb]);

  // Global keyboard shortcuts (including Ctrl+Tab / Ctrl+1..9 tab switching)
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      const targetEl = e.target as HTMLElement | null;
      const tag = targetEl?.tagName;
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || targetEl?.isContentEditable) return;
      if (document.querySelector('.modal-backdrop') && e.key !== 'F1') return;

      if (e.ctrlKey && e.key.toLowerCase() === 'o') {
        e.preventDefault();
        window.lumenApi.pickPdfs().then((picked) => importFilesIntoLibrary(picked, null, picked.length === 1));
      } else if (e.ctrlKey && e.key.toLowerCase() === 'w' && activeTab !== 'LIBRARY' && activeTab !== 'ANKI') {
        e.preventDefault();
        closeTab(activeTab);
      } else if (e.ctrlKey && e.key === 'Tab') {
        e.preventDefault();
        const allTabs: Array<'LIBRARY' | 'ANKI' | string> = ['LIBRARY', 'ANKI', ...openTabIds];
        if (allTabs.length > 1) {
          const curIdx = allTabs.indexOf(activeTab);
          const delta = e.shiftKey ? -1 : 1;
          const next = allTabs[(curIdx + delta + allTabs.length) % allTabs.length];
          setActiveTab(next);
        }
      } else if (e.ctrlKey && !e.altKey && e.key >= '1' && e.key <= '9') {
        const idx = Number(e.key) - 1;
        const allTabs: Array<'LIBRARY' | 'ANKI' | string> = ['LIBRARY', 'ANKI', ...openTabIds];
        if (idx < allTabs.length) {
          e.preventDefault();
          setActiveTab(allTabs[idx]);
        }
      } else if (e.key === 'F1' || (e.shiftKey && e.key === '?')) {
        e.preventDefault();
        setShowShortcuts((v) => !v);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [activeTab, openTabIds, importFilesIntoLibrary]);

  const openDocumentTab = useCallback((docId: string) => {
    setOpenTabIds((prev) => (prev.includes(docId) ? prev : [...prev, docId]));
    setActiveTab(docId);
  }, []);

  const closeTab = useCallback(
    (docId: string) => {
      setOpenTabIds((prev) => {
        const next = prev.filter((id) => id !== docId);
        if (activeTab === docId) {
          setActiveTab(next[next.length - 1] || 'LIBRARY');
        }
        return next;
      });
      if (splitDocId === docId) setSplitDocId(null);
    },
    [activeTab, splitDocId],
  );

  const updatePreferences = useCallback(
    (patch: Partial<ReaderPreferences>) => {
      updateDb((prev) => ({
        ...prev,
        preferences: { ...prev.preferences, ...patch },
      }));
    },
    [updateDb],
  );

  const updateSyncConfig = useCallback(
    (patch: Partial<SyncConfig>) => {
      updateDb((prev) => ({
        ...prev,
        syncConfig: {
          ...DEFAULT_SYNC_CONFIG,
          ...(prev.syncConfig || {}),
          ...patch,
        },
      }));
    },
    [updateDb],
  );

  const applyComfortProfile = useCallback(
    (profile: ComfortProfile) => {
      const patch: Partial<ReaderPreferences> =
        profile === 'DAY'
          ? { brightness: 0.96, warmFilterAlpha: 0, extraDimAlpha: 0, readingTheme: 'NORMAL' }
          : profile === 'WARM'
            ? { brightness: 0.85, warmFilterAlpha: 0.16, extraDimAlpha: 0, readingTheme: 'SEPIA' }
            : profile === 'NIGHT'
              ? { brightness: 0.65, warmFilterAlpha: 0.18, extraDimAlpha: 0.22, readingTheme: 'NIGHT' }
              : {
                  brightness: 0.92,
                  warmFilterAlpha: 0.06,
                  extraDimAlpha: 0,
                  readingTheme: 'LOW_CONTRAST',
                  cropMarginsEnabled: true,
                };
      updatePreferences(patch);
      notify(`Perfil "${profile === 'DAY' ? 'Día' : profile === 'WARM' ? 'Cálida' : profile === 'NIGHT' ? 'Noche' : 'Estudio'}" activado`);
    },
    [updatePreferences, notify],
  );

  const handleDrop = async (e: React.DragEvent) => {
    e.preventDefault();
    setIsDraggingFiles(false);
    const allPaths = Array.from(e.dataTransfer.files)
      .map((f) => window.lumenApi.getPathForDroppedFile(f))
      .filter(Boolean);

    const ankiPaths = allPaths.filter((p) => {
      const lower = p.toLowerCase();
      return lower.endsWith('.apkg') || lower.endsWith('.colpkg');
    });
    const docPaths = allPaths.filter((p) => {
      const lower = p.toLowerCase();
      return lower.endsWith('.pdf') || isMarkdownPath(lower);
    });

    if (ankiPaths.length > 0) {
      setPendingAnkiImports((prev) => [...prev, ...ankiPaths]);
      if (docPaths.length === 0) {
        setActiveTab('ANKI');
      }
    }

    if (docPaths.length > 0) {
      const infos = await window.lumenApi.inspectFiles(docPaths);
      await importFilesIntoLibrary(infos, null, true);
      scheduleAutoSync();
    }
  };

  const handleExportBackup = async () => {
    const payload = buildRedmiPadCompatibleBackup(db);
    const json = JSON.stringify(payload);
    const saved = await window.lumenApi.saveTextDialog(
      `LumenPDF_respaldo_${todayDayKey()}.json`,
      json,
      'json',
    );
    if (saved) notify('Respaldo JSON guardado (compatible con LumenPDF Android)');
  };

  const handleImportBackup = async () => {
    const raw = await window.lumenApi.openJsonBackup();
    if (!raw) return;
    try {
      const payload = JSON.parse(raw) as LumenBackupPayload;
      const merged = mergeBidirectionalSync(db, payload);
      dbRef.current = merged.nextState;
      setDb(merged.nextState);
      persistState(merged.nextState);
      notify(
        `Restaurado: ${merged.annotationsAddedOrUpdated} marcas/notas, ${merged.bookmarksMerged} marcadores y ${merged.collectionsMerged} colecciones`,
      );
    } catch {
      notify('El archivo seleccionado no es un respaldo JSON válido de LumenPDF.');
    }
  };

  const activeDoc =
    activeTab !== 'LIBRARY' && activeTab !== 'ANKI'
      ? db.documents.find((d) => d.id === activeTab) || null
      : null;
  const splitDoc = !splitAnki && splitDocId ? db.documents.find((d) => d.id === splitDocId) || null : null;
  const syncConfig = db.syncConfig || DEFAULT_SYNC_CONFIG;
  const brightnessDimAlpha = Math.max(0, Math.min(0.75, (1 - db.preferences.brightness) * 0.82));

  if (!ready) {
    return (
      <div className="app-shell" style={{ alignItems: 'center', justifyContent: 'center' }}>
        <div style={{ color: 'var(--text-muted)' }}>Iniciando LumenPDF Desktop...</div>
      </div>
    );
  }

  return (
    <div
      className="app-shell"
      onDragOver={(e) => {
        e.preventDefault();
        setIsDraggingFiles(true);
      }}
      onDragLeave={(e) => {
        if (e.currentTarget === e.target) setIsDraggingFiles(false);
      }}
      onDrop={handleDrop}
    >
      {/* Top Multi-Tab Strip + Direct Drive Sync + Toolbox + Pomodoro */}
      <header className="tab-strip">
        <button
          type="button"
          className={`tab-btn ${activeTab === 'LIBRARY' ? 'active' : ''}`}
          onClick={() => setActiveTab('LIBRARY')}
        >
          <BookOpen size={15} color="var(--primary)" />
          <span>Biblioteca</span>
        </button>

        <button
          type="button"
          className={`tab-btn ${activeTab === 'ANKI' ? 'active' : ''}`}
          onClick={() => setActiveTab('ANKI')}
          title="Estudiar e importar mazos Anki (.apkg / .colpkg)"
        >
          <Layers size={15} color="var(--secondary)" />
          <span>Anki</span>
          {ankiDueBadge > 0 && (
            <span className="anki-tab-badge">
              {ankiDueBadge > 999 ? '999+' : ankiDueBadge}
            </span>
          )}
        </button>

        <div className="tabs-scroll">
          {openTabIds.map((docId) => {
            const doc = db.documents.find((d) => d.id === docId);
            if (!doc) return null;
            const isCur = activeTab === docId;
            return (
              <div
                key={docId}
                className={`tab-btn ${isCur ? 'active' : ''}`}
                onClick={() => setActiveTab(docId)}
              >
                {isMarkdownDocument(doc) ? (
                  <span className="doc-format-badge" style={{ fontSize: 9.5, padding: '0 5px' }}>MD</span>
                ) : (
                  <FileText size={13} color={isCur ? 'var(--primary)' : undefined} style={{ flexShrink: 0 }} />
                )}
                <span className="tab-title">{doc.title}</span>
                <button
                  type="button"
                  className="tab-close"
                  title="Cerrar pestaña (Ctrl+W)"
                  onClick={(e) => {
                    e.stopPropagation();
                    closeTab(docId);
                  }}
                >
                  <X size={13} />
                </button>
              </div>
            );
          })}
        </div>

        {/* Update Available Pill */}
        {updateInfo?.hasUpdate && (
          <button
            type="button"
            className="btn btn-primary"
            style={{ height: 30, padding: '0 10px', fontSize: 12 }}
            title={`Nueva versión v${updateInfo.latestVersion} disponible en GitHub`}
            onClick={() =>
              window.lumenApi.openExternal(updateInfo.downloadUrl || updateInfo.releaseUrl)
            }
          >
            <ArrowDownCircle size={14} /> v{updateInfo.latestVersion}
          </button>
        )}

        {/* Direct Wi-Fi Local Sync & Handoff Button */}
        <button
          type="button"
          className="btn"
          style={{
            height: 32,
            padding: '0 10px',
            fontSize: 12.5,
            borderColor: wifiStatus?.running ? 'rgba(76, 217, 140, 0.45)' : undefined,
          }}
          title={
            wifiStatus?.running
              ? `Wi-Fi Local activo (${wifiStatus.ip}:${wifiStatus.port} • PIN ${wifiStatus.pin})`
              : 'Sincronización directa por Wi-Fi local con Android'
          }
          onClick={() => {
            window.lumenApi.wifiGetStatus().then(setWifiStatus);
            setSyncModalTab('WIFI');
            setShowDriveSync(true);
          }}
        >
          <Wifi size={14} color={wifiStatus?.running ? 'var(--success)' : 'var(--text-muted)'} />
          <span>{wifiStatus?.running ? `Wi-Fi` : 'Wi-Fi Off'}</span>
        </button>

        {/* Direct Google Drive Sync Status Button */}
        <button
          type="button"
          className="btn"
          style={{
            height: 32,
            padding: '0 10px',
            fontSize: 12.5,
            borderColor: syncConfig.mode !== 'NONE' ? 'rgba(76, 217, 140, 0.45)' : undefined,
          }}
          title="Sincronización con Google Drive / Nube / Android"
          onClick={() => {
            setSyncModalTab(syncConfig.mode === 'GOOGLE_DRIVE_API' ? 'GDRIVE_API' : 'FOLDER');
            setShowDriveSync(true);
          }}
        >
          {isSyncing ? (
            <>
              <RefreshCw size={14} color="var(--primary)" /> Sync...
            </>
          ) : syncConfig.mode !== 'NONE' ? (
            <>
              <CheckCircle2 size={14} color="var(--success)" /> Drive ✓
            </>
          ) : (
            <>
              <Cloud size={14} color="var(--primary)" /> Drive
            </>
          )}
        </button>

        {/* Split PDF + Anki quick toggle when reading a PDF */}
        {activeDoc && (
          <button
            type="button"
            className={`btn ${splitAnki ? 'btn-primary' : ''}`}
            style={{ height: 32, padding: '0 10px', fontSize: 12.5 }}
            title="Pantalla dividida: leer PDF a la izquierda y estudiar Anki a la derecha"
            onClick={() => {
              setSplitAnki((v) => {
                if (!v) {
                  setSplitDocId(null);
                  setFocusedSplitArea('ANKI');
                } else {
                  setFocusedSplitArea('PDF');
                }
                return !v;
              });
            }}
          >
            <Columns2 size={14} /> PDF + Anki
          </button>
        )}

        <button
          type="button"
          className="btn"
          style={{ height: 32, padding: '0 10px', fontSize: 12.5 }}
          title="Unir, dividir, rotar PDFs o convertir imágenes a PDF"
          onClick={() => setShowToolbox(true)}
        >
          <Wrench size={14} /> Herramientas
        </button>

        <PomodoroControl onNotify={notify} />

        <button
          type="button"
          className="icon-btn"
          style={{ width: 32, height: 32 }}
          title="Atajos de teclado (F1)"
          onClick={() => setShowShortcuts(true)}
        >
          <Keyboard size={16} />
        </button>
      </header>

      {/* Main Workspace */}
      {activeTab === 'ANKI' ? (
        <AnkiHubView
          shortcutsEnabled={!showDriveSync && !showToolbox && !showShortcuts}
          externalImportPaths={pendingAnkiImports}
          onExternalImportsConsumed={() => setPendingAnkiImports([])}
          onNotify={notify}
          onDueCountChanged={setAnkiDueBadge}
        />
      ) : activeTab === 'LIBRARY' || !activeDoc ? (
        <LibraryView
          db={db}
          onOpenDocument={openDocumentTab}
          onImportPdfs={async (colId) => {
            const picked = await window.lumenApi.pickPdfs();
            await importFilesIntoLibrary(picked, colId, picked.length === 1);
            scheduleAutoSync();
          }}
          onImportFolder={async (colId) => {
            const picked = await window.lumenApi.pickFolder();
            await importFilesIntoLibrary(picked, colId, false);
            scheduleAutoSync();
          }}
          onCreateSampleGuide={() => createWelcomeGuide(true)}
          onToggleFavorite={(docId) =>
            updateDbAndSync((prev) => ({
              ...prev,
              documents: prev.documents.map((d) => (d.id === docId ? { ...d, isFavorite: !d.isFavorite } : d)),
            }))
          }
          onRenameDocument={(docId, title) =>
            updateDbAndSync((prev) => ({
              ...prev,
              documents: prev.documents.map((d) => (d.id === docId ? { ...d, title } : d)),
            }))
          }
          onAssignCollection={(docId, collectionId) =>
            updateDbAndSync((prev) => ({
              ...prev,
              documents: prev.documents.map((d) => (d.id === docId ? { ...d, collectionId } : d)),
            }))
          }
          onDeleteDocument={async (doc) => {
            closeTab(doc.id);
            await window.lumenApi.deleteManagedAssets(doc.id, doc.filePath);
            updateDbAndSync((prev) => {
              const now = Date.now();
              const nextDel = { ...(prev.deletedIds || {}), [doc.id]: now };
              for (const s of prev.strokes) if (s.documentId === doc.id) nextDel[s.id] = now;
              for (const n of prev.notes) if (n.documentId === doc.id) nextDel[n.id] = now;
              for (const b of prev.bookmarks) if (b.documentId === doc.id) nextDel[b.id] = now;
              return {
                ...prev,
                documents: prev.documents.filter((d) => d.id !== doc.id),
                strokes: prev.strokes.filter((s) => s.documentId !== doc.id),
                notes: prev.notes.filter((n) => n.documentId !== doc.id),
                bookmarks: prev.bookmarks.filter((b) => b.documentId !== doc.id),
                deletedIds: nextDel,
              };
            });
            notify(`Quitado de la biblioteca: ${doc.title}`);
          }}
          onCreateCollection={(name, colorArgb) =>
            updateDbAndSync((prev) => ({
              ...prev,
              collections: [
                ...prev.collections,
                { id: crypto.randomUUID(), name, colorArgb, createdAt: Date.now() },
              ],
            }))
          }
          onDeleteCollection={(collectionId) =>
            updateDbAndSync((prev) => ({
              ...prev,
              collections: prev.collections.filter((c) => c.id !== collectionId),
              documents: prev.documents.map((d) =>
                d.collectionId === collectionId ? { ...d, collectionId: null } : d,
              ),
              deletedIds: { ...(prev.deletedIds || {}), [collectionId]: Date.now() },
            }))
          }
          onToggleAppTheme={() => updatePreferences({ appDarkMode: !db.preferences.appDarkMode })}
          onExportBackup={handleExportBackup}
          onImportBackup={handleImportBackup}
          onOpenToolbox={() => setShowToolbox(true)}
        />
      ) : (
        <div className="reader-panes">
          <div
            style={{ display: 'flex', flex: 1, minWidth: 0, height: '100%' }}
            onPointerDownCapture={() => {
              if (splitAnki && focusedSplitArea !== 'PDF') setFocusedSplitArea('PDF');
            }}
          >
            {isMarkdownDocument(activeDoc) ? (
              <MarkdownReaderPane
                key={`md-primary-${activeDoc.id}`}
                documentRecord={activeDoc}
                isPrimaryPane={true}
                isSplitActive={splitDoc !== null || splitAnki}
                shortcutsEnabled={
                  !showDriveSync &&
                  !showToolbox &&
                  !showShortcuts &&
                  (!splitAnki || focusedSplitArea === 'PDF')
                }
                preferences={db.preferences}
                handoffTargetPage={handoffPageMap[activeDoc.id] ?? null}
                notes={db.notes.filter((n) => n.documentId === activeDoc.id)}
                bookmarks={db.bookmarks.filter((b) => b.documentId === activeDoc.id)}
                onUpdatePreferences={updatePreferences}
                onApplyProfile={applyComfortProfile}
                onUpdateProgress={(docId, currentPage, pageCount) =>
                  updateDbAndSync((prev) => ({
                    ...prev,
                    documents: prev.documents.map((d) =>
                      d.id === docId
                        ? { ...d, currentPage, pageCount: pageCount || d.pageCount, lastOpenedAt: Date.now() }
                        : d,
                    ),
                  }))
                }
                onSaveNote={(note: StickyNote) =>
                  updateDbAndSync((prev) => ({
                    ...prev,
                    notes: [...prev.notes.filter((n) => n.id !== note.id), note],
                  }))
                }
                onDeleteNote={(noteId: string) =>
                  updateDbAndSync((prev) => ({
                    ...prev,
                    notes: prev.notes.filter((n) => n.id !== noteId),
                    deletedIds: { ...(prev.deletedIds || {}), [noteId]: Date.now() },
                  }))
                }
                onToggleBookmark={(docId, pageIndex, customLabel) =>
                  updateDbAndSync((prev) => {
                    const existingBm = prev.bookmarks.find(
                      (b) => b.documentId === docId && b.pageIndex === pageIndex,
                    );
                    if (existingBm) {
                      notify(`Marcador quitado (${existingBm.label})`);
                      return {
                        ...prev,
                        bookmarks: prev.bookmarks.filter((b) => b.id !== existingBm.id),
                        deletedIds: { ...(prev.deletedIds || {}), [existingBm.id]: Date.now() },
                      };
                    }
                    const label = customLabel || `Sección ${pageIndex + 1}`;
                    notify(`Marcador guardado: ${label}`);
                    return {
                      ...prev,
                      bookmarks: [
                        ...prev.bookmarks,
                        {
                          id: crypto.randomUUID(),
                          documentId: docId,
                          pageIndex,
                          label,
                          createdAt: Date.now(),
                        },
                      ],
                    };
                  })
                }
                onDeleteBookmark={(docId, pageIndex) =>
                  updateDbAndSync((prev) => {
                    const target = prev.bookmarks.find(
                      (b) => b.documentId === docId && b.pageIndex === pageIndex,
                    );
                    return {
                      ...prev,
                      bookmarks: prev.bookmarks.filter(
                        (b) => !(b.documentId === docId && b.pageIndex === pageIndex),
                      ),
                      deletedIds: target
                        ? { ...(prev.deletedIds || {}), [target.id]: Date.now() }
                        : prev.deletedIds,
                    };
                  })
                }
                onConvertAndOpenPdf={convertMarkdownAndOpenPdf}
                onAnkiCardsCreated={refreshAnkiDueBadge}
                onToggleSplitView={() => {
                  if (splitDocId) {
                    setSplitDocId(null);
                  } else {
                    setSplitAnki(false);
                    const other = openTabIds.find((id) => id !== activeDoc.id) || activeDoc.id;
                    setSplitDocId(other);
                  }
                }}
                onNotify={notify}
              />
            ) : (
            <ReaderPane
              key={`primary-${activeDoc.id}`}
              documentRecord={activeDoc}
              isPrimaryPane={true}
              isSplitActive={splitDoc !== null || splitAnki}
              shortcutsEnabled={
                !showDriveSync &&
                !showToolbox &&
                !showShortcuts &&
                (!splitAnki || focusedSplitArea === 'PDF')
              }
              preferences={db.preferences}
              savedSignature={db.savedSignature || null}
              handoffTargetPage={handoffPageMap[activeDoc.id] ?? null}
              strokes={db.strokes.filter((s) => s.documentId === activeDoc.id)}
              notes={db.notes.filter((n) => n.documentId === activeDoc.id)}
              bookmarks={db.bookmarks.filter((b) => b.documentId === activeDoc.id)}
              onUpdatePreferences={updatePreferences}
              onSaveSignature={(sig: SavedSignature | null) =>
                updateDb((prev) => ({ ...prev, savedSignature: sig }))
              }
              onApplyProfile={applyComfortProfile}
              onUpdateProgress={(docId, currentPage, pageCount) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  documents: prev.documents.map((d) =>
                    d.id === docId
                      ? { ...d, currentPage, pageCount: pageCount || d.pageCount, lastOpenedAt: Date.now() }
                      : d,
                  ),
                }))
              }
              onAddStroke={(stroke: AnnotationStroke) =>
                updateDbAndSync((prev) => ({ ...prev, strokes: [...prev.strokes, stroke] }))
              }
              onRemoveStroke={(strokeId: string) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  strokes: prev.strokes.filter((s) => s.id !== strokeId),
                  deletedIds: { ...(prev.deletedIds || {}), [strokeId]: Date.now() },
                }))
              }
              onClearPageStrokes={(docId: string, pageIndex: number) =>
                updateDbAndSync((prev) => {
                  const now = Date.now();
                  const nextDel = { ...(prev.deletedIds || {}) };
                  for (const s of prev.strokes) {
                    if (s.documentId === docId && s.pageIndex === pageIndex) nextDel[s.id] = now;
                  }
                  return {
                    ...prev,
                    strokes: prev.strokes.filter((s) => !(s.documentId === docId && s.pageIndex === pageIndex)),
                    deletedIds: nextDel,
                  };
                })
              }
              onRestoreStrokes={(restored: AnnotationStroke[]) =>
                updateDbAndSync((prev) => {
                  const nextDel = { ...(prev.deletedIds || {}) };
                  for (const r of restored) delete nextDel[r.id];
                  return { ...prev, strokes: [...prev.strokes, ...restored], deletedIds: nextDel };
                })
              }
              onSaveNote={(note: StickyNote) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  notes: [...prev.notes.filter((n) => n.id !== note.id), note],
                }))
              }
              onDeleteNote={(noteId: string) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  notes: prev.notes.filter((n) => n.id !== noteId),
                  deletedIds: { ...(prev.deletedIds || {}), [noteId]: Date.now() },
                }))
              }
              onToggleBookmark={(docId, pageIndex) =>
                updateDbAndSync((prev) => {
                  const existingBm = prev.bookmarks.find(
                    (b) => b.documentId === docId && b.pageIndex === pageIndex,
                  );
                  if (existingBm) {
                    notify(`Marcador quitado de página ${pageIndex + 1}`);
                    return {
                      ...prev,
                      bookmarks: prev.bookmarks.filter((b) => b.id !== existingBm.id),
                      deletedIds: { ...(prev.deletedIds || {}), [existingBm.id]: Date.now() },
                    };
                  }
                  notify(`Página ${pageIndex + 1} guardada en marcadores`);
                  return {
                    ...prev,
                    bookmarks: [
                      ...prev.bookmarks,
                      {
                        id: crypto.randomUUID(),
                        documentId: docId,
                        pageIndex,
                        label: `Página ${pageIndex + 1}`,
                        createdAt: Date.now(),
                      },
                    ],
                  };
                })
              }
              onRenameBookmark={(docId, pageIndex, label) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  bookmarks: prev.bookmarks.map((b) =>
                    b.documentId === docId && b.pageIndex === pageIndex ? { ...b, label } : b,
                  ),
                }))
              }
              onDeleteBookmark={(docId, pageIndex) =>
                updateDbAndSync((prev) => {
                  const target = prev.bookmarks.find(
                    (b) => b.documentId === docId && b.pageIndex === pageIndex,
                  );
                  return {
                    ...prev,
                    bookmarks: prev.bookmarks.filter(
                      (b) => !(b.documentId === docId && b.pageIndex === pageIndex),
                    ),
                    deletedIds: target
                      ? { ...(prev.deletedIds || {}), [target.id]: Date.now() }
                      : prev.deletedIds,
                  };
                })
              }
              onToggleSplitView={() => {
                if (splitDocId) {
                  setSplitDocId(null);
                } else {
                  setSplitAnki(false);
                  const other = openTabIds.find((id) => id !== activeDoc.id) || activeDoc.id;
                  setSplitDocId(other);
                }
              }}
              onNotify={notify}
            />
            )}
          </div>

          {splitDoc && isMarkdownDocument(splitDoc) && (
            <MarkdownReaderPane
              key={`md-split-${splitDoc.id}`}
              documentRecord={splitDoc}
              isPrimaryPane={false}
              isSplitActive={true}
              shortcutsEnabled={false}
              preferences={db.preferences}
              handoffTargetPage={handoffPageMap[splitDoc.id] ?? null}
              notes={db.notes.filter((n) => n.documentId === splitDoc.id)}
              bookmarks={db.bookmarks.filter((b) => b.documentId === splitDoc.id)}
              onUpdatePreferences={updatePreferences}
              onApplyProfile={applyComfortProfile}
              onUpdateProgress={(docId, currentPage, pageCount) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  documents: prev.documents.map((d) =>
                    d.id === docId
                      ? { ...d, currentPage, pageCount: pageCount || d.pageCount, lastOpenedAt: Date.now() }
                      : d,
                  ),
                }))
              }
              onSaveNote={(note) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  notes: [...prev.notes.filter((n) => n.id !== note.id), note],
                }))
              }
              onDeleteNote={(noteId) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  notes: prev.notes.filter((n) => n.id !== noteId),
                  deletedIds: { ...(prev.deletedIds || {}), [noteId]: Date.now() },
                }))
              }
              onToggleBookmark={(docId, pageIndex, customLabel) =>
                updateDbAndSync((prev) => {
                  const existingBm = prev.bookmarks.find(
                    (b) => b.documentId === docId && b.pageIndex === pageIndex,
                  );
                  return {
                    ...prev,
                    bookmarks: existingBm
                      ? prev.bookmarks.filter((b) => b.id !== existingBm.id)
                      : [
                          ...prev.bookmarks,
                          {
                            id: crypto.randomUUID(),
                            documentId: docId,
                            pageIndex,
                            label: customLabel || `Sección ${pageIndex + 1}`,
                            createdAt: Date.now(),
                          },
                        ],
                    deletedIds: existingBm
                      ? { ...(prev.deletedIds || {}), [existingBm.id]: Date.now() }
                      : prev.deletedIds,
                  };
                })
              }
              onDeleteBookmark={(docId, pageIndex) =>
                updateDbAndSync((prev) => {
                  const target = prev.bookmarks.find(
                    (b) => b.documentId === docId && b.pageIndex === pageIndex,
                  );
                  return {
                    ...prev,
                    bookmarks: prev.bookmarks.filter(
                      (b) => !(b.documentId === docId && b.pageIndex === pageIndex),
                    ),
                    deletedIds: target
                      ? { ...(prev.deletedIds || {}), [target.id]: Date.now() }
                      : prev.deletedIds,
                  };
                })
              }
              onConvertAndOpenPdf={convertMarkdownAndOpenPdf}
              onAnkiCardsCreated={refreshAnkiDueBadge}
              onCloseSplitPane={() => setSplitDocId(null)}
              onNotify={notify}
            />
          )}

          {splitDoc && !isMarkdownDocument(splitDoc) && (
            <ReaderPane
              key={`split-${splitDoc.id}`}
              documentRecord={splitDoc}
              isPrimaryPane={false}
              isSplitActive={true}
              shortcutsEnabled={false}
              preferences={db.preferences}
              savedSignature={db.savedSignature || null}
              handoffTargetPage={handoffPageMap[splitDoc.id] ?? null}
              strokes={db.strokes.filter((s) => s.documentId === splitDoc.id)}
              notes={db.notes.filter((n) => n.documentId === splitDoc.id)}
              bookmarks={db.bookmarks.filter((b) => b.documentId === splitDoc.id)}
              onUpdatePreferences={updatePreferences}
              onSaveSignature={(sig: SavedSignature | null) =>
                updateDb((prev) => ({ ...prev, savedSignature: sig }))
              }
              onApplyProfile={applyComfortProfile}
              onUpdateProgress={(docId, currentPage, pageCount) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  documents: prev.documents.map((d) =>
                    d.id === docId
                      ? { ...d, currentPage, pageCount: pageCount || d.pageCount, lastOpenedAt: Date.now() }
                      : d,
                  ),
                }))
              }
              onAddStroke={(stroke) => updateDbAndSync((prev) => ({ ...prev, strokes: [...prev.strokes, stroke] }))}
              onRemoveStroke={(strokeId) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  strokes: prev.strokes.filter((s) => s.id !== strokeId),
                  deletedIds: { ...(prev.deletedIds || {}), [strokeId]: Date.now() },
                }))
              }
              onClearPageStrokes={(docId, pageIndex) =>
                updateDbAndSync((prev) => {
                  const now = Date.now();
                  const nextDel = { ...(prev.deletedIds || {}) };
                  for (const s of prev.strokes) {
                    if (s.documentId === docId && s.pageIndex === pageIndex) nextDel[s.id] = now;
                  }
                  return {
                    ...prev,
                    strokes: prev.strokes.filter((s) => !(s.documentId === docId && s.pageIndex === pageIndex)),
                    deletedIds: nextDel,
                  };
                })
              }
              onRestoreStrokes={(restored) =>
                updateDbAndSync((prev) => {
                  const nextDel = { ...(prev.deletedIds || {}) };
                  for (const r of restored) delete nextDel[r.id];
                  return { ...prev, strokes: [...prev.strokes, ...restored], deletedIds: nextDel };
                })
              }
              onSaveNote={(note) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  notes: [...prev.notes.filter((n) => n.id !== note.id), note],
                }))
              }
              onDeleteNote={(noteId) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  notes: prev.notes.filter((n) => n.id !== noteId),
                  deletedIds: { ...(prev.deletedIds || {}), [noteId]: Date.now() },
                }))
              }
              onToggleBookmark={(docId, pageIndex) =>
                updateDbAndSync((prev) => {
                  const existingBm = prev.bookmarks.find(
                    (b) => b.documentId === docId && b.pageIndex === pageIndex,
                  );
                  return {
                    ...prev,
                    bookmarks: existingBm
                      ? prev.bookmarks.filter((b) => b.id !== existingBm.id)
                      : [
                          ...prev.bookmarks,
                          {
                            id: crypto.randomUUID(),
                            documentId: docId,
                            pageIndex,
                            label: `Página ${pageIndex + 1}`,
                            createdAt: Date.now(),
                          },
                        ],
                    deletedIds: existingBm
                      ? { ...(prev.deletedIds || {}), [existingBm.id]: Date.now() }
                      : prev.deletedIds,
                  };
                })
              }
              onRenameBookmark={(docId, pageIndex, label) =>
                updateDbAndSync((prev) => ({
                  ...prev,
                  bookmarks: prev.bookmarks.map((b) =>
                    b.documentId === docId && b.pageIndex === pageIndex ? { ...b, label } : b,
                  ),
                }))
              }
              onDeleteBookmark={(docId, pageIndex) =>
                updateDbAndSync((prev) => {
                  const target = prev.bookmarks.find(
                    (b) => b.documentId === docId && b.pageIndex === pageIndex,
                  );
                  return {
                    ...prev,
                    bookmarks: prev.bookmarks.filter(
                      (b) => !(b.documentId === docId && b.pageIndex === pageIndex),
                    ),
                    deletedIds: target
                      ? { ...(prev.deletedIds || {}), [target.id]: Date.now() }
                      : prev.deletedIds,
                  };
                })
              }
              onCloseSplitPane={() => setSplitDocId(null)}
              onNotify={notify}
            />
          )}

          {splitAnki && (
            <div
              className="anki-split-pane"
              onPointerDownCapture={() => {
                if (focusedSplitArea !== 'ANKI') setFocusedSplitArea('ANKI');
              }}
            >
              <AnkiHubView
                compact={true}
                shortcutsEnabled={
                  !showDriveSync && !showToolbox && !showShortcuts && focusedSplitArea === 'ANKI'
                }
                externalImportPaths={pendingAnkiImports}
                onExternalImportsConsumed={() => setPendingAnkiImports([])}
                onNotify={notify}
                onDueCountChanged={setAnkiDueBadge}
              />
            </div>
          )}
        </div>
      )}

      {/* Wi-Fi LAN, Google Drive, Watched Folders & Updates Sync Hub Modal */}
      {showDriveSync && (
        <DriveSyncModal
          initialTab={syncModalTab}
          syncConfig={syncConfig}
          isSyncing={isSyncing}
          wifiSyncEnabled={db.wifiSyncEnabled !== false}
          wifiStatus={wifiStatus}
          watchedFolders={db.watchedFolders || []}
          updateInfo={updateInfo}
          onToggleWifiSync={async (enabled) => {
            updateDb((prev) => ({ ...prev, wifiSyncEnabled: enabled }));
            const status = await window.lumenApi.wifiToggle(enabled);
            setWifiStatus(status);
            notify(enabled ? `Wi-Fi Sync activado (${status.ip}:${status.port})` : 'Wi-Fi Sync desactivado');
          }}
          onRegenerateWifiPin={async () => {
            const status = await window.lumenApi.wifiRegeneratePin();
            setWifiStatus(status);
            notify(`Nuevo PIN Wi-Fi generado: ${status.pin}`);
          }}
          onAddWatchedFolder={async () => {
            const folder = await window.lumenApi.pickWatchedFolder();
            if (!folder) return;
            const current = dbRef.current.watchedFolders || [];
            if (current.includes(folder)) return;
            const next = [...current, folder];
            updateDb((prev) => ({ ...prev, watchedFolders: next }));
            await window.lumenApi.setWatchedFolders(next);
            const found = await window.lumenApi.scanWatchedFolders([folder]);
            const added = await importFilesIntoLibrary(found, null, false, true);
            notify(
              added > 0
                ? `Carpeta vigilada agregada (+${added} PDFs importados)`
                : 'Carpeta vigilada agregada correctamente',
            );
          }}
          onRemoveWatchedFolder={(folder) => {
            const next = (dbRef.current.watchedFolders || []).filter((f) => f !== folder);
            updateDb((prev) => ({ ...prev, watchedFolders: next }));
            window.lumenApi.setWatchedFolders(next);
            notify('Carpeta quitada de vigilancia');
          }}
          onScanWatchedFoldersNow={async () => {
            const folders = dbRef.current.watchedFolders || [];
            const found = await window.lumenApi.scanWatchedFolders(folders);
            const added = await importFilesIntoLibrary(found, null, false, true);
            notify(added > 0 ? `Se importaron ${added} PDFs nuevos` : 'No hay PDFs nuevos en las carpetas vigiladas');
          }}
          onCheckUpdatesNow={async () => {
            const info = await window.lumenApi.checkForUpdates();
            setUpdateInfo(info);
            if (!info.ok) notify(`No se pudo comprobar actualizaciones: ${info.error || 'sin conexión'}`);
            else if (info.hasUpdate) notify(`¡Hay una nueva versión disponible: v${info.latestVersion}!`);
            else notify(`Ya tenés la última versión (v${info.currentVersion})`);
          }}
          onUpdateSyncConfig={updateSyncConfig}
          onRunSyncNow={(override) => runCloudSync(override, false)}
          onExportBackup={handleExportBackup}
          onImportBackup={handleImportBackup}
          onNotify={notify}
          onClose={() => setShowDriveSync(false)}
        />
      )}

      {/* PDF Toolbox Modal */}
      {showToolbox && (
        <PdfToolboxModal
          libraryDocs={db.documents}
          onClose={() => setShowToolbox(false)}
          onImportCreatedPdf={async (filePath, title, fileSizeBytes) => {
            await importFilesIntoLibrary([{ filePath, title, fileSizeBytes }], null, true);
            scheduleAutoSync();
          }}
          onNotify={notify}
        />
      )}

      {/* Keyboard Shortcuts Modal */}
      {showShortcuts && (
        <div className="modal-backdrop" onClick={() => setShowShortcuts(false)}>
          <div className="modal-card" style={{ maxWidth: 520 }} onClick={(e) => e.stopPropagation()}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
              <h3 style={{ margin: 0 }}>Atajos de teclado de LumenPDF PC</h3>
              <button type="button" className="icon-btn" onClick={() => setShowShortcuts(false)}>
                <X size={17} />
              </button>
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '8px 18px', fontSize: 13 }}>
              {[
                ['Ctrl + O', 'Importar PDFs'],
                ['Ctrl + F', 'Buscar texto con resaltado'],
                ['Ctrl + P', 'Imprimir PDF (con marcas)'],
                ['Ctrl + Tab / 1..9', 'Cambiar entre pestañas'],
                ['Ctrl + W', 'Cerrar pestaña actual'],
                ['Ctrl + Rueda', 'Zoom fluido'],
                ['Ctrl + + / - / 0', 'Acercar / Alejar / 100%'],
                ['W / Shift + R', 'Ajustar al ancho / Rotar 90°'],
                ['Ctrl + Z / Y', 'Deshacer / Rehacer marca'],
                ['1 al 7', 'Cambiar color al instante'],
                ['V', 'Seleccionar y copiar texto'],
                ['H / S', 'Resaltador libre / Línea recta'],
                ['U / R', 'Subrayar / Recuadro'],
                ['P / E / N', 'Lápiz / Borrador / Nota'],
                ['T / G', 'Cuadro de texto / Firma guardada'],
                ['B / F11', 'Marcador / Pantalla completa'],
              ].map(([keys, desc]) => (
                <div key={keys} style={{ display: 'flex', justifyContent: 'space-between', gap: 8, padding: '4px 0', borderBottom: '1px solid var(--border)' }}>
                  <code style={{ color: 'var(--primary)', fontWeight: 700 }}>{keys}</code>
                  <span style={{ color: 'var(--text-muted)', textAlign: 'right' }}>{desc}</span>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}

      {/* Drag & Drop Visual Overlay */}
      {isDraggingFiles && (
        <div className="drop-overlay">
          <Upload size={52} color="var(--primary)" />
          <div style={{ fontSize: 20, fontWeight: 700 }}>
            Soltá archivos PDF, Markdown (.md) o mazos Anki (.apkg / .colpkg) para importarlos
          </div>
        </div>
      )}

      {/* Eye-Care Non-Interactive Overlays */}
      {db.preferences.warmFilterAlpha > 0.01 && (
        <div
          className="comfort-overlay-layer"
          style={{ background: `rgba(255, 140, 0, ${db.preferences.warmFilterAlpha})` }}
        />
      )}
      {brightnessDimAlpha + db.preferences.extraDimAlpha > 0.01 && (
        <div
          className="comfort-overlay-layer"
          style={{
            background: `rgba(0, 0, 0, ${Math.min(0.84, brightnessDimAlpha + db.preferences.extraDimAlpha)})`,
          }}
        />
      )}

      {toast && <div className="toast-banner">{toast}</div>}
    </div>
  );
};
