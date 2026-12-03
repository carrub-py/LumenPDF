import * as fs from 'node:fs';
import * as os from 'node:os';
import * as path from 'node:path';
import { describe, expect, it } from 'vitest';
import { AnkiStore, computeNextSchedule, previewCardIntervals } from '../electron/ankiStore';
import {
  parseAnkiMediaManifest,
  parseNotetypeConfigProto,
  parseTemplateConfigProto,
} from '../electron/ankiProtobuf';
import { diffTypedAnswer, renderAnkiCard } from '../src/utils/ankiTemplate';

// Minimal ZIP builder (STORED method, CRC32) so tests build authentic .apkg archives with zero extra deps
function crc32(buf: Buffer): number {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    c ^= buf[i];
    for (let k = 0; k < 8; k++) {
      c = (c >>> 1) ^ (0xedb88320 & -(c & 1));
    }
  }
  return (c ^ 0xffffffff) >>> 0;
}

function buildStoredZip(entries: Array<{ name: string; data: Buffer }>): Buffer {
  const localParts: Buffer[] = [];
  const centralParts: Buffer[] = [];
  let offset = 0;

  for (const entry of entries) {
    const nameBuf = Buffer.from(entry.name, 'utf-8');
    const crc = crc32(entry.data);
    const size = entry.data.length;

    const localHeader = Buffer.alloc(30);
    localHeader.writeUInt32LE(0x04034b50, 0);
    localHeader.writeUInt16LE(20, 4);
    localHeader.writeUInt16LE(0, 6);
    localHeader.writeUInt16LE(0, 8); // stored
    localHeader.writeUInt16LE(0, 10);
    localHeader.writeUInt16LE(0, 12);
    localHeader.writeUInt32LE(crc, 14);
    localHeader.writeUInt32LE(size, 18);
    localHeader.writeUInt32LE(size, 22);
    localHeader.writeUInt16LE(nameBuf.length, 26);
    localHeader.writeUInt16LE(0, 28);
    localParts.push(localHeader, nameBuf, entry.data);

    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0, 8);
    central.writeUInt16LE(0, 10);
    central.writeUInt16LE(0, 12);
    central.writeUInt16LE(0, 14);
    central.writeUInt32LE(crc, 16);
    central.writeUInt32LE(size, 20);
    central.writeUInt32LE(size, 24);
    central.writeUInt16LE(nameBuf.length, 28);
    central.writeUInt16LE(0, 30);
    central.writeUInt16LE(0, 32);
    central.writeUInt16LE(0, 34);
    central.writeUInt16LE(0, 36);
    central.writeUInt32LE(0, 38);
    central.writeUInt32LE(offset, 42);
    centralParts.push(central, nameBuf);

    offset += localHeader.length + nameBuf.length + size;
  }

  const centralBuf = Buffer.concat(centralParts);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(0, 4);
  eocd.writeUInt16LE(0, 6);
  eocd.writeUInt16LE(entries.length, 8);
  eocd.writeUInt16LE(entries.length, 10);
  eocd.writeUInt32LE(centralBuf.length, 12);
  eocd.writeUInt32LE(offset, 16);
  eocd.writeUInt16LE(0, 20);

  return Buffer.concat([...localParts, centralBuf, eocd]);
}

function encodeVarint(n: number): number[] {
  const out: number[] = [];
  let v = n >>> 0;
  while (v >= 0x80) {
    out.push((v & 0x7f) | 0x80);
    v >>>= 7;
  }
  out.push(v);
  return out;
}

function encodeProtoString(fieldNum: number, text: string): Buffer {
  const bytes = Buffer.from(text, 'utf-8');
  const tag = encodeVarint((fieldNum << 3) | 2);
  const len = encodeVarint(bytes.length);
  return Buffer.concat([Buffer.from(tag), Buffer.from(len), bytes]);
}

function encodeProtoVarint(fieldNum: number, val: number): Buffer {
  const tag = encodeVarint((fieldNum << 3) | 0);
  return Buffer.concat([Buffer.from(tag), Buffer.from(encodeVarint(val))]);
}

function encodeProtoBytes(fieldNum: number, payload: Buffer): Buffer {
  const tag = encodeVarint((fieldNum << 3) | 2);
  const len = encodeVarint(payload.length);
  return Buffer.concat([Buffer.from(tag), Buffer.from(len), payload]);
}

describe('Anki Protobuf decoders (Anki 23.10+)', () => {
  it('decodes Notetype.Config and Template.Config protobufs', () => {
    const ntCfg = Buffer.concat([
      encodeProtoVarint(1, 1), // KIND_CLOZE
      encodeProtoString(3, '.card { font-size: 20px; }'),
    ]);
    const parsedNt = parseNotetypeConfigProto(ntCfg);
    expect(parsedNt.kind).toBe(1);
    expect(parsedNt.css).toBe('.card { font-size: 20px; }');

    const tplCfg = Buffer.concat([
      encodeProtoString(1, '{{cloze:Text}}'),
      encodeProtoString(2, '{{cloze:Text}}<hr id=answer>{{Extra}}'),
    ]);
    const parsedTpl = parseTemplateConfigProto(tplCfg);
    expect(parsedTpl.qfmt).toBe('{{cloze:Text}}');
    expect(parsedTpl.afmt).toBe('{{cloze:Text}}<hr id=answer>{{Extra}}');
  });

  it('decodes both JSON and Protobuf MediaEntries manifests', () => {
    const jsonBytes = Buffer.from(JSON.stringify({ '0': 'heart.png', '1': 'pron.mp3' }), 'utf-8');
    const jsonMap = parseAnkiMediaManifest(jsonBytes);
    expect(jsonMap.get('0')).toBe('heart.png');
    expect(jsonMap.get('1')).toBe('pron.mp3');

    const entry0 = Buffer.concat([encodeProtoString(1, 'skull.webp'), encodeProtoVarint(2, 1024)]);
    const entry1 = Buffer.concat([
      encodeProtoString(1, 'audio.ogg'),
      encodeProtoVarint(255, 7),
    ]);
    const manifestProto = Buffer.concat([encodeProtoBytes(1, entry0), encodeProtoBytes(1, entry1)]);
    const protoMap = parseAnkiMediaManifest(manifestProto);
    expect(protoMap.get('0')).toBe('skull.webp');
    expect(protoMap.get('7')).toBe('audio.ogg');
  });
});

describe('AnkiStore streaming .apkg import, SQLite storage & SRS', () => {
  it('imports a real .apkg package with Basic + Cloze cards + media, schedules, undoes, quizzes, and cleans up', async () => {
    const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'lumen-anki-test-'));
    try {
      // Build authentic Anki SQLite collection.anki21
      // eslint-disable-next-line @typescript-eslint/no-require-imports
      const { DatabaseSync } = require('node:sqlite') as {
        DatabaseSync: new (p: string) => {
          exec(s: string): void;
          prepare(s: string): { run(...a: unknown[]): unknown };
          close(): void;
        };
      };
      const ankiDbPath = path.join(tmpRoot, 'collection.anki21');
      const srcDb = new DatabaseSync(ankiDbPath);
      srcDb.exec(`
        CREATE TABLE col (id INTEGER PRIMARY KEY, crt INTEGER, models TEXT, decks TEXT);
        CREATE TABLE notes (id INTEGER PRIMARY KEY, mid INTEGER, tags TEXT, flds TEXT);
        CREATE TABLE cards (
          id INTEGER PRIMARY KEY, nid INTEGER, did INTEGER, ord INTEGER,
          type INTEGER, queue INTEGER, due INTEGER, ivl INTEGER,
          factor INTEGER, reps INTEGER, lapses INTEGER, flags INTEGER
        );
      `);
      const models = {
        '100': {
          id: 100,
          name: 'Basic',
          type: 0,
          css: '.card { font-size: 18px; }',
          flds: [
            { name: 'Front', ord: 0 },
            { name: 'Back', ord: 1 },
          ],
          tmpls: [
            { name: 'Card 1', ord: 0, qfmt: '{{Front}}', afmt: '{{FrontSide}}<hr id=answer>{{Back}}' },
          ],
        },
        '200': {
          id: 200,
          name: 'Cloze',
          type: 1,
          css: '',
          flds: [
            { name: 'Text', ord: 0 },
            { name: 'Extra', ord: 1 },
          ],
          tmpls: [
            { name: 'Cloze', ord: 0, qfmt: '{{cloze:Text}}', afmt: '{{cloze:Text}}<br>{{Extra}}' },
          ],
        },
      };
      const decks = {
        '10': { id: 10, name: 'Medicina::Anatomía', desc: 'Mazo de prueba' },
      };
      srcDb
        .prepare('INSERT INTO col (id, crt, models, decks) VALUES (1, ?, ?, ?)')
        .run(Math.floor(Date.now() / 1000) - 86400, JSON.stringify(models), JSON.stringify(decks));

      srcDb
        .prepare('INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)')
        .run(1001, 100, ' cardio ', '¿Dónde nace la arteria aorta? <img src="heart.png">[sound:beat.mp3]\x1fEn el ventrículo izquierdo');
      srcDb
        .prepare('INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)')
        .run(1002, 100, ' neuro ', '¿Cuántos pares craneales existen?\x1f12 pares craneales');
      srcDb
        .prepare('INSERT INTO notes (id, mid, tags, flds) VALUES (?, ?, ?, ?)')
        .run(1003, 200, ' fisiologia ', 'La fórmula de Einstein es {{c1::\\(E = mc^2\\)::energía}}\x1fRelatividad especial');

      srcDb
        .prepare(
          'INSERT INTO cards (id, nid, did, ord, type, queue, due, ivl, factor, reps, lapses, flags) VALUES (?, ?, 10, 0, 0, 0, 1, 0, 2500, 0, 0, 0)',
        )
        .run(5001, 1001);
      srcDb
        .prepare(
          'INSERT INTO cards (id, nid, did, ord, type, queue, due, ivl, factor, reps, lapses, flags) VALUES (?, ?, 10, 0, 0, 0, 2, 0, 2500, 0, 0, 1)',
        )
        .run(5002, 1002);
      srcDb
        .prepare(
          'INSERT INTO cards (id, nid, did, ord, type, queue, due, ivl, factor, reps, lapses, flags) VALUES (?, ?, 10, 0, 0, 0, 3, 0, 2500, 0, 0, 0)',
        )
        .run(5003, 1003);
      srcDb.close();

      const apkgPath = path.join(tmpRoot, 'Medicina.apkg');
      const zipBuf = buildStoredZip([
        { name: 'collection.anki21', data: fs.readFileSync(ankiDbPath) },
        { name: 'media', data: Buffer.from(JSON.stringify({ '0': 'heart.png', '1': 'beat.mp3' }), 'utf-8') },
        { name: '0', data: Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a]) },
        { name: '1', data: Buffer.from('ID3fake-mp3-data') },
      ]);
      fs.writeFileSync(apkgPath, zipBuf);

      const store = new AnkiStore(path.join(tmpRoot, 'store'));
      const stages: string[] = [];
      const imported = await store.importPackage(apkgPath, (p) => stages.push(p.stage));

      expect(imported.importedCards).toBe(3);
      expect(imported.importedMedia).toBe(2);
      expect(imported.deckCount).toBe(1);
      expect(stages).toContain('DONE');

      const decksList = store.listDecks();
      expect(decksList).toHaveLength(1);
      expect(decksList[0].shortName).toBe('Anatomía');
      expect(decksList[0].parentName).toBe('Medicina');
      expect(decksList[0].flaggedCount).toBe(1);

      // Media resolves from disk
      expect(store.resolveMediaFile(imported.importId, 'heart.png')).toBeTruthy();
      expect(store.resolveMediaFile(imported.importId, 'BEAT.MP3')).toBeTruthy();

      // Study queue + template rendering (Cloze, KaTeX, media URLs, sounds)
      const queue = store.getStudyQueue(decksList[0].id, 'SRS');
      expect(queue.cards).toHaveLength(3);

      const renderedBasic = renderAnkiCard(queue.cards[0]);
      expect(renderedBasic.frontAudios).toHaveLength(1);
      expect(renderedBasic.frontHtml).toContain('lumen-anki://media/');
      expect(renderedBasic.plainBackPreview).toContain('ventrículo izquierdo');

      const clozeCard = queue.cards.find((c) => c.isCloze)!;
      const renderedCloze = renderAnkiCard(clozeCard);
      expect(renderedCloze.frontHtml).toContain('[energía]');
      expect(renderedCloze.backHtml).toContain('katex');

      // Quiz choices
      const quiz = store.getQuizChoices(decksList[0].id, queue.cards[0].id, renderedBasic.plainBackPreview);
      expect(quiz.length).toBeGreaterThanOrEqual(2);
      expect(quiz.filter((c) => c.isCorrect)).toHaveLength(1);

      // Answer card + Undo
      const ans = store.answerCard(queue.cards[0].id, 4, 'SRS', 2200);
      expect(ans.card.state).toBe('REVIEW');
      expect(ans.card.intervalDays).toBe(4);
      expect(store.getStudyStats().studiedToday).toBe(1);

      expect(store.undoReview(queue.cards[0].id, ans.reviewId, ans.previousSnapshot)).toBe(true);
      expect(store.getStudyStats().studiedToday).toBe(0);

      // Paginated search
      const search = store.browseCards({ query: 'craneales' });
      expect(search.total).toBe(1);

      // Manual card creation (e.g. from PDF note)
      const manual = store.createManualCard({
        deckName: 'Apuntes PDF',
        front: '¿Qué es la mitosis?',
        back: 'División celular ecuacional',
        tags: ['pdf', 'biologia'],
      });
      expect(manual.deckName).toBe('Apuntes PDF');

      // Delete deck cleans up disk media directory
      const mediaDir = path.join(tmpRoot, 'store', 'media', imported.importId);
      expect(fs.existsSync(mediaDir)).toBe(true);
      store.deleteDeck(decksList[0].id);
      expect(fs.existsSync(mediaDir)).toBe(false);

      store.close();
    } finally {
      fs.rmSync(tmpRoot, { recursive: true, force: true });
    }
  });
});

describe('Anki scheduler & typing diff', () => {
  it('computes sensible SRS intervals across ratings', () => {
    const previews = previewCardIntervals({
      state: 'NEW',
      intervalDays: 0,
      easeFactor: 2.5,
      reps: 0,
      lapses: 0,
    });
    expect(previews.again).toBe('1 min');
    expect(previews.good).toBe('10 min');
    expect(previews.easy).toBe('4 días');

    const graduated = computeNextSchedule(
      { state: 'REVIEW', intervalDays: 10, easeFactor: 2.5, reps: 4, lapses: 0 },
      3,
    );
    expect(graduated.intervalDays).toBe(25);
  });

  it('produces character diff for {{type:...}} answers', () => {
    const exact = diffTypedAnswer('Mitocondria', 'mitocondria');
    expect(exact.exactMatch).toBe(true);
    expect(exact.similarityPercent).toBe(100);

    const partial = diffTypedAnswer('mitocondra', 'mitocondria');
    expect(partial.exactMatch).toBe(false);
    expect(partial.similarityPercent).toBeGreaterThan(80);
    expect(partial.segments.some((s) => s.status === 'missing' && s.text === 'i')).toBe(true);
  });
});

describe('Anki security hardening, nested Cloze, KaTeX inequalities & multi-Cloze creation (v2.5.1)', () => {
  it('sanitizes XSS vectors, preserves KaTeX < / > inequalities, and parses nested-brace Cloze', () => {
    const hostileCard = {
      id: 'c_sec',
      deckId: 'd_sec',
      importId: 'imp_sec',
      noteId: 'n_sec',
      ord: 0,
      deckName: 'Física',
      modelName: 'Cloze',
      templateName: 'Cloze',
      isCloze: true,
      css: '.card { color: red; } </style><script>alert("xss")</script>',
      qfmt: '{{cloze:Text}}',
      afmt: '{{cloze:Text}}<hr id=answer>{{Extra}}',
      fields: {
        Text:
          'Raíz: {{c1::\\(\\frac{1}{\\sqrt{2}}\\)::<b>pista</b>}} ' +
          '<img src="C++%25.png" onerror="alert(1)"onload=alert(2)> ' +
          '<a href="javascript:alert(3)">link</a><script>evil()</script>',
        Extra: 'Desigualdad: \\(a &lt; b \\text{ y } x &gt; 0\\) [sound:pron+1.mp3]',
      },
      fieldOrder: ['Text', 'Extra'],
      tags: [],
      state: 'NEW' as const,
      dueAt: 0,
      intervalDays: 0,
      easeFactor: 2.5,
      reps: 0,
      lapses: 0,
      flagged: false,
      suspended: false,
    };

    const rendered = renderAnkiCard(hostileCard);
    expect(rendered.frontHtml).not.toContain('<script');
    expect(rendered.frontHtml).not.toContain('onerror');
    expect(rendered.frontHtml).not.toContain('onload');
    expect(rendered.frontHtml).not.toContain('javascript:');
    expect(rendered.scopedCss).not.toContain('</style');
    // Escaped hint & nested LaTeX Cloze survived intact!
    expect(rendered.frontHtml).toContain('[&lt;b&gt;pista&lt;/b&gt;]');
    expect(rendered.backHtml).toContain('katex');
    // KaTeX inequalities a < b and x > 0 rendered cleanly
    expect(rendered.backHtml).toContain('&lt;');
    // Media URLs with '+' and '%' encoded cleanly once
    expect(rendered.frontHtml).toContain('lumen-anki://media/imp_sec/');
    expect(rendered.backAudios).toHaveLength(1);
    expect(rendered.backAudios[0].filename).toBe('pron+1.mp3');
  });

  it('generates all c1..cN Cloze cards and deduplicates identical manual cards', () => {
    const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'lumen-anki-multicloze-'));
    try {
      const store = new AnkiStore(tmpRoot);
      const first = store.createManualCard({
        deckName: 'Fisiología',
        front: 'El {{c1::sodio}} sale y el {{c2::potasio}} entra.',
        back: 'Bomba Na+/K+',
        isCloze: true,
      });
      expect(first.isCloze).toBe(true);
      const decks = store.listDecks();
      expect(decks[0].totalCards).toBe(2);

      // Creating identical manual card again deduplicates instead of duplicating
      const dup = store.createManualCard({
        deckName: 'Fisiología',
        front: 'El {{c1::sodio}} sale y el {{c2::potasio}} entra.',
        back: 'Bomba Na+/K+',
        isCloze: true,
      });
      expect(dup.id).toBe(first.id);
      expect(store.listDecks()[0].totalCards).toBe(2);

      // Media path traversal is strictly rejected
      expect(store.resolveMediaFile('../outside', 'secret.txt')).toBeNull();
      store.close();
    } finally {
      fs.rmSync(tmpRoot, { recursive: true, force: true });
    }
  });
});
