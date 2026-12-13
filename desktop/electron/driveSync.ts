import { app, BrowserWindow, dialog, safeStorage, shell } from 'electron';
import * as crypto from 'node:crypto';
import * as fs from 'node:fs';
import * as http from 'node:http';
import * as os from 'node:os';
import * as path from 'node:path';
import { Readable } from 'node:stream';
import { pipeline } from 'node:stream/promises';

export interface DetectedCloudFolder {
  provider: 'Google Drive' | 'OneDrive';
  label: string;
  folderPath: string;
}

export interface SyncedFileInfo {
  filePath: string;
  title: string;
  fileSizeBytes: number;
}

export interface GoogleDriveAuthStatus {
  connected: boolean;
  email: string | null;
  displayName: string | null;
  hasSavedClientId: boolean;
  savedClientId: string;
}

interface StoredGoogleAuth {
  clientId: string;
  clientSecret: string;
  accessToken: string;
  refreshToken: string;
  expiresAt: number;
  email: string | null;
  displayName: string | null;
}

const SYNC_JSON_NAME = 'lumen_sync.json';
const DRIVE_SCOPE = 'https://www.googleapis.com/auth/drive.file';
const GOOGLE_AUTH_URL = 'https://accounts.google.com/o/oauth2/v2/auth';
const GOOGLE_TOKEN_URL = 'https://oauth2.googleapis.com/token';
const DRIVE_API_BASE = 'https://www.googleapis.com/drive/v3';
const DRIVE_UPLOAD_BASE = 'https://www.googleapis.com/upload/drive/v3';

let activeFolderWatcher: fs.FSWatcher | null = null;
let watcherDebounce: NodeJS.Timeout | null = null;
let ignoreWatcherUntil = 0;

function getAuthStorePath(): string {
  return path.join(app.getPath('userData'), 'google-drive-auth.dat');
}

function getManagedPdfsDir(): string {
  const dir = path.join(app.getPath('userData'), 'pdfs');
  fs.mkdirSync(dir, { recursive: true });
  return dir;
}

function readStoredAuth(): StoredGoogleAuth | null {
  const p = getAuthStorePath();
  if (!fs.existsSync(p)) return null;
  try {
    const raw = fs.readFileSync(p);
    const jsonStr = safeStorage.isEncryptionAvailable()
      ? safeStorage.decryptString(raw)
      : raw.toString('utf-8');
    return JSON.parse(jsonStr) as StoredGoogleAuth;
  } catch {
    return null;
  }
}

function writeStoredAuth(auth: StoredGoogleAuth) {
  const p = getAuthStorePath();
  const str = JSON.stringify(auth);
  const data = safeStorage.isEncryptionAvailable()
    ? safeStorage.encryptString(str)
    : Buffer.from(str, 'utf-8');
  fs.writeFileSync(p, data);
}

export function clearGoogleAuth() {
  const p = getAuthStorePath();
  if (fs.existsSync(p)) fs.unlinkSync(p);
}

export function getGoogleAuthStatus(): GoogleDriveAuthStatus {
  const auth = readStoredAuth();
  if (!auth) {
    return {
      connected: false,
      email: null,
      displayName: null,
      hasSavedClientId: false,
      savedClientId: '',
    };
  }
  return {
    connected: Boolean(auth.refreshToken || auth.accessToken),
    email: auth.email,
    displayName: auth.displayName,
    hasSavedClientId: Boolean(auth.clientId),
    savedClientId: auth.clientId || '',
  };
}

// =========================================================================
// PART A: Automatic Local Cloud Folder Sync (Google Drive for PC / OneDrive)
// =========================================================================

export function detectCloudFolders(): DetectedCloudFolder[] {
  const home = os.homedir();
  const found: DetectedCloudFolder[] = [];
  const candidates: Array<{ provider: 'Google Drive' | 'OneDrive'; base: string; label: string }> = [
    { provider: 'Google Drive', base: 'G:\\Mi unidad', label: 'Google Drive (G:\\Mi unidad\\LumenPDF)' },
    { provider: 'Google Drive', base: 'G:\\My Drive', label: 'Google Drive (G:\\My Drive\\LumenPDF)' },
    { provider: 'Google Drive', base: 'H:\\Mi unidad', label: 'Google Drive (H:\\Mi unidad\\LumenPDF)' },
    { provider: 'Google Drive', base: 'H:\\My Drive', label: 'Google Drive (H:\\My Drive\\LumenPDF)' },
    { provider: 'Google Drive', base: path.join(home, 'Google Drive'), label: 'Google Drive (Carpeta usuario)' },
    { provider: 'OneDrive', base: path.join(home, 'OneDrive'), label: 'OneDrive (OneDrive\\LumenPDF)' },
  ];

  for (const c of candidates) {
    if (fs.existsSync(c.base)) {
      found.push({
        provider: c.provider,
        label: c.label,
        folderPath: path.join(c.base, 'LumenPDF'),
      });
    }
  }
  return found;
}

export async function pickSyncFolder(): Promise<string | null> {
  const res = await dialog.showOpenDialog({
    title: 'Elegí la carpeta de Google Drive / OneDrive para sincronizar LumenPDF',
    properties: ['openDirectory', 'createDirectory'],
  });
  if (res.canceled || !res.filePaths[0]) return null;
  return res.filePaths[0];
}

export function stopWatchingSyncFolder() {
  if (activeFolderWatcher) {
    try {
      activeFolderWatcher.close();
    } catch {
      // ignore
    }
    activeFolderWatcher = null;
  }
  if (watcherDebounce) {
    clearTimeout(watcherDebounce);
    watcherDebounce = null;
  }
}

export function startWatchingSyncFolder(folderPath: string, getWindow: () => BrowserWindow | null) {
  stopWatchingSyncFolder();
  if (!folderPath) return;
  try {
    fs.mkdirSync(folderPath, { recursive: true });
    activeFolderWatcher = fs.watch(folderPath, { persistent: false }, (_eventType, filename) => {
      if (Date.now() < ignoreWatcherUntil) return;
      if (!filename) return;
      const lower = filename.toLowerCase();
      if (
        lower === SYNC_JSON_NAME ||
        lower.endsWith('.pdf') ||
        lower.endsWith('.md') ||
        lower.endsWith('.markdown')
      ) {
        if (watcherDebounce) clearTimeout(watcherDebounce);
        watcherDebounce = setTimeout(() => {
          getWindow()?.webContents.send('lumen:sync-folder-changed', folderPath);
        }, 1800);
      }
    });
    activeFolderWatcher.on('error', () => {
      // Ignore disconnected cloud/network mount errors
    });
  } catch {
    // Ignore watcher errors on network/virtual drives
  }
}

export function readSyncFolderRemote(folderPath: string): {
  remoteJson: string | null;
  discoveredPdfs: SyncedFileInfo[];
} {
  fs.mkdirSync(folderPath, { recursive: true });
  const pdfsSub = path.join(folderPath, 'PDFs');
  fs.mkdirSync(pdfsSub, { recursive: true });

  const jsonPath = path.join(folderPath, SYNC_JSON_NAME);
  let remoteJson: string | null = null;
  if (fs.existsSync(jsonPath)) {
    try {
      remoteJson = fs.readFileSync(jsonPath, 'utf-8');
    } catch {
      remoteJson = null;
    }
  }

  const discovered: SyncedFileInfo[] = [];
  for (const dir of [folderPath, pdfsSub]) {
    let entries: fs.Dirent[] = [];
    try {
      entries = fs.readdirSync(dir, { withFileTypes: true });
    } catch {
      entries = [];
    }
    for (const e of entries) {
      const lowerName = e.name.toLowerCase();
      if (
        e.isFile() &&
        (lowerName.endsWith('.pdf') || lowerName.endsWith('.md') || lowerName.endsWith('.markdown'))
      ) {
        const full = path.join(dir, e.name);
        try {
          const stat = fs.statSync(full);
          discovered.push({
            filePath: full,
            title: path.parse(full).name,
            fileSizeBytes: stat.size,
          });
        } catch {
          // ignore
        }
      }
    }
  }

  return { remoteJson, discoveredPdfs: discovered };
}

export function writeSyncFolderMerged(
  folderPath: string,
  mergedJson: string,
  pdfPathsToMirror: Array<string | { filePath: string; title?: string }>,
): { mirroredCount: number } {
  fs.mkdirSync(folderPath, { recursive: true });
  const pdfsSub = path.join(folderPath, 'PDFs');
  fs.mkdirSync(pdfsSub, { recursive: true });

  ignoreWatcherUntil = Date.now() + 3000;

  const jsonPath = path.join(folderPath, SYNC_JSON_NAME);
  const tmpPath = `${jsonPath}.${process.pid}.${Date.now()}.tmp`;
  fs.writeFileSync(tmpPath, mergedJson, 'utf-8');
  try {
    fs.renameSync(tmpPath, jsonPath);
  } catch {
    fs.copyFileSync(tmpPath, jsonPath);
    fs.rmSync(tmpPath, { force: true });
  }

  let mirroredCount = 0;
  for (const item of pdfPathsToMirror) {
    const src = typeof item === 'string' ? item : item.filePath;
    const rawTitle = typeof item === 'string' ? '' : item.title || '';
    if (!src || !fs.existsSync(src)) continue;
    // Skip if already inside sync folder
    if (path.resolve(src).toLowerCase().startsWith(path.resolve(folderPath).toLowerCase())) continue;
    const isMd = /\.(md|markdown|mdown)$/i.test(src);
    const ext = isMd ? '.md' : '.pdf';
    const safeTitle = rawTitle
      ? `${rawTitle.replace(/[<>:"/\\|?*]+/g, '_').replace(/\.(pdf|md|markdown|mdown)$/i, '').trim()}${ext}`
      : path.basename(src);
    const dest = path.join(pdfsSub, safeTitle);
    if (!fs.existsSync(dest) && !fs.existsSync(path.join(pdfsSub, path.basename(src)))) {
      try {
        fs.copyFileSync(src, dest);
        mirroredCount++;
      } catch {
        // ignore individual copy errors
      }
    }
  }

  return { mirroredCount };
}

// =========================================================================
// PART B: Direct Google Drive REST API v3 (OAuth 2.0 + PKCE Loopback)
// =========================================================================

function base64Url(buf: Buffer): string {
  return buf.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export async function startGoogleDriveOAuth(
  clientId: string,
  clientSecret: string,
): Promise<GoogleDriveAuthStatus> {
  const cleanId = clientId.trim();
  const cleanSecret = clientSecret.trim();
  if (!cleanId) {
    throw new Error('Ingresá tu OAuth Client ID de Google Cloud.');
  }

  const codeVerifier = base64Url(crypto.randomBytes(32));
  const codeChallenge = base64Url(crypto.createHash('sha256').update(codeVerifier).digest());
  const stateToken = base64Url(crypto.randomBytes(16));

  return new Promise<GoogleDriveAuthStatus>((resolve, reject) => {
    let settled = false;
    const server = http.createServer(async (req, res) => {
      try {
        const reqUrl = new URL(req.url || '/', 'http://127.0.0.1');
        if (reqUrl.pathname !== '/oauth2callback') {
          res.writeHead(404).end();
          return;
        }
        const error = reqUrl.searchParams.get('error');
        const code = reqUrl.searchParams.get('code');
        const returnedState = reqUrl.searchParams.get('state');

        if (error || !code || returnedState !== stateToken) {
          res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
          res.end(
            '<html><body style="font-family:sans-serif;background:#0f131b;color:#eef1f8;padding:40px;text-align:center;"><h2>Autorización cancelada</h2><p>Podés cerrar esta pestaña y volver a LumenPDF.</p></body></html>',
          );
          if (!settled) {
            settled = true;
            server.close();
            reject(new Error(error ? `Google canceló el inicio de sesión (${error}).` : 'Respuesta OAuth inválida.'));
          }
          return;
        }

        const addr = server.address();
        const port = typeof addr === 'object' && addr ? addr.port : 0;
        const redirectUri = `http://127.0.0.1:${port}/oauth2callback`;

        const tokenParams = new URLSearchParams({
          client_id: cleanId,
          code,
          code_verifier: codeVerifier,
          grant_type: 'authorization_code',
          redirect_uri: redirectUri,
        });
        if (cleanSecret) tokenParams.set('client_secret', cleanSecret);

        const tokenResp = await fetch(GOOGLE_TOKEN_URL, {
          method: 'POST',
          headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
          body: tokenParams.toString(),
        });
        const tokenJson = (await tokenResp.json()) as {
          access_token?: string;
          refresh_token?: string;
          expires_in?: number;
          error_description?: string;
          error?: string;
        };

        if (!tokenResp.ok || !tokenJson.access_token) {
          throw new Error(tokenJson.error_description || tokenJson.error || 'No se pudo obtener el token de Google.');
        }

        // Fetch user email from Drive About endpoint
        let email: string | null = null;
        let displayName: string | null = null;
        try {
          const aboutResp = await fetch(`${DRIVE_API_BASE}/about?fields=user(emailAddress,displayName)`, {
            headers: { Authorization: `Bearer ${tokenJson.access_token}` },
          });
          if (aboutResp.ok) {
            const about = (await aboutResp.json()) as {
              user?: { emailAddress?: string; displayName?: string };
            };
            email = about.user?.emailAddress || null;
            displayName = about.user?.displayName || null;
          }
        } catch {
          // Non-fatal
        }

        const previous = readStoredAuth();
        writeStoredAuth({
          clientId: cleanId,
          clientSecret: cleanSecret,
          accessToken: tokenJson.access_token,
          refreshToken: tokenJson.refresh_token || previous?.refreshToken || '',
          expiresAt: Date.now() + (tokenJson.expires_in || 3500) * 1000,
          email,
          displayName,
        });

        res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
        res.end(
          '<html><body style="font-family:Segoe UI,sans-serif;background:#0f131b;color:#eef1f8;padding:48px;text-align:center;"><h1 style="color:#f5ba4b;">¡Google Drive conectado!</h1><p>LumenPDF ya está vinculado con tu cuenta. Podés cerrar esta pestaña.</p></body></html>',
        );

        if (!settled) {
          settled = true;
          server.close();
          resolve(getGoogleAuthStatus());
        }
      } catch (err) {
        res.writeHead(500, { 'Content-Type': 'text/plain; charset=utf-8' }).end('Error OAuth');
        if (!settled) {
          settled = true;
          server.close();
          reject(err);
        }
      }
    });

    server.listen(0, '127.0.0.1', () => {
      const addr = server.address();
      const port = typeof addr === 'object' && addr ? addr.port : 0;
      const redirectUri = `http://127.0.0.1:${port}/oauth2callback`;

      const authParams = new URLSearchParams({
        client_id: cleanId,
        redirect_uri: redirectUri,
        response_type: 'code',
        scope: DRIVE_SCOPE,
        code_challenge: codeChallenge,
        code_challenge_method: 'S256',
        access_type: 'offline',
        prompt: 'consent',
        state: stateToken,
      });

      shell.openExternal(`${GOOGLE_AUTH_URL}?${authParams.toString()}`);

      // Timeout after 3 minutes if user closes browser without completing
      setTimeout(() => {
        if (!settled) {
          settled = true;
          server.close();
          reject(new Error('Tiempo de espera agotado esperando la autorización en el navegador.'));
        }
      }, 180_000);
    });
  });
}

async function getValidAccessToken(): Promise<string> {
  const auth = readStoredAuth();
  if (!auth) throw new Error('Google Drive no está conectado.');
  if (auth.accessToken && Date.now() < auth.expiresAt - 60_000) {
    return auth.accessToken;
  }
  if (!auth.refreshToken) {
    throw new Error('Tu sesión de Google Drive expiró. Volvé a conectar tu cuenta.');
  }

  const params = new URLSearchParams({
    client_id: auth.clientId,
    refresh_token: auth.refreshToken,
    grant_type: 'refresh_token',
  });
  if (auth.clientSecret) params.set('client_secret', auth.clientSecret);

  const resp = await fetch(GOOGLE_TOKEN_URL, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: params.toString(),
  });
  const json = (await resp.json()) as { access_token?: string; expires_in?: number; error_description?: string };
  if (!resp.ok || !json.access_token) {
    throw new Error(json.error_description || 'No se pudo renovar el acceso a Google Drive.');
  }
  writeStoredAuth({
    ...auth,
    accessToken: json.access_token,
    expiresAt: Date.now() + (json.expires_in || 3500) * 1000,
  });
  return json.access_token;
}

function escapeDriveQuery(val: string): string {
  return val.replace(/\\/g, '\\\\').replace(/'/g, "\\'");
}

async function findOrCreateDriveFolder(token: string, name: string, parentId?: string): Promise<string> {
  const safeName = escapeDriveQuery(name);
  const parentClause = parentId ? ` and '${parentId}' in parents` : " and 'root' in parents";
  const q = `mimeType='application/vnd.google-apps.folder' and name='${safeName}' and trashed=false${parentClause}`;
  const listResp = await fetch(`${DRIVE_API_BASE}/files?q=${encodeURIComponent(q)}&fields=files(id,name)`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (!listResp.ok) {
    throw new Error(`Error consultando carpetas en Google Drive (HTTP ${listResp.status}).`);
  }
  const listJson = (await listResp.json()) as { files?: Array<{ id: string }> };
  if (listJson.files && listJson.files[0]) {
    return listJson.files[0].id;
  }

  const meta: Record<string, unknown> = {
    name,
    mimeType: 'application/vnd.google-apps.folder',
  };
  if (parentId) meta.parents = [parentId];

  const createResp = await fetch(`${DRIVE_API_BASE}/files?fields=id`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(meta),
  });
  const created = (await createResp.json()) as { id?: string };
  if (!createResp.ok || !created.id) {
    throw new Error(`No se pudo crear la carpeta "${name}" en Google Drive.`);
  }
  return created.id;
}

async function findDriveFileByName(token: string, name: string, parentId: string): Promise<string | null> {
  const safeName = escapeDriveQuery(name);
  const q = `name='${safeName}' and '${parentId}' in parents and trashed=false`;
  const resp = await fetch(`${DRIVE_API_BASE}/files?q=${encodeURIComponent(q)}&fields=files(id,name)`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (!resp.ok) return null;
  const json = (await resp.json()) as { files?: Array<{ id: string }> };
  return json.files?.[0]?.id || null;
}

async function uploadResumableFileToDrive(
  token: string,
  fileName: string,
  parentId: string,
  mimeType: string,
  filePath: string,
): Promise<string> {
  const stat = fs.statSync(filePath);
  const initResp = await fetch(`${DRIVE_UPLOAD_BASE}/files?uploadType=resumable&fields=id`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json; charset=UTF-8',
      'X-Upload-Content-Type': mimeType,
      'X-Upload-Content-Length': String(stat.size),
    },
    body: JSON.stringify({ name: fileName, parents: [parentId] }),
  });
  const uploadUrl = initResp.headers.get('location');
  if (!initResp.ok || !uploadUrl) {
    throw new Error(`No se pudo iniciar subida resumible de ${fileName} en Google Drive.`);
  }
  const stream = fs.createReadStream(filePath);
  const putResp = await fetch(uploadUrl, {
    method: 'PUT',
    headers: {
      'Content-Type': mimeType,
      'Content-Length': String(stat.size),
    },
    body: Readable.toWeb(stream) as ReadableStream,
    // @ts-expect-error Node 22 fetch streaming body option
    duplex: 'half',
  });
  const json = (await putResp.json()) as { id?: string; error?: { message?: string } };
  if (!putResp.ok || !json.id) {
    throw new Error(json.error?.message || `Error subiendo ${fileName} a Google Drive.`);
  }
  return json.id;
}

async function uploadMultipartToDrive(
  token: string,
  fileId: string | null,
  fileName: string,
  parentId: string,
  mimeType: string,
  content: Buffer,
): Promise<string> {
  const boundary = `lumen_${crypto.randomBytes(8).toString('hex')}`;
  const metadata = fileId ? { name: fileName } : { name: fileName, parents: [parentId] };

  const headerPart = Buffer.from(
    `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(metadata)}\r\n--${boundary}\r\nContent-Type: ${mimeType}\r\n\r\n`,
    'utf-8',
  );
  const footerPart = Buffer.from(`\r\n--${boundary}--`, 'utf-8');
  const body = Buffer.concat([headerPart, content, footerPart]);

  const url = fileId
    ? `${DRIVE_UPLOAD_BASE}/files/${fileId}?uploadType=multipart&fields=id`
    : `${DRIVE_UPLOAD_BASE}/files?uploadType=multipart&fields=id`;

  const resp = await fetch(url, {
    method: fileId ? 'PATCH' : 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': `multipart/related; boundary=${boundary}`,
    },
    body,
  });
  const json = (await resp.json()) as { id?: string; error?: { message?: string } };
  if (!resp.ok || !json.id) {
    throw new Error(json.error?.message || `Error subiendo ${fileName} a Google Drive.`);
  }
  return json.id;
}

export async function googleDrivePull(
  folderName: string,
  existingTitlesLower: string[],
): Promise<{
  remoteJson: string | null;
  downloadedPdfs: SyncedFileInfo[];
}> {
  const token = await getValidAccessToken();
  const rootFolderId = await findOrCreateDriveFolder(token, folderName || 'LumenPDF Sync');
  const pdfsFolderId = await findOrCreateDriveFolder(token, 'PDFs', rootFolderId);

  let remoteJson: string | null = null;
  const syncFileId = await findDriveFileByName(token, SYNC_JSON_NAME, rootFolderId);
  if (syncFileId) {
    const resp = await fetch(`${DRIVE_API_BASE}/files/${syncFileId}?alt=media`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    if (resp.ok) {
      remoteJson = await resp.text();
    }
  }

  // Check for PDFs & Markdown (.md) files in Drive's LumenPDF Sync/PDFs not yet present locally
  const downloadedPdfs: SyncedFileInfo[] = [];
  const existingSet = new Set(existingTitlesLower);
  const q = `'${pdfsFolderId}' in parents and (mimeType='application/pdf' or mimeType='text/markdown' or mimeType='text/x-markdown') and trashed=false`;
  const listResp = await fetch(`${DRIVE_API_BASE}/files?q=${encodeURIComponent(q)}&fields=files(id,name,mimeType,size)&pageSize=100`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  if (listResp.ok) {
    const listJson = (await listResp.json()) as {
      files?: Array<{ id: string; name: string; mimeType?: string; size?: string }>;
    };
    const managedDir = getManagedPdfsDir();
    for (const f of listJson.files || []) {
      const isMd =
        /\.(md|markdown|mdown)$/i.test(f.name) ||
        (f.mimeType || '').toLowerCase().includes('markdown');
      const cleanTitle = f.name.replace(/\.(pdf|md|markdown|mdown)$/i, '').trim();
      if (existingSet.has(cleanTitle.toLowerCase())) continue;
      const dlResp = await fetch(`${DRIVE_API_BASE}/files/${f.id}?alt=media`, {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (!dlResp.ok || !dlResp.body) continue;
      const ext = isMd ? '.md' : '.pdf';
      const safeFile = `${cleanTitle.replace(/[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ _-]/g, '_')}_${f.id.slice(0, 6)}${ext}`;
      const destPath = path.join(managedDir, safeFile);
      await pipeline(Readable.fromWeb(dlResp.body as never), fs.createWriteStream(destPath));
      const stat = fs.statSync(destPath);
      downloadedPdfs.push({
        filePath: destPath,
        title: cleanTitle,
        fileSizeBytes: stat.size,
      });
    }
  }

  return { remoteJson, downloadedPdfs };
}

export async function googleDrivePush(
  folderName: string,
  mergedJson: string,
  pdfPathsToUpload: Array<string | { filePath: string; title?: string }>,
): Promise<{ uploadedPdfCount: number }> {
  const token = await getValidAccessToken();
  const rootFolderId = await findOrCreateDriveFolder(token, folderName || 'LumenPDF Sync');
  const syncFileId = await findDriveFileByName(token, SYNC_JSON_NAME, rootFolderId);

  await uploadMultipartToDrive(
    token,
    syncFileId,
    SYNC_JSON_NAME,
    rootFolderId,
    'application/json',
    Buffer.from(mergedJson, 'utf-8'),
  );

  let uploadedPdfCount = 0;
  if (pdfPathsToUpload.length > 0) {
    const pdfsFolderId = await findOrCreateDriveFolder(token, 'PDFs', rootFolderId);
    // Fetch existing PDF titles in Drive once to avoid N queries + prevent re-uploading suffixed local copies!
    const existingRemoteTitles = new Set<string>();
    const listQ = `'${pdfsFolderId}' in parents and trashed=false`;
    const listResp = await fetch(
      `${DRIVE_API_BASE}/files?q=${encodeURIComponent(listQ)}&fields=files(id,name)&pageSize=500`,
      { headers: { Authorization: `Bearer ${token}` } },
    );
    if (listResp.ok) {
      const listJson = (await listResp.json()) as { files?: Array<{ name: string }> };
      for (const rf of listJson.files || []) {
        existingRemoteTitles.add(rf.name.replace(/\.(pdf|md|markdown|mdown)$/i, '').trim().toLowerCase());
        existingRemoteTitles.add(rf.name.trim().toLowerCase());
      }
    }

    for (const item of pdfPathsToUpload) {
      const filePath = typeof item === 'string' ? item : item.filePath;
      const docTitle = typeof item === 'string' ? '' : item.title || '';
      if (!filePath || !fs.existsSync(filePath)) continue;
      const isMd = /\.(md|markdown|mdown)$/i.test(filePath);
      const ext = isMd ? '.md' : '.pdf';
      const mime = isMd ? 'text/markdown' : 'application/pdf';
      const baseNoExt = path.parse(filePath).name;
      // Strip auto-generated 6..9 char download/wifi suffixes when matching against Drive titles
      const strippedTitle = (docTitle || baseNoExt.replace(/_[a-zA-Z0-9]{6,9}$/, '')).trim();
      const canonicalName = `${strippedTitle.replace(/[<>:"/\\|?*]+/g, '_') || baseNoExt}${ext}`;

      if (
        existingRemoteTitles.has(strippedTitle.toLowerCase()) ||
        existingRemoteTitles.has(baseNoExt.toLowerCase()) ||
        existingRemoteTitles.has(canonicalName.toLowerCase()) ||
        existingRemoteTitles.has(path.basename(filePath).toLowerCase())
      ) {
        continue;
      }

      const stat = fs.statSync(filePath);
      if (stat.size > 4 * 1024 * 1024) {
        await uploadResumableFileToDrive(token, canonicalName, pdfsFolderId, mime, filePath);
      } else {
        const buf = fs.readFileSync(filePath);
        await uploadMultipartToDrive(token, null, canonicalName, pdfsFolderId, mime, buf);
      }
      existingRemoteTitles.add(strippedTitle.toLowerCase());
      uploadedPdfCount++;
    }
  }

  return { uploadedPdfCount };
}
