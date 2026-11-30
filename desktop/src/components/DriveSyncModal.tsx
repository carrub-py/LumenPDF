import React, { useEffect, useState } from 'react';
import {
  CheckCircle2,
  Cloud,
  CloudDownload,
  CloudOff,
  CloudUpload,
  ExternalLink,
  FolderPlus,
  FolderSync,
  HelpCircle,
  KeyRound,
  RefreshCw,
  Trash2,
  Wifi,
  WifiOff,
  X,
} from 'lucide-react';
import type { SyncConfig } from '../types/lumen';
import type {
  DetectedCloudFolder,
  GoogleDriveAuthStatus,
  UpdateCheckResult,
  WifiServerStatus,
} from '../types/global';

export type SyncHubTab = 'WIFI' | 'FOLDER' | 'GDRIVE_API' | 'WATCHED' | 'MANUAL';

interface DriveSyncModalProps {
  initialTab?: SyncHubTab;
  syncConfig: SyncConfig;
  isSyncing: boolean;
  wifiSyncEnabled: boolean;
  wifiStatus: WifiServerStatus | null;
  watchedFolders: string[];
  updateInfo: UpdateCheckResult | null;
  onToggleWifiSync: (enabled: boolean) => Promise<void>;
  onRegenerateWifiPin: () => Promise<void>;
  onAddWatchedFolder: () => Promise<void>;
  onRemoveWatchedFolder: (folder: string) => void;
  onScanWatchedFoldersNow: () => Promise<void>;
  onCheckUpdatesNow: () => Promise<void>;
  onUpdateSyncConfig: (patch: Partial<SyncConfig>) => void;
  onRunSyncNow: (overrideConfig?: Partial<SyncConfig>) => Promise<void>;
  onExportBackup: () => void;
  onImportBackup: () => void;
  onNotify: (msg: string) => void;
  onClose: () => void;
}

export const DriveSyncModal: React.FC<DriveSyncModalProps> = ({
  initialTab,
  syncConfig,
  isSyncing,
  wifiSyncEnabled,
  wifiStatus,
  watchedFolders,
  updateInfo,
  onToggleWifiSync,
  onRegenerateWifiPin,
  onAddWatchedFolder,
  onRemoveWatchedFolder,
  onScanWatchedFoldersNow,
  onCheckUpdatesNow,
  onUpdateSyncConfig,
  onRunSyncNow,
  onExportBackup,
  onImportBackup,
  onNotify,
  onClose,
}) => {
  const [tab, setTab] = useState<SyncHubTab>(
    initialTab || (syncConfig.mode === 'GOOGLE_DRIVE_API' ? 'GDRIVE_API' : 'WIFI'),
  );
  const [detectedFolders, setDetectedFolders] = useState<DetectedCloudFolder[]>([]);
  const [gdriveStatus, setGdriveStatus] = useState<GoogleDriveAuthStatus>({
    connected: false,
    email: null,
    displayName: null,
    hasSavedClientId: false,
    savedClientId: '',
  });
  const [clientId, setClientId] = useState('');
  const [clientSecret, setClientSecret] = useState('');
  const [connecting, setConnecting] = useState(false);
  const [showSetupGuide, setShowSetupGuide] = useState(false);

  useEffect(() => {
    window.lumenApi.detectCloudFolders().then(setDetectedFolders);
    window.lumenApi.googleDriveStatus().then((st) => {
      setGdriveStatus(st);
      if (st.savedClientId) setClientId(st.savedClientId);
    });
  }, []);

  const handleSelectFolder = async (folderPath: string) => {
    onUpdateSyncConfig({ mode: 'FOLDER', folderPath });
    await window.lumenApi.watchSyncFolder(folderPath);
    await onRunSyncNow({ mode: 'FOLDER', folderPath });
  };

  const handlePickCustomFolder = async () => {
    const picked = await window.lumenApi.pickSyncFolder();
    if (picked) {
      await handleSelectFolder(picked);
    }
  };

  const handleConnectGoogleDrive = async () => {
    if (!clientId.trim()) {
      onNotify('Pegá tu Client ID de Google Cloud para conectar.');
      return;
    }
    setConnecting(true);
    try {
      const status = await window.lumenApi.googleDriveConnect(clientId, clientSecret);
      setGdriveStatus(status);
      onUpdateSyncConfig({
        mode: 'GOOGLE_DRIVE_API',
        googleConnectedEmail: status.email,
      });
      onNotify(`Google Drive conectado (${status.email || 'cuenta vinculada'})`);
      await onRunSyncNow({ mode: 'GOOGLE_DRIVE_API', googleConnectedEmail: status.email });
    } catch (err) {
      onNotify(`No se pudo conectar Google Drive: ${(err as Error).message}`);
    } finally {
      setConnecting(false);
    }
  };

  const handleDisconnectGoogleDrive = async () => {
    const status = await window.lumenApi.googleDriveDisconnect();
    setGdriveStatus(status);
    onUpdateSyncConfig({
      mode: syncConfig.folderPath ? 'FOLDER' : 'NONE',
      googleConnectedEmail: null,
    });
    onNotify('Cuenta de Google Drive desconectada');
  };

  const lastSyncedStr = syncConfig.lastSyncedAt
    ? new Date(syncConfig.lastSyncedAt).toLocaleString('es-AR', {
        day: '2-digit',
        month: '2-digit',
        hour: '2-digit',
        minute: '2-digit',
      })
    : 'Todavía no sincronizado';

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" style={{ maxWidth: 660 }} onClick={(e) => e.stopPropagation()}>
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: 14 }}>
          <div>
            <h2 style={{ margin: 0, fontSize: 19, display: 'flex', alignItems: 'center', gap: 8 }}>
              <Wifi size={20} color="var(--primary)" /> Sincronización Wi-Fi, Drive y Carpetas
            </h2>
            <p style={{ margin: '3px 0 0', fontSize: 12.5, color: 'var(--text-muted)' }}>
              Sincronizá PDFs, marcas, notas y continuá leyendo entre Windows PC y Android por Wi-Fi local o Google Drive.
            </p>
          </div>
          <button type="button" className="icon-btn" onClick={onClose}>
            <X size={18} />
          </button>
        </div>

        {/* Status Bar */}
        <div
          style={{
            padding: '10px 14px',
            borderRadius: 12,
            background: 'var(--surface-2)',
            border: '1px solid var(--border)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 12,
            marginBottom: 16,
          }}
        >
          <div style={{ fontSize: 12.5 }}>
            <div style={{ fontWeight: 600, display: 'flex', alignItems: 'center', gap: 6 }}>
              {syncConfig.mode === 'GOOGLE_DRIVE_API' ? (
                <>
                  <CheckCircle2 size={15} color="var(--success)" /> Google Drive Directo (
                  {gdriveStatus.email || syncConfig.googleConnectedEmail || 'conectado'})
                </>
              ) : syncConfig.mode === 'FOLDER' && syncConfig.folderPath ? (
                <>
                  <CheckCircle2 size={15} color="var(--success)" /> Carpeta automática:{' '}
                  <span style={{ color: 'var(--primary)' }}>{syncConfig.folderPath}</span>
                </>
              ) : (
                <>
                  <CloudOff size={15} color="var(--text-muted)" /> Sincronización automática desactivada
                </>
              )}
            </div>
            <div style={{ color: 'var(--text-muted)', marginTop: 2 }}>
              Última sincronización: {lastSyncedStr}
              {syncConfig.lastSyncSummary ? ` • ${syncConfig.lastSyncSummary}` : ''}
            </div>
          </div>

          {syncConfig.mode !== 'NONE' && (
            <button
              type="button"
              className="btn btn-primary"
              disabled={isSyncing}
              onClick={() => onRunSyncNow()}
            >
              <RefreshCw size={14} /> {isSyncing ? 'Sincronizando...' : 'Sincronizar ya'}
            </button>
          )}
        </div>

        {/* Mode Tabs */}
        <div style={{ display: 'flex', gap: 6, marginBottom: 16, flexWrap: 'wrap' }}>
          <button
            type="button"
            className={`chip ${tab === 'WIFI' ? 'active' : ''}`}
            onClick={() => setTab('WIFI')}
          >
            <Wifi size={14} /> Wi-Fi Local (Directo)
          </button>
          <button
            type="button"
            className={`chip ${tab === 'FOLDER' ? 'active' : ''}`}
            onClick={() => setTab('FOLDER')}
          >
            <FolderSync size={14} /> Carpeta Drive
          </button>
          <button
            type="button"
            className={`chip ${tab === 'GDRIVE_API' ? 'active' : ''}`}
            onClick={() => setTab('GDRIVE_API')}
          >
            <Cloud size={14} /> Drive API
          </button>
          <button
            type="button"
            className={`chip ${tab === 'WATCHED' ? 'active' : ''}`}
            onClick={() => setTab('WATCHED')}
          >
            <FolderPlus size={14} /> Carpetas vigiladas ({watchedFolders.length})
          </button>
          <button
            type="button"
            className={`chip ${tab === 'MANUAL' ? 'active' : ''}`}
            onClick={() => setTab('MANUAL')}
          >
            <CloudUpload size={14} /> .json / Updates
          </button>
        </div>

        {/* TAB 0: Direct Local Wi-Fi LAN Sync & Live Handoff */}
        {tab === 'WIFI' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <div
              style={{
                padding: 14,
                borderRadius: 14,
                background: 'var(--surface-2)',
                border: `1px solid ${wifiStatus?.running ? 'rgba(76, 217, 140, 0.4)' : 'var(--border)'}`,
                display: 'flex',
                flexDirection: 'column',
                gap: 10,
              }}
            >
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 10 }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  {wifiStatus?.running ? (
                    <Wifi size={18} color="var(--success)" />
                  ) : (
                    <WifiOff size={18} color="var(--text-muted)" />
                  )}
                  <div>
                    <div style={{ fontWeight: 700, fontSize: 14 }}>
                      {wifiStatus?.running
                        ? `Servidor Wi-Fi activo (${wifiStatus.deviceName})`
                        : 'Servidor Wi-Fi detenido'}
                    </div>
                    <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                      Transferí PDFs, marcas y continuá leyendo directo por tu red Wi-Fi sin Drive ni internet.
                    </div>
                  </div>
                </div>
                <button
                  type="button"
                  className={`btn ${wifiSyncEnabled ? 'btn-danger' : 'btn-primary'}`}
                  onClick={() => onToggleWifiSync(!wifiSyncEnabled)}
                >
                  {wifiSyncEnabled ? 'Desactivar' : 'Activar Wi-Fi'}
                </button>
              </div>

              {wifiStatus?.running && (
                <>
                  <div
                    style={{
                      display: 'grid',
                      gridTemplateColumns: '1fr 1fr',
                      gap: 10,
                      padding: 12,
                      borderRadius: 12,
                      background: 'var(--bg)',
                      border: '1px solid var(--border)',
                    }}
                  >
                    <div>
                      <div style={{ fontSize: 11, color: 'var(--text-muted)', textTransform: 'uppercase' }}>
                        Dirección local (auto-detectable)
                      </div>
                      <div style={{ fontSize: 16, fontWeight: 700, color: 'var(--primary)', marginTop: 2 }}>
                        {wifiStatus.ip}:{wifiStatus.port}
                      </div>
                      {wifiStatus.allIps.length > 1 && (
                        <div style={{ fontSize: 11, color: 'var(--text-muted)', marginTop: 2 }}>
                          Otras IPs: {wifiStatus.allIps.slice(1).join(', ')}
                        </div>
                      )}
                    </div>
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                      <div>
                        <div style={{ fontSize: 11, color: 'var(--text-muted)', textTransform: 'uppercase' }}>
                          PIN de emparejamiento
                        </div>
                        <div style={{ fontSize: 22, fontWeight: 800, letterSpacing: '4px', marginTop: 1 }}>
                          {wifiStatus.pin}
                        </div>
                      </div>
                      <button
                        type="button"
                        className="icon-btn"
                        title="Generar nuevo PIN de 4 dígitos"
                        onClick={onRegenerateWifiPin}
                      >
                        <KeyRound size={16} />
                      </button>
                    </div>
                  </div>

                  {wifiStatus.activeDocTitle && (
                    <div style={{ fontSize: 12.5, color: 'var(--text)' }}>
                      Listo para continuar en tu tablet/celu:{' '}
                      <strong style={{ color: 'var(--primary)' }}>
                        {wifiStatus.activeDocTitle} (Pág. {wifiStatus.activeDocPage + 1})
                      </strong>
                    </div>
                  )}

                  {wifiStatus.lastPeerEvent && (
                    <div style={{ fontSize: 12, color: 'var(--success)' }}>
                      Última actividad: {wifiStatus.lastPeerEvent}
                    </div>
                  )}
                </>
              )}

              {wifiStatus?.error && (
                <div style={{ fontSize: 12, color: 'var(--danger)' }}>Error: {wifiStatus.error}</div>
              )}
            </div>

            <div style={{ fontSize: 12.5, color: 'var(--text-muted)', lineHeight: 1.55 }}>
              <strong>Cómo usarlo en 2 pasos:</strong>
              <ol style={{ margin: '4px 0 0', paddingLeft: 18 }}>
                <li>Conectá tu PC y tu Android/tablet a la misma red Wi-Fi.</li>
                <li>
                  En <strong>LumenPDF Android</strong>, tocá el ícono <strong>Wi-Fi</strong> en la barra superior:
                  tu PC aparece automáticamente. Ingresá el <strong>PIN</strong> una sola vez y tocá{' '}
                  <strong>Sincronizar por Wi-Fi</strong> o <strong>Continuar desde PC</strong>.
                </li>
              </ol>
            </div>
          </div>
        )}

        {/* TAB: Watched Local Folders */}
        {tab === 'WATCHED' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <p style={{ margin: 0, fontSize: 13, color: 'var(--text-muted)', lineHeight: 1.5 }}>
              Elegí carpetas locales (por ejemplo <strong>Descargas</strong> o <strong>Facultad</strong>). Cada vez
              que guardes un PDF nuevo en esas carpetas, aparecerá automáticamente en tu biblioteca de LumenPDF.
            </p>
            <div style={{ display: 'flex', gap: 8 }}>
              <button type="button" className="btn btn-primary" onClick={onAddWatchedFolder}>
                <FolderPlus size={15} /> Agregar carpeta vigilada
              </button>
              {watchedFolders.length > 0 && (
                <button type="button" className="btn" onClick={onScanWatchedFoldersNow}>
                  <RefreshCw size={14} /> Escanear ahora
                </button>
              )}
            </div>
            {watchedFolders.length === 0 ? (
              <div
                style={{
                  padding: 16,
                  borderRadius: 12,
                  background: 'var(--surface-2)',
                  fontSize: 12.5,
                  color: 'var(--text-muted)',
                  textAlign: 'center',
                }}
              >
                Todavía no hay carpetas vigiladas configuradas.
              </div>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                {watchedFolders.map((folder) => (
                  <div
                    key={folder}
                    style={{
                      padding: '9px 12px',
                      borderRadius: 10,
                      background: 'var(--surface-2)',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      gap: 10,
                      fontSize: 12.5,
                    }}
                  >
                    <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                      {folder}
                    </span>
                    <button
                      type="button"
                      className="icon-btn"
                      style={{ width: 28, height: 28, color: 'var(--danger)' }}
                      title="Dejar de vigilar"
                      onClick={() => onRemoveWatchedFolder(folder)}
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}

        {/* TAB 1: Automatic Cloud Folder Sync */}
        {tab === 'FOLDER' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <p style={{ margin: 0, fontSize: 13, color: 'var(--text-muted)', lineHeight: 1.5 }}>
              Elegí una carpeta dentro de <strong>Google Drive para ordenadores</strong> (ej.{' '}
              <code>G:\Mi unidad\LumenPDF</code>) o de <strong>OneDrive</strong>. Cada vez que marques o agregues un
              PDF, LumenPDF actualiza <code>lumen_sync.json</code> y tus PDFs automáticamente sin configurar APIs.
            </p>

            {detectedFolders.length > 0 && (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                <div style={{ fontSize: 12, fontWeight: 600, color: 'var(--text-muted)' }}>
                  Carpetas en la nube detectadas en tu PC:
                </div>
                {detectedFolders.map((f) => (
                  <button
                    key={f.folderPath}
                    type="button"
                    className="btn"
                    style={{ justifyContent: 'space-between', padding: '10px 14px' }}
                    onClick={() => handleSelectFolder(f.folderPath)}
                  >
                    <span>
                      <strong>{f.provider}:</strong> {f.folderPath}
                    </span>
                    <span style={{ color: 'var(--primary)', fontWeight: 600 }}>Usar esta →</span>
                  </button>
                ))}
              </div>
            )}

            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <button type="button" className="btn btn-primary" onClick={handlePickCustomFolder}>
                <FolderSync size={15} /> Elegir carpeta de Drive / Nube...
              </button>
              <button
                type="button"
                className="btn"
                onClick={() => window.lumenApi.openExternal('https://www.google.com/drive/download/')}
              >
                <ExternalLink size={14} /> Descargar Google Drive para PC
              </button>
              {syncConfig.mode === 'FOLDER' && (
                <button
                  type="button"
                  className="btn btn-danger"
                  onClick={() => {
                    window.lumenApi.watchSyncFolder(null);
                    onUpdateSyncConfig({ mode: 'NONE', folderPath: null });
                    onNotify('Sincronización de carpeta desactivada');
                  }}
                >
                  Desvincular
                </button>
              )}
            </div>

            <div
              style={{
                padding: 12,
                borderRadius: 12,
                background: 'var(--surface-2)',
                display: 'flex',
                flexDirection: 'column',
                gap: 8,
                fontSize: 13,
              }}
            >
              <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', cursor: 'pointer' }}>
                <span>Auto-sincronizar al marcar, agregar notas o cambiar de página</span>
                <input
                  type="checkbox"
                  checked={syncConfig.autoSyncEnabled}
                  onChange={(e) => onUpdateSyncConfig({ autoSyncEnabled: e.target.checked })}
                />
              </label>
              <label style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', cursor: 'pointer' }}>
                <span>Copiar y sincronizar también los archivos PDF (carpeta PDFs/)</span>
                <input
                  type="checkbox"
                  checked={syncConfig.syncPdfsInFolder}
                  onChange={(e) => onUpdateSyncConfig({ syncPdfsInFolder: e.target.checked })}
                />
              </label>
            </div>
          </div>
        )}

        {/* TAB 2: Direct Google Drive Cloud API (OAuth 2.0 + PKCE) */}
        {tab === 'GDRIVE_API' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            {gdriveStatus.connected ? (
              <>
                <div
                  style={{
                    padding: 14,
                    borderRadius: 14,
                    background: 'var(--surface-2)',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                  }}
                >
                  <div>
                    <div style={{ fontSize: 14, fontWeight: 700, color: 'var(--success)' }}>
                      Conectado a Google Drive
                    </div>
                    <div style={{ fontSize: 13, color: 'var(--text)' }}>
                      {gdriveStatus.displayName ? `${gdriveStatus.displayName} • ` : ''}
                      {gdriveStatus.email || 'Cuenta vinculada'}
                    </div>
                    <div style={{ fontSize: 12, color: 'var(--text-muted)', marginTop: 2 }}>
                      Carpeta en tu Drive: <code>{syncConfig.googleDriveFolderName}</code>
                    </div>
                  </div>
                  <button type="button" className="btn btn-danger" onClick={handleDisconnectGoogleDrive}>
                    Desconectar
                  </button>
                </div>

                <label
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    padding: '10px 12px',
                    borderRadius: 12,
                    background: 'var(--surface-2)',
                    fontSize: 13,
                    cursor: 'pointer',
                  }}
                >
                  <span>Subir y descargar también archivos PDF en Drive (LumenPDF Sync/PDFs)</span>
                  <input
                    type="checkbox"
                    checked={syncConfig.syncPdfsInFolder}
                    onChange={(e) => onUpdateSyncConfig({ syncPdfsInFolder: e.target.checked })}
                  />
                </label>

                <label
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    padding: '10px 12px',
                    borderRadius: 12,
                    background: 'var(--surface-2)',
                    fontSize: 13,
                    cursor: 'pointer',
                  }}
                >
                  <span>Auto-sincronizar en segundo plano con Drive</span>
                  <input
                    type="checkbox"
                    checked={syncConfig.autoSyncEnabled}
                    onChange={(e) => onUpdateSyncConfig({ autoSyncEnabled: e.target.checked })}
                  />
                </label>

                <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
                  <button
                    type="button"
                    className="btn btn-primary"
                    disabled={isSyncing}
                    onClick={() => onRunSyncNow({ mode: 'GOOGLE_DRIVE_API' })}
                  >
                    <RefreshCw size={15} /> {isSyncing ? 'Sincronizando...' : 'Sincronizar con Drive ahora'}
                  </button>
                </div>
              </>
            ) : (
              <>
                <p style={{ margin: 0, fontSize: 13, color: 'var(--text-muted)', lineHeight: 1.5 }}>
                  Conectá tu cuenta de Google Drive directamente sin instalar Google Drive para PC. Solo accede a la
                  carpeta <strong>{syncConfig.googleDriveFolderName}</strong> creada por LumenPDF (permiso{' '}
                  <code>drive.file</code>) y guarda tus credenciales cifradas con Windows DPAPI.
                </p>

                <div>
                  <label style={{ display: 'block', fontSize: 12, color: 'var(--text-muted)', marginBottom: 4 }}>
                    Nombre de carpeta en tu Google Drive
                  </label>
                  <input
                    className="input"
                    value={syncConfig.googleDriveFolderName}
                    onChange={(e) => onUpdateSyncConfig({ googleDriveFolderName: e.target.value })}
                    placeholder="LumenPDF Sync"
                  />
                </div>

                <div>
                  <label style={{ display: 'block', fontSize: 12, color: 'var(--text-muted)', marginBottom: 4 }}>
                    Google OAuth Client ID (Tipo: Aplicación de escritorio)
                  </label>
                  <input
                    className="input"
                    value={clientId}
                    onChange={(e) => setClientId(e.target.value)}
                    placeholder="1234567890-xxxx.apps.googleusercontent.com"
                  />
                </div>

                <div>
                  <label style={{ display: 'block', fontSize: 12, color: 'var(--text-muted)', marginBottom: 4 }}>
                    Client Secret (si tu credencial de Google Cloud incluye uno)
                  </label>
                  <input
                    className="input"
                    type="password"
                    value={clientSecret}
                    onChange={(e) => setClientSecret(e.target.value)}
                    placeholder="GOCSPX-..."
                  />
                </div>

                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                  <button
                    type="button"
                    className="btn btn-ghost"
                    style={{ fontSize: 12.5, color: 'var(--primary)' }}
                    onClick={() => setShowSetupGuide((v) => !v)}
                  >
                    <HelpCircle size={15} /> {showSetupGuide ? 'Ocultar guía' : '¿Cómo obtener mi Client ID gratis en 2 min?'}
                  </button>
                  <button
                    type="button"
                    className="btn btn-primary"
                    disabled={connecting || !clientId.trim()}
                    onClick={handleConnectGoogleDrive}
                  >
                    <Cloud size={15} /> {connecting ? 'Esperando navegador...' : 'Conectar con Google Drive'}
                  </button>
                </div>

                {showSetupGuide && (
                  <div
                    style={{
                      padding: 12,
                      borderRadius: 12,
                      background: 'var(--surface-2)',
                      fontSize: 12.2,
                      lineHeight: 1.55,
                      color: 'var(--text-muted)',
                    }}
                  >
                    <strong style={{ color: 'var(--text)' }}>Pasos rápidos (una sola vez, gratis):</strong>
                    <ol style={{ margin: '6px 0 8px', paddingLeft: 18 }}>
                      <li>
                        Entrá a Google Cloud Console y creá un proyecto personal (ej. <em>LumenPDF</em>).
                      </li>
                      <li>
                        En <strong>APIs y servicios → Biblioteca</strong>, buscá y habilitá{' '}
                        <strong>Google Drive API</strong>.
                      </li>
                      <li>
                        En <strong>Pantalla de consentimiento OAuth</strong>, elegí <em>Externo</em> y agregá tu
                        propio correo Gmail en <strong>Usuarios de prueba</strong>.
                      </li>
                      <li>
                        En <strong>Credenciales → Crear credenciales → ID de cliente de OAuth</strong>, elegí{' '}
                        <strong>App de escritorio (Desktop app)</strong> y pegá el Client ID y Client Secret arriba.
                      </li>
                    </ol>
                    <button
                      type="button"
                      className="btn"
                      style={{ fontSize: 12 }}
                      onClick={() =>
                        window.lumenApi.openExternal('https://console.cloud.google.com/apis/credentials')
                      }
                    >
                      <ExternalLink size={13} /> Abrir Google Cloud Console
                    </button>
                  </div>
                )}
              </>
            )}
          </div>
        )}

        {/* TAB 3: Manual Backup JSON */}
        {tab === 'MANUAL' && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <p style={{ margin: 0, fontSize: 13, color: 'var(--text-muted)', lineHeight: 1.5 }}>
              Compatible al 100% con <strong>LumenPDF en Android (celular o tablet)</strong>. Podés guardar el archivo{' '}
              <code>.json</code> en tu Drive manualmente e importarlo desde el otro dispositivo en 1 toque.
            </p>
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => {
                  onClose();
                  onExportBackup();
                }}
              >
                <CloudUpload size={16} /> Exportar respaldo (.json)
              </button>
              <button
                type="button"
                className="btn"
                onClick={() => {
                  onClose();
                  onImportBackup();
                }}
              >
                <CloudDownload size={16} /> Importar respaldo (.json)
              </button>
            </div>

            <div
              style={{
                marginTop: 4,
                padding: 12,
                borderRadius: 12,
                background: 'var(--surface-2)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: 10,
              }}
            >
              <div style={{ fontSize: 12.5 }}>
                <div style={{ fontWeight: 600 }}>Actualizaciones de LumenPDF</div>
                <div style={{ color: 'var(--text-muted)' }}>
                  {updateInfo?.hasUpdate
                    ? `¡Nueva versión v${updateInfo.latestVersion} disponible!`
                    : `Versión actual: v${updateInfo?.currentVersion || '2.4.0'}`}
                </div>
              </div>
              <div style={{ display: 'flex', gap: 8 }}>
                {updateInfo?.hasUpdate && (
                  <button
                    type="button"
                    className="btn btn-primary"
                    onClick={() =>
                      window.lumenApi.openExternal(updateInfo.downloadUrl || updateInfo.releaseUrl)
                    }
                  >
                    <ExternalLink size={14} /> Descargar v{updateInfo.latestVersion}
                  </button>
                )}
                <button type="button" className="btn" onClick={onCheckUpdatesNow}>
                  <RefreshCw size={14} /> Buscar updates
                </button>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
};
