import React, { useEffect, useState } from 'react';
import {
  CheckCircle2,
  Cloud,
  CloudDownload,
  CloudOff,
  CloudUpload,
  ExternalLink,
  FolderSync,
  HelpCircle,
  RefreshCw,
  X,
} from 'lucide-react';
import type { SyncConfig } from '../types/lumen';
import type { DetectedCloudFolder, GoogleDriveAuthStatus } from '../types/global';

type SyncTab = 'FOLDER' | 'GDRIVE_API' | 'MANUAL';

interface DriveSyncModalProps {
  syncConfig: SyncConfig;
  isSyncing: boolean;
  onUpdateSyncConfig: (patch: Partial<SyncConfig>) => void;
  onRunSyncNow: (overrideConfig?: Partial<SyncConfig>) => Promise<void>;
  onExportBackup: () => void;
  onImportBackup: () => void;
  onNotify: (msg: string) => void;
  onClose: () => void;
}

export const DriveSyncModal: React.FC<DriveSyncModalProps> = ({
  syncConfig,
  isSyncing,
  onUpdateSyncConfig,
  onRunSyncNow,
  onExportBackup,
  onImportBackup,
  onNotify,
  onClose,
}) => {
  const [tab, setTab] = useState<SyncTab>(
    syncConfig.mode === 'GOOGLE_DRIVE_API' ? 'GDRIVE_API' : 'FOLDER',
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
              <Cloud size={20} color="var(--primary)" /> Sincronización con Google Drive
            </h2>
            <p style={{ margin: '3px 0 0', fontSize: 12.5, color: 'var(--text-muted)' }}>
              Sincronizá tus resaltados, notas, marcadores, PDFs y racha entre PC y Android (celular o tablet).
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
        <div style={{ display: 'flex', gap: 8, marginBottom: 16, flexWrap: 'wrap' }}>
          <button
            type="button"
            className={`chip ${tab === 'FOLDER' ? 'active' : ''}`}
            onClick={() => setTab('FOLDER')}
          >
            <FolderSync size={14} /> Carpeta Drive / OneDrive (Más fácil)
          </button>
          <button
            type="button"
            className={`chip ${tab === 'GDRIVE_API' ? 'active' : ''}`}
            onClick={() => setTab('GDRIVE_API')}
          >
            <Cloud size={14} /> Google Drive Directo (Nube API)
          </button>
          <button
            type="button"
            className={`chip ${tab === 'MANUAL' ? 'active' : ''}`}
            onClick={() => setTab('MANUAL')}
          >
            <CloudUpload size={14} /> Archivo manual (.json)
          </button>
        </div>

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
          </div>
        )}
      </div>
    </div>
  );
};
