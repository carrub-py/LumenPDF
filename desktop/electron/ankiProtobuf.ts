import { decompress as zstdDecompress } from 'fzstd';

const ZSTD_MAGIC_0 = 0x28;
const ZSTD_MAGIC_1 = 0xb5;
const ZSTD_MAGIC_2 = 0x2f;
const ZSTD_MAGIC_3 = 0xfd;

export function isZstdBuffer(data: Uint8Array): boolean {
  return (
    data.length >= 4 &&
    data[0] === ZSTD_MAGIC_0 &&
    data[1] === ZSTD_MAGIC_1 &&
    data[2] === ZSTD_MAGIC_2 &&
    data[3] === ZSTD_MAGIC_3
  );
}

export function maybeDecompressZstd(data: Uint8Array): Uint8Array {
  if (!isZstdBuffer(data)) return data;
  return zstdDecompress(data);
}

interface ProtoReader {
  buf: Uint8Array;
  pos: number;
  end: number;
}

function readVarint(r: ProtoReader): number {
  let result = 0;
  let shift = 0;
  while (r.pos < r.end) {
    const b = r.buf[r.pos++];
    // Use arithmetic for up to 53 bits safely
    if (shift < 28) {
      result |= (b & 0x7f) << shift;
    } else {
      result += (b & 0x7f) * Math.pow(2, shift);
    }
    if ((b & 0x80) === 0) return result;
    shift += 7;
    if (shift > 63) break;
  }
  return result;
}

function skipField(r: ProtoReader, wireType: number): void {
  switch (wireType) {
    case 0: // varint
      readVarint(r);
      break;
    case 1: // 64-bit
      r.pos = Math.min(r.end, r.pos + 8);
      break;
    case 2: {
      // length-delimited
      const len = readVarint(r);
      r.pos = Math.min(r.end, r.pos + Math.max(0, len));
      break;
    }
    case 5: // 32-bit
      r.pos = Math.min(r.end, r.pos + 4);
      break;
    default:
      r.pos = r.end;
      break;
  }
}

const utf8Decoder = new TextDecoder('utf-8', { fatal: false });

function readUtf8(r: ProtoReader, len: number): string {
  const safeLen = Math.max(0, Math.min(len, r.end - r.pos));
  const slice = r.buf.subarray(r.pos, r.pos + safeLen);
  r.pos += safeLen;
  return utf8Decoder.decode(slice);
}

function readBytes(r: ProtoReader, len: number): Uint8Array {
  const safeLen = Math.max(0, Math.min(len, r.end - r.pos));
  const slice = r.buf.subarray(r.pos, r.pos + safeLen);
  r.pos += safeLen;
  return slice;
}

/**
 * Decodes Anki `notetypes.config` (`anki.notetypes.Notetype.Config`):
 *   field 1 (varint): kind (0 = NORMAL, 1 = CLOZE)
 *   field 3 (string): css
 */
export function parseNotetypeConfigProto(blob: Uint8Array | null | undefined): {
  kind: number;
  css: string;
} {
  if (!blob || blob.length === 0) return { kind: 0, css: '' };
  const r: ProtoReader = { buf: blob, pos: 0, end: blob.length };
  let kind = 0;
  let css = '';
  while (r.pos < r.end) {
    const tag = readVarint(r);
    if (tag === 0) break;
    const fieldNumber = tag >>> 3;
    const wireType = tag & 0x07;
    if (fieldNumber === 1 && wireType === 0) {
      kind = readVarint(r);
    } else if (fieldNumber === 3 && wireType === 2) {
      const len = readVarint(r);
      css = readUtf8(r, len);
    } else {
      skipField(r, wireType);
    }
  }
  return { kind, css };
}

/**
 * Decodes Anki `templates.config` (`anki.notetypes.Notetype.Template.Config`):
 *   field 1 (string): q_format
 *   field 2 (string): a_format
 */
export function parseTemplateConfigProto(blob: Uint8Array | null | undefined): {
  qfmt: string;
  afmt: string;
} {
  if (!blob || blob.length === 0) return { qfmt: '', afmt: '' };
  const r: ProtoReader = { buf: blob, pos: 0, end: blob.length };
  let qfmt = '';
  let afmt = '';
  while (r.pos < r.end) {
    const tag = readVarint(r);
    if (tag === 0) break;
    const fieldNumber = tag >>> 3;
    const wireType = tag & 0x07;
    if (fieldNumber === 1 && wireType === 2) {
      qfmt = readUtf8(r, readVarint(r));
    } else if (fieldNumber === 2 && wireType === 2) {
      afmt = readUtf8(r, readVarint(r));
    } else {
      skipField(r, wireType);
    }
  }
  return { qfmt, afmt };
}

/**
 * Decodes Anki `media` manifest from `.apkg` / `.colpkg`:
 * Supports BOTH:
 *  - Legacy JSON (`{"0": "img.jpg", "1": "audio.mp3"}`)
 *  - Modern Anki 23.10+ Zstd-compressed Protobuf (`MediaEntries { repeated MediaEntry entries = 1; }`)
 * Returns Map<zipEntryKey, originalFilename>.
 */
export function parseAnkiMediaManifest(rawData: Uint8Array): Map<string, string> {
  const map = new Map<string, string>();
  if (!rawData || rawData.length === 0) return map;

  const data = maybeDecompressZstd(rawData);
  if (data.length === 0) return map;

  // Peek first non-whitespace byte to detect JSON object
  let firstNonWs = 0;
  while (
    firstNonWs < data.length &&
    (data[firstNonWs] === 0x20 ||
      data[firstNonWs] === 0x09 ||
      data[firstNonWs] === 0x0a ||
      data[firstNonWs] === 0x0d ||
      data[firstNonWs] === 0xef) // UTF-8 BOM handled below
  ) {
    if (
      data[firstNonWs] === 0xef &&
      data[firstNonWs + 1] === 0xbb &&
      data[firstNonWs + 2] === 0xbf
    ) {
      firstNonWs += 3;
      continue;
    }
    firstNonWs++;
  }

  if (firstNonWs < data.length && data[firstNonWs] === 0x7b /* '{' */) {
    try {
      const text = utf8Decoder.decode(data.subarray(firstNonWs));
      const parsed = JSON.parse(text) as Record<string, unknown>;
      for (const [k, v] of Object.entries(parsed)) {
        if (typeof v === 'string' && v.trim()) {
          map.set(k, v);
        }
      }
      return map;
    } catch {
      // Fall through to protobuf parser if malformed JSON
    }
  }

  // Protobuf: MediaEntries { repeated MediaEntry entries = 1; }
  const outer: ProtoReader = { buf: data, pos: 0, end: data.length };
  let index = 0;
  while (outer.pos < outer.end) {
    const tag = readVarint(outer);
    if (tag === 0) break;
    const fieldNumber = tag >>> 3;
    const wireType = tag & 0x07;
    if (fieldNumber === 1 && wireType === 2) {
      const entryLen = readVarint(outer);
      const entryBytes = readBytes(outer, entryLen);
      const entryReader: ProtoReader = { buf: entryBytes, pos: 0, end: entryBytes.length };
      let name = '';
      let legacyZipIndex: number | null = null;
      while (entryReader.pos < entryReader.end) {
        const eTag = readVarint(entryReader);
        if (eTag === 0) break;
        const eField = eTag >>> 3;
        const eWire = eTag & 0x07;
        if (eField === 1 && eWire === 2) {
          name = readUtf8(entryReader, readVarint(entryReader));
        } else if (eField === 255 && eWire === 0) {
          legacyZipIndex = readVarint(entryReader);
        } else {
          skipField(entryReader, eWire);
        }
      }
      if (name) {
        const key = legacyZipIndex !== null ? String(legacyZipIndex) : String(index);
        map.set(key, name);
      }
      index++;
    } else {
      skipField(outer, wireType);
    }
  }
  return map;
}
