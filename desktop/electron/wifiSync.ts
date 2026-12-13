import { app, BrowserWindow } from 'electron';
import * as crypto from 'node:crypto';
import * as dgram from 'node:dgram';
import * as fs from 'node:fs';
import * as http from 'node:http';
import * as os from 'node:os';
import * as path from 'node:path';
import { pipeline } from 'node:stream/promises';

export const WIFI_UDP_DISCOVERY_PORT = 47832;
export const WIFI_HTTP_DEFAULT_PORT = 47833;
const MAX_PDF_UPLOAD_BYTES = 500 * 1024 * 1024; // 500 MB streaming cap
const PIN_MAX_FAILURES = 5;
const PIN_LOCKOUT_MS = 60 * 1000;

export interface WifiDocSummary {
  id: string;
  title: string;
  filePath: string;
  format?: 'PDF' | 'MARKDOWN';
  pageCount: number;
  currentPage: number;
  fileSizeBytes: number;
}

export interface WifiServerStatus {
  running: boolean;
  ip: string;
  allIps: string[];
  port: number;
  pin: string;
  deviceName: string;
  activeDocTitle: string | null;
  activeDocPage: number;
  connectedClientsCount: number;
  lastPeerEvent: string | null;
  error: string | null;
}

let httpServer: http.Server | null = null;
let udpSocket: dgram.Socket | null = null;
let beaconTimer: NodeJS.Timeout | null = null;
let boundPort = WIFI_HTTP_DEFAULT_PORT;
let serverRunning = false;
let lastError: string | null = null;
let lastPeerEvent: string | null = null;
let activeDocTitle: string | null = null;
let activeDocPage = 0;
let cachedDocs: WifiDocSummary[] = [];
let getMainWindowRef: () => BrowserWindow | null = () => null;
const recentPeers = new Map<string, number>();
const failedPinByIp = new Map<string, { count: number; lockedUntil: number }>();

// Pending IPC merge promises waiting for renderer response
const pendingMerges = new Map<
  string,
  { resolve: (mergedJson: string) => void; reject: (err: Error) => void; timer: NodeJS.Timeout }
>();

function getPinFilePath(): string {
  return path.join(app.getPath('userData'), 'wifi-sync-pin.txt');
}

function getManagedPdfsDir(): string {
  const dir = path.join(app.getPath('userData'), 'pdfs');
  fs.mkdirSync(dir, { recursive: true });
  return dir;
}

function generateFourDigitPin(): string {
  const num = crypto.randomInt(1000, 10000);
  return String(num);
}

export function getOrCreateWifiPin(): string {
  const p = getPinFilePath();
  try {
    if (fs.existsSync(p)) {
      const existing = fs.readFileSync(p, 'utf-8').trim();
      if (/^\d{4}$/.test(existing)) return existing;
    }
  } catch {
    // fallback
  }
  const pin = generateFourDigitPin();
  try {
    fs.writeFileSync(p, pin, 'utf-8');
  } catch {
    // ignore
  }
  return pin;
}

export function regenerateWifiPin(): string {
  const pin = generateFourDigitPin();
  failedPinByIp.clear();
  try {
    fs.writeFileSync(getPinFilePath(), pin, 'utf-8');
  } catch {
    // ignore
  }
  return pin;
}

function verifyPinTimingSafe(provided: string, expected: string): boolean {
  const a = Buffer.from(provided, 'utf-8');
  const b = Buffer.from(expected, 'utf-8');
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

export function getLocalLanIpv4Addresses(): string[] {
  const nets = os.networkInterfaces();
  const preferred: string[] = [];
  const fallback: string[] = [];

  for (const [ifaceName, addrs] of Object.entries(nets)) {
    if (!addrs) continue;
    const lowerName = ifaceName.toLowerCase();
    const isVirtual =
      lowerName.includes('vethernet') ||
      lowerName.includes('virtual') ||
      lowerName.includes('vmware') ||
      lowerName.includes('vbox') ||
      lowerName.includes('docker') ||
      lowerName.includes('wsl') ||
      lowerName.includes('tailscale');

    for (const addr of addrs) {
      if (addr.family !== 'IPv4' || addr.internal) continue;
      if (addr.address.startsWith('169.254.')) continue; // link-local APIPA
      if (
        !isVirtual &&
        (addr.address.startsWith('192.168.') ||
          addr.address.startsWith('10.') ||
          /^172\.(1[6-9]|2\d|3[0-1])\./.test(addr.address))
      ) {
        preferred.push(addr.address);
      } else {
        fallback.push(addr.address);
      }
    }
  }
  return [...new Set([...preferred, ...fallback])];
}

export function updateWifiSnapshot(
  docs: WifiDocSummary[],
  currentTitle: string | null,
  currentPage: number,
) {
  cachedDocs = docs;
  activeDocTitle = currentTitle;
  activeDocPage = Math.max(0, currentPage);
}

export function resolvePendingWifiMerge(reqId: string, mergedJson: string) {
  const entry = pendingMerges.get(reqId);
  if (!entry) return;
  clearTimeout(entry.timer);
  pendingMerges.delete(reqId);
  entry.resolve(mergedJson);
}

export function getWifiServerStatus(): WifiServerStatus {
  const ips = getLocalLanIpv4Addresses();
  const now = Date.now();
  for (const [ip, ts] of recentPeers.entries()) {
    if (now - ts > 10 * 60 * 1000) recentPeers.delete(ip);
  }
  return {
    running: serverRunning,
    ip: ips[0] || '127.0.0.1',
    allIps: ips,
    port: boundPort,
    pin: getOrCreateWifiPin(),
    deviceName: os.hostname(),
    activeDocTitle,
    activeDocPage,
    connectedClientsCount: recentPeers.size,
    lastPeerEvent,
    error: lastError,
  };
}

function buildDiscoveryPacket(): Buffer {
  const ips = getLocalLanIpv4Addresses();
  const payload = {
    app: 'LumenPDF',
    proto: 1,
    deviceName: os.hostname(),
    version: app.getVersion(),
    ip: ips[0] || '',
    port: boundPort,
    pinRequired: true,
    activeDocTitle,
    activeDocPage,
    docCount: cachedDocs.length,
  };
  return Buffer.from(JSON.stringify(payload), 'utf-8');
}

function readRequestBody(req: http.IncomingMessage, maxBytes: number): Promise<Buffer> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    let total = 0;
    let settled = false;
    req.on('data', (chunk: Buffer) => {
      if (settled) return;
      total += chunk.length;
      if (total > maxBytes) {
        settled = true;
        reject(new Error('Carga útil demasiado grande para transferencia Wi-Fi.'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (!settled) {
        settled = true;
        resolve(Buffer.concat(chunks));
      }
    });
    req.on('error', (err) => {
      if (!settled) {
        settled = true;
        reject(err);
      }
    });
  });
}

function streamRequestToFile(
  req: http.IncomingMessage,
  destPath: string,
  maxBytes: number,
): Promise<number> {
  return new Promise((resolve, reject) => {
    let total = 0;
    let settled = false;
    const out = fs.createWriteStream(destPath);

    const fail = (err: Error) => {
      if (settled) return;
      settled = true;
      try {
        out.destroy();
      } catch {
        // ignore
      }
      try {
        fs.rmSync(destPath, { force: true });
      } catch {
        // ignore
      }
      reject(err);
    };

    req.on('data', (chunk: Buffer) => {
      if (settled) return;
      total += chunk.length;
      if (total > maxBytes) {
        req.destroy();
        fail(new Error('Archivo PDF demasiado grande para transferencia Wi-Fi (límite 500 MB).'));
        return;
      }
      if (!out.write(chunk)) {
        req.pause();
        out.once('drain', () => req.resume());
      }
    });
    req.on('end', () => {
      if (settled) return;
      out.end(() => {
        if (!settled) {
          settled = true;
          resolve(total);
        }
      });
    });
    req.on('error', fail);
    out.on('error', fail);
  });
}

function sendJson(res: http.ServerResponse, statusCode: number, data: unknown) {
  const body = JSON.stringify(data);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body),
    'Cache-Control': 'no-store',
  });
  res.end(body);
}

function requestMergeFromRenderer(remoteBackupJson: string | null): Promise<string> {
  return new Promise((resolve, reject) => {
    const win = getMainWindowRef();
    if (!win || win.isDestroyed()) {
      reject(new Error('LumenPDF Desktop no tiene una ventana activa para fusionar.'));
      return;
    }
    const reqId = crypto.randomUUID();
    const timer = setTimeout(() => {
      pendingMerges.delete(reqId);
      reject(new Error('Tiempo de espera agotado fusionando en Desktop.'));
    }, 8000);

    pendingMerges.set(reqId, { resolve, reject, timer });
    win.webContents.send('lumen:wifi-merge-request', { reqId, remoteBackupJson });
  });
}

async function handleHttpRequest(req: http.IncomingMessage, res: http.ServerResponse) {
  const remoteIp = req.socket.remoteAddress?.replace(/^::ffff:/, '') || 'lan';
  const reqUrl = new URL(req.url || '/', `http://127.0.0.1:${boundPort}`);
  const pathname = reqUrl.pathname;

  // Health/discovery ping (does not expose private files, only presence + active doc title)
  if (req.method === 'GET' && pathname === '/api/ping') {
    sendJson(res, 200, {
      app: 'LumenPDF',
      proto: 1,
      deviceName: os.hostname(),
      version: app.getVersion(),
      pinRequired: true,
      activeDocTitle,
      activeDocPage,
      docCount: cachedDocs.length,
    });
    return;
  }

  // Rate-limit brute-force PIN attempts per IP
  const now = Date.now();
  const lockInfo = failedPinByIp.get(remoteIp);
  if (lockInfo && lockInfo.lockedUntil > now) {
    const secs = Math.ceil((lockInfo.lockedUntil - now) / 1000);
    sendJson(res, 429, {
      error: `Demasiados intentos fallidos de PIN. Esperá ${secs}s o regenerá el PIN en la PC.`,
    });
    return;
  }

  // PIN verification for all data/file endpoints
  const expectedPin = getOrCreateWifiPin();
  const providedPin = String(req.headers['x-lumen-pin'] || reqUrl.searchParams.get('pin') || '').trim();
  if (!verifyPinTimingSafe(providedPin, expectedPin)) {
    const count = (lockInfo && lockInfo.lockedUntil <= now ? 0 : lockInfo?.count || 0) + 1;
    failedPinByIp.set(remoteIp, {
      count,
      lockedUntil: count >= PIN_MAX_FAILURES ? now + PIN_LOCKOUT_MS : 0,
    });
    sendJson(res, 401, { error: 'PIN incorrecto. Revisá el código de 4 dígitos en LumenPDF PC.' });
    return;
  }
  failedPinByIp.delete(remoteIp);

  recentPeers.set(remoteIp, now);

  // 1. Library & currently open PDF / Markdown summary
  if (req.method === 'GET' && pathname === '/api/info') {
    sendJson(res, 200, {
      app: 'LumenPDF',
      deviceName: os.hostname(),
      version: app.getVersion(),
      activeDocTitle,
      activeDocPage,
      documents: cachedDocs
        .filter((d) => d.id !== 'lumen-welcome-guide-v2')
        .map((d) => ({
          id: d.id,
          title: d.title,
          format: d.format || (/\.(md|markdown|mdown)$/i.test(d.filePath) ? 'MARKDOWN' : 'PDF'),
          pageCount: d.pageCount,
          currentPage: d.currentPage,
          fileSizeBytes: d.fileSizeBytes,
        })),
    });
    return;
  }

  // 2. Bidirectional JSON sync (GET = pull only, POST = merge Android payload + return merged)
  if (pathname === '/api/sync' && (req.method === 'GET' || req.method === 'POST')) {
    try {
      let incomingJson: string | null = null;
      if (req.method === 'POST') {
        const bodyBuf = await readRequestBody(req, 25 * 1024 * 1024);
        const text = bodyBuf.toString('utf-8').trim();
        if (text.startsWith('{')) incomingJson = text;
      }
      const mergedJson = await requestMergeFromRenderer(incomingJson);
      lastPeerEvent = `Sincronizado con ${remoteIp} (${new Date().toLocaleTimeString('es-AR', { hour: '2-digit', minute: '2-digit' })})`;
      sendJson(res, 200, {
        mergedBackup: JSON.parse(mergedJson),
        activeDocTitle,
        activeDocPage,
        documents: cachedDocs
          .filter((d) => d.id !== 'lumen-welcome-guide-v2')
          .map((d) => ({
            id: d.id,
            title: d.title,
            format: d.format || (/\.(md|markdown|mdown)$/i.test(d.filePath) ? 'MARKDOWN' : 'PDF'),
            pageCount: d.pageCount,
            currentPage: d.currentPage,
            fileSizeBytes: d.fileSizeBytes,
          })),
      });
    } catch (err) {
      sendJson(res, 500, { error: (err as Error).message || 'Error en sincronización Wi-Fi.' });
    }
    return;
  }

  // 3. Download a PDF or Markdown (.md) from PC -> Android (streaming pipeline with safe FD cleanup on abort)
  if (req.method === 'GET' && pathname === '/api/pdf') {
    const titleParam = (reqUrl.searchParams.get('title') || '').trim().toLowerCase();
    const idParam = (reqUrl.searchParams.get('id') || '').trim();
    const match = cachedDocs.find(
      (d) =>
        (idParam && d.id === idParam) ||
        (titleParam && d.title.trim().toLowerCase() === titleParam),
    );
    if (!match || !match.filePath || !fs.existsSync(match.filePath)) {
      sendJson(res, 404, { error: 'No se encontró ese documento en la PC.' });
      return;
    }
    try {
      const stat = fs.statSync(match.filePath);
      const isMd = match.format === 'MARKDOWN' || /\.(md|markdown|mdown)$/i.test(match.filePath);
      const ext = isMd ? '.md' : '.pdf';
      const contentType = isMd ? 'text/markdown; charset=utf-8' : 'application/pdf';
      res.writeHead(200, {
        'Content-Type': contentType,
        'Content-Length': stat.size,
        'X-Lumen-Format': isMd ? 'MARKDOWN' : 'PDF',
        'Content-Disposition': `attachment; filename="${encodeURIComponent(match.title)}${ext}"`,
        'Cache-Control': 'no-store',
      });
      lastPeerEvent = `${isMd ? 'Markdown' : 'PDF'} enviado a ${remoteIp}: ${match.title}`;
      await pipeline(fs.createReadStream(match.filePath), res);
    } catch {
      // Ignore client abort mid-stream
    }
    return;
  }

  // 4. Upload a PDF or Markdown (.md) from Android -> PC (streaming directly to disk — zero RAM bloat)
  if (req.method === 'POST' && pathname === '/api/pdf') {
    const rawTitle = (reqUrl.searchParams.get('title') || 'Documento_WiFi').trim();
    const formatParam = (reqUrl.searchParams.get('format') || '').trim().toUpperCase();
    const reqMime = String(req.headers['content-type'] || '').toLowerCase();
    const isMd =
      formatParam === 'MARKDOWN' ||
      reqMime.includes('markdown') ||
      /\.(md|markdown|mdown)$/i.test(rawTitle);
    const cleanTitle = rawTitle.replace(/\.(pdf|md|markdown|mdown)$/i, '').trim() || 'Documento_WiFi';
    try {
      const existing = cachedDocs.find(
        (d) => d.title.trim().toLowerCase() === cleanTitle.toLowerCase(),
      );
      if (existing && fs.existsSync(existing.filePath)) {
        req.resume(); // Drain incoming stream cleanly
        sendJson(res, 200, { ok: true, alreadyExists: true, title: existing.title });
        return;
      }

      const ext = isMd ? '.md' : '.pdf';
      const safeFile = `${cleanTitle.replace(/[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ _-]/g, '_')}_${Date.now().toString(36)}${ext}`;
      const destPath = path.join(getManagedPdfsDir(), safeFile);
      const byteLength = await streamRequestToFile(req, destPath, MAX_PDF_UPLOAD_BYTES);
      const minValidBytes = isMd ? 1 : 60;
      if (byteLength < minValidBytes) {
        fs.rmSync(destPath, { force: true });
        sendJson(res, 400, { error: 'Archivo recibido vacío o inválido.' });
        return;
      }

      lastPeerEvent = `${isMd ? 'Markdown' : 'PDF'} recibido desde ${remoteIp}: ${cleanTitle}`;
      const win = getMainWindowRef();
      if (win && !win.isDestroyed()) {
        win.webContents.send('lumen:wifi-pdf-received', {
          filePath: destPath,
          title: cleanTitle,
          format: isMd ? 'MARKDOWN' : 'PDF',
          fileSizeBytes: byteLength,
          openNow: reqUrl.searchParams.get('open') === '1',
          pageIndex: Number.parseInt(reqUrl.searchParams.get('page') || '0', 10) || 0,
        });
      }
      sendJson(res, 200, { ok: true, title: cleanTitle, format: isMd ? 'MARKDOWN' : 'PDF', fileSizeBytes: byteLength });
    } catch (err) {
      if (!res.headersSent) {
        sendJson(res, 500, { error: (err as Error).message });
      }
    }
    return;
  }

  // 5. Handoff: tell PC to open a specific PDF & page immediately
  if (req.method === 'POST' && pathname === '/api/handoff') {
    try {
      const buf = await readRequestBody(req, 64 * 1024);
      const parsed = JSON.parse(buf.toString('utf-8')) as { title?: string; pageIndex?: number };
      const title = (parsed.title || '').trim();
      const pageIndex = Math.max(0, Number(parsed.pageIndex) || 0);
      if (!title) {
        sendJson(res, 400, { error: 'Falta el título del documento.' });
        return;
      }
      const win = getMainWindowRef();
      if (win && !win.isDestroyed()) {
        if (win.isMinimized()) win.restore();
        win.show();
        win.focus();
        win.webContents.send('lumen:wifi-handoff-open', { title, pageIndex });
      }
      lastPeerEvent = `Handoff recibido desde ${remoteIp}: ${title} (pág. ${pageIndex + 1})`;
      sendJson(res, 200, { ok: true });
    } catch (err) {
      sendJson(res, 400, { error: (err as Error).message });
    }
    return;
  }

  sendJson(res, 404, { error: 'Endpoint Wi-Fi no encontrado.' });
}

export async function startWifiSyncServer(
  getWindow: () => BrowserWindow | null,
): Promise<WifiServerStatus> {
  getMainWindowRef = getWindow;
  if (serverRunning && httpServer) {
    return getWifiServerStatus();
  }

  lastError = null;
  getOrCreateWifiPin();

  await new Promise<void>((resolve) => {
    const server = http.createServer((req, res) => {
      handleHttpRequest(req, res).catch((err) => {
        if (!res.headersSent) {
          sendJson(res, 500, { error: (err as Error).message });
        }
      });
    });

    const onListening = () => {
      const addr = server.address();
      boundPort = typeof addr === 'object' && addr ? addr.port : WIFI_HTTP_DEFAULT_PORT;
      httpServer = server;
      serverRunning = true;
      resolve();
    };

    server.once('error', (err: NodeJS.ErrnoException) => {
      if (err.code === 'EADDRINUSE') {
        server.listen(0, '0.0.0.0', onListening);
      } else {
        lastError = err.message;
        serverRunning = false;
        resolve();
      }
    });

    server.listen(WIFI_HTTP_DEFAULT_PORT, '0.0.0.0', onListening);
  });

  if (serverRunning) {
    startUdpDiscovery();
  }
  return getWifiServerStatus();
}

function startUdpDiscovery() {
  stopUdpDiscovery();
  try {
    const sock = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    sock.on('error', () => {
      // Non-fatal: manual IP connection still works even if UDP is blocked by firewall
    });
    sock.on('message', (msg, rinfo) => {
      const text = msg.toString('utf-8').trim();
      if (text.startsWith('LUMEN_DISCOVER')) {
        const reply = buildDiscoveryPacket();
        sock.send(reply, rinfo.port, rinfo.address, () => {});
      }
    });
    sock.bind(WIFI_UDP_DISCOVERY_PORT, () => {
      try {
        sock.setBroadcast(true);
      } catch {
        // ignore
      }
      const sendBeacon = () => {
        if (!serverRunning) return;
        const pkt = buildDiscoveryPacket();
        sock.send(pkt, WIFI_UDP_DISCOVERY_PORT, '255.255.255.255', () => {});
      };
      sendBeacon();
      beaconTimer = setInterval(sendBeacon, 2800);
    });
    udpSocket = sock;
  } catch {
    // Non-fatal
  }
}

function stopUdpDiscovery() {
  if (beaconTimer) {
    clearInterval(beaconTimer);
    beaconTimer = null;
  }
  if (udpSocket) {
    try {
      udpSocket.close();
    } catch {
      // ignore
    }
    udpSocket = null;
  }
}

export function stopWifiSyncServer(): WifiServerStatus {
  stopUdpDiscovery();
  if (httpServer) {
    try {
      httpServer.close();
    } catch {
      // ignore
    }
    httpServer = null;
  }
  serverRunning = false;
  return getWifiServerStatus();
}
