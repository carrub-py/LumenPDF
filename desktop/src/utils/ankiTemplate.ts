import katex from 'katex';
import type { AnkiCardView, AnkiIntervalPreview } from '../types/anki';

export interface RenderedAnkiAudio {
  filename: string;
  url: string;
}

export interface RenderedAnkiCard {
  frontHtml: string;
  backHtml: string;
  frontAudios: RenderedAnkiAudio[];
  backAudios: RenderedAnkiAudio[];
  expectedTypeAnswer: string | null;
  plainFrontPreview: string;
  plainBackPreview: string;
  scopedCss: string;
}

export interface TypedDiffSegment {
  text: string;
  status: 'match' | 'extra' | 'missing';
}

export interface TypedDiffResult {
  segments: TypedDiffSegment[];
  exactMatch: boolean;
  similarityPercent: number;
}

const MINUTE_MS = 60 * 1000;
const DAY_MS = 24 * 60 * 60 * 1000;

function decodeHtmlEntities(s: string): string {
  return s
    .replace(/&nbsp;/gi, ' ')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&amp;/gi, '&');
}

function normalizeMediaFilename(raw: string): string {
  let clean = decodeHtmlEntities(raw).trim().replace(/^\.\//, '').replace(/^\/+/, '');
  if (/%[0-9A-Fa-f]{2}/.test(clean)) {
    try {
      clean = decodeURIComponent(clean);
    } catch {
      // Keep original if literal % (e.g. "50%_glucose.png")
    }
  }
  return clean;
}

export function buildMediaUrl(importId: string, filename: string): string {
  const clean = normalizeMediaFilename(filename);
  const segments = clean.split('/').map((seg) => encodeURIComponent(seg));
  return `lumen-anki://media/${encodeURIComponent(importId)}/${segments.join('/')}`;
}

export function stripHtmlToText(html: string): string {
  return decodeHtmlEntities(
    html
      .replace(/\[sound:[^\]]+\]/gi, '')
      .replace(/<style[\s\S]*?<\/style>/gi, ' ')
      .replace(/<script[\s\S]*?<\/script>/gi, ' ')
      .replace(/<br\s*\/?>/gi, ' ')
      .replace(/<\/p>|<\/div>|<\/li>/gi, ' ')
      .replace(/<\s*\/?[a-zA-Z][^>]*>/g, ''),
  )
    .replace(/\{\{c\d+::([\s\S]*?)(?:::(.*?))?\}\}/gi, '$1')
    .replace(/\s+/g, ' ')
    .trim();
}

function escapeHtml(s: string): string {
  return s
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function getFieldValue(fields: Record<string, string>, rawName: string): string {
  const key = rawName.trim();
  if (key in fields) return fields[key] ?? '';
  const lower = key.toLowerCase();
  for (const [k, v] of Object.entries(fields)) {
    if (k.toLowerCase() === lower) return v ?? '';
  }
  return '';
}

function renderFurigana(html: string, mode: 'furigana' | 'kana' | 'kanji'): string {
  // Converts Anki Japanese syntax `漢字[かんじ]`, ignoring `[sound:...]` / `[latex]` / `[$]` tags
  return html.replace(/([^\s<>[\]]+)\[([^\]]+)\]/g, (full, base: string, reading: string) => {
    const rTrim = reading.trim().toLowerCase();
    if (
      rTrim.startsWith('sound:') ||
      rTrim === 'latex' ||
      rTrim === '/latex' ||
      rTrim === '$' ||
      rTrim === '/$' ||
      rTrim === '$$' ||
      rTrim === '/$$'
    ) {
      return full;
    }
    if (mode === 'kana') return reading;
    if (mode === 'kanji') return base;
    return `<ruby>${base}<rt>${reading}</rt></ruby>`;
  });
}

/**
 * Balanced-brace Cloze parser so LaTeX expressions containing `}}` (such as
 * `{{c1::\(\frac{1}{\sqrt{2}}\)::raíz}}`) never truncate prematurely!
 */
export function renderClozeField(
  rawHtml: string,
  targetClozeOrd: number,
  side: 'front' | 'back',
  clozeOnly = false,
): { html: string; matchedAnswers: string[] } {
  const targetNum = targetClozeOrd + 1;
  const matchedAnswers: string[] = [];
  let out = '';
  let pos = 0;
  const headerRe = /\{\{c(\d+)::/gi;

  while (pos < rawHtml.length) {
    headerRe.lastIndex = pos;
    const match = headerRe.exec(rawHtml);
    if (!match) {
      out += rawHtml.slice(pos);
      break;
    }

    out += rawHtml.slice(pos, match.index);
    const num = Number.parseInt(match[1], 10);
    const bodyStart = match.index + match[0].length;

    // Scan forward tracking nested `{ ... }` depth until matching `}}`
    let depth = 0;
    let closeIdx = -1;
    let hintSepIdx = -1;
    let i = bodyStart;
    while (i < rawHtml.length) {
      if (rawHtml[i] === '{') {
        depth++;
        i++;
      } else if (rawHtml[i] === '}') {
        if (depth === 0 && rawHtml[i + 1] === '}') {
          closeIdx = i;
          break;
        }
        if (depth > 0) depth--;
        i++;
      } else if (depth === 0 && hintSepIdx === -1 && rawHtml[i] === ':' && rawHtml[i + 1] === ':') {
        hintSepIdx = i;
        i += 2;
      } else {
        i++;
      }
    }

    if (closeIdx === -1) {
      // Unclosed cloze tag; keep literal
      out += rawHtml.slice(match.index);
      break;
    }

    const answer =
      hintSepIdx !== -1 ? rawHtml.slice(bodyStart, hintSepIdx) : rawHtml.slice(bodyStart, closeIdx);
    const hint = hintSepIdx !== -1 ? rawHtml.slice(hintSepIdx + 2, closeIdx) : undefined;

    if (num === targetNum) {
      const plainAns = stripHtmlToText(answer);
      matchedAnswers.push(plainAns);
      if (side === 'front') {
        const displayHint = hint && hint.trim() ? escapeHtml(hint.trim()) : '...';
        const encodedAns = escapeHtml(plainAns);
        out += `<span class="lumen-cloze lumen-cloze-hidden" data-cloze-answer="${encodedAns}" title="Clic para espiar">[${displayHint}]</span>`;
      } else {
        out += `<span class="lumen-cloze lumen-cloze-revealed">${answer}</span>`;
      }
    } else if (!clozeOnly) {
      out += answer;
    }

    pos = closeIdx + 2;
  }

  if (clozeOnly && side === 'front' && matchedAnswers.length === 0) {
    return { html: '', matchedAnswers };
  }
  return { html: out, matchedAnswers };
}

function expandConditionals(
  template: string,
  fields: Record<string, string>,
  specials: Record<string, string>,
): string {
  let out = template;
  for (let pass = 0; pass < 8; pass++) {
    const prev = out;
    out = out.replace(
      /\{\{([#^])([^{}#/^]+?)\}\}([\s\S]*?)\{\{\/\2\}\}/g,
      (_match, kind: string, rawField: string, body: string) => {
        const key = rawField.trim();
        const val = key in specials ? specials[key] : getFieldValue(fields, key);
        const nonEmpty = stripHtmlToText(val).length > 0 || /<img|<svg|\[sound:/i.test(val);
        if (kind === '#') return nonEmpty ? body : '';
        return nonEmpty ? '' : body;
      },
    );
    if (out === prev) break;
  }
  return out;
}

function renderLatexWithKatex(html: string): string {
  const renderMath = (tex: string, displayMode: boolean): string => {
    // IMPORTANT: Strip real HTML tags BEFORE decoding `&lt;`/`&gt;` so inequalities like `0 < x < 1` survive!
    const cleanedTags = tex
      .replace(/<br\s*\/?>/gi, '\n')
      .replace(/<\s*\/?[a-zA-Z][^>]*>/g, '');
    const decoded = decodeHtmlEntities(cleanedTags).trim();
    if (!decoded) return '';
    try {
      return katex.renderToString(decoded, {
        displayMode,
        throwOnError: false,
        strict: false,
        trust: false,
      });
    } catch {
      return `<code>${escapeHtml(decoded)}</code>`;
    }
  };

  let out = html;
  out = out.replace(/\\\[([\s\S]*?)\\\]/g, (_m, tex: string) => renderMath(tex, true));
  out = out.replace(/\[\$\$\]([\s\S]*?)\[\/\$\$\]/gi, (_m, tex: string) => renderMath(tex, true));
  out = out.replace(/\[latex\]([\s\S]*?)\[\/latex\]/gi, (_m, tex: string) => renderMath(tex, true));
  out = out.replace(/\\\(([\s\S]*?)\\\)/g, (_m, tex: string) => renderMath(tex, false));
  out = out.replace(/\[\$\]([\s\S]*?)\[\/\$\]/gi, (_m, tex: string) => renderMath(tex, false));
  return out;
}

function rewriteMediaAndSounds(
  html: string,
  importId: string,
  audiosOut: RenderedAnkiAudio[],
): string {
  const seenAudio = new Set<string>(audiosOut.map((a) => a.filename.toLowerCase()));

  let out = html.replace(/\[sound:([^\]]+)\]/gi, (_m, rawName: string) => {
    const filename = normalizeMediaFilename(rawName);
    if (!filename) return '';
    const url = buildMediaUrl(importId, filename);
    if (!seenAudio.has(filename.toLowerCase())) {
      seenAudio.add(filename.toLowerCase());
      audiosOut.push({ filename, url });
    }
    return `<button type="button" class="lumen-audio-pill" data-audio-url="${escapeHtml(url)}" data-audio-name="${escapeHtml(filename)}">🔊 ${escapeHtml(filename)}</button>`;
  });

  const rewriteAttrUrl = (rawSrc: string): string => {
    const s = rawSrc.trim();
    if (!s) return '';
    const lower = decodeHtmlEntities(s).replace(/[\x00-\x20]+/g, '').toLowerCase();
    if (
      lower.startsWith('javascript:') ||
      lower.startsWith('vbscript:') ||
      lower.startsWith('file:') ||
      lower.startsWith('data:text/html')
    ) {
      return '#';
    }
    if (
      s.startsWith('http://') ||
      s.startsWith('https://') ||
      s.startsWith('data:') ||
      s.startsWith('lumen-anki://') ||
      s.startsWith('mailto:') ||
      s.startsWith('#')
    ) {
      return s;
    }
    return buildMediaUrl(importId, s);
  };

  out = out.replace(
    /(\b(?:src|href|xlink:href)\s*=\s*)(["'])([^"']+)\2/gi,
    (_m, attr: string, quote: string, val: string) => {
      if (/^href/i.test(attr) && /\.(html?)$/i.test(val.trim())) {
        return `${attr}${quote}${val}${quote}`;
      }
      return `${attr}${quote}${rewriteAttrUrl(val)}${quote}`;
    },
  );

  out = out.replace(/url\(\s*(['"]?)([^)'"]+)\1\s*\)/gi, (_m, q: string, val: string) => {
    return `url(${q}${rewriteAttrUrl(val)}${q})`;
  });

  return out;
}

const FORBIDDEN_ELEMENTS = new Set([
  'script',
  'iframe',
  'object',
  'embed',
  'applet',
  'form',
  'base',
  'meta',
  'link',
]);

const URL_ATTRS = new Set(['href', 'src', 'xlink:href', 'action', 'formaction', 'poster', 'data']);

function sanitizeTagAttributes(rawAttrs: string): string {
  const cleaned: string[] = [];
  let i = 0;
  const n = rawAttrs.length;

  while (i < n) {
    while (i < n && /[\s/]/.test(rawAttrs[i])) i++;
    if (i >= n) break;

    const nameStart = i;
    while (i < n && !/[\s=/>"']/.test(rawAttrs[i])) i++;
    const rawName = rawAttrs.slice(nameStart, i);
    if (!rawName) {
      i++;
      continue;
    }
    const nameLower = rawName.toLowerCase();

    while (i < n && /\s/.test(rawAttrs[i])) i++;
    let value = '';
    let hasValue = false;
    if (i < n && rawAttrs[i] === '=') {
      hasValue = true;
      i++;
      while (i < n && /\s/.test(rawAttrs[i])) i++;
      if (i < n && (rawAttrs[i] === '"' || rawAttrs[i] === "'")) {
        const quote = rawAttrs[i++];
        const valStart = i;
        while (i < n && rawAttrs[i] !== quote) i++;
        value = rawAttrs.slice(valStart, i);
        if (i < n && rawAttrs[i] === quote) i++;
      } else {
        const valStart = i;
        while (i < n && !/[\s>]/.test(rawAttrs[i])) i++;
        value = rawAttrs.slice(valStart, i);
      }
    }

    // Block ALL inline event handlers (`onclick`, `onerror`, `ontoggle`, `onanimationstart`, `onbegin`, ...)
    if (nameLower.startsWith('on') || nameLower === 'srcdoc' || nameLower === 'formaction') {
      continue;
    }

    if (hasValue && URL_ATTRS.has(nameLower)) {
      const probe = decodeHtmlEntities(value).replace(/[\x00-\x20]+/g, '').toLowerCase();
      if (
        probe.startsWith('javascript:') ||
        probe.startsWith('vbscript:') ||
        probe.startsWith('file:') ||
        probe.startsWith('data:text/html')
      ) {
        continue;
      }
    }

    if (hasValue && nameLower === 'style') {
      if (/expression\s*\(|javascript\s*:/i.test(decodeHtmlEntities(value))) {
        continue;
      }
    }

    if (hasValue) {
      cleaned.push(`${rawName}="${escapeHtml(decodeHtmlEntities(value))}"`);
    } else {
      cleaned.push(rawName);
    }
  }

  return cleaned.length > 0 ? ` ${cleaned.join(' ')}` : '';
}

/**
 * Strict tokenizer-based HTML sanitizer that runs identically in Electron and Node (Vitest).
 * Blocks all `<script>`, `<iframe>`, `<object>`, `<embed>`, `<meta>`, `on*` event attributes
 * (even without whitespace separators like `<img src="x"onerror="...">`), and `javascript:` URLs.
 */
export function sanitizeCardHtml(html: string): string {
  // First strip paired container blocks for forbidden elements
  let src = html
    .replace(/<script\b[\s\S]*?<\/script\s*>/gi, '')
    .replace(/<iframe\b[\s\S]*?<\/iframe\s*>/gi, '')
    .replace(/<object\b[\s\S]*?<\/object\s*>/gi, '')
    .replace(/<applet\b[\s\S]*?<\/applet\s*>/gi, '')
    .replace(/<style\b[^>]*>([\s\S]*?)<\/style\s*>/gi, (_m, cssBody: string) => {
      const safeCss = cssBody
        .replace(/<\/style/gi, '')
        .replace(/@import[^;]+;/gi, '')
        .replace(/expression\s*\(/gi, '');
      return `<style>${safeCss}</style>`;
    });

  let out = '';
  let i = 0;
  const n = src.length;

  while (i < n) {
    const lt = src.indexOf('<', i);
    if (lt === -1) {
      out += src.slice(i);
      break;
    }
    out += src.slice(i, lt);

    // HTML comments
    if (src.startsWith('<!--', lt)) {
      const endComment = src.indexOf('-->', lt + 4);
      i = endComment === -1 ? n : endComment + 3;
      continue;
    }

    // Find closing `>` while respecting quoted attribute strings
    let gt = lt + 1;
    let quote: string | null = null;
    while (gt < n) {
      const ch = src[gt];
      if (quote) {
        if (ch === quote) quote = null;
      } else if (ch === '"' || ch === "'") {
        quote = ch;
      } else if (ch === '>') {
        break;
      }
      gt++;
    }

    if (gt >= n) {
      // Unclosed `<` at end of text — escape it safely
      out += '&lt;' + escapeHtml(src.slice(lt + 1));
      break;
    }

    const inner = src.slice(lt + 1, gt).trim();
    i = gt + 1;

    if (!inner) continue;
    const isClosing = inner.startsWith('/');
    const body = isClosing ? inner.slice(1).trim() : inner;
    const selfClosing = !isClosing && body.endsWith('/');
    const tagMatch = /^([a-zA-Z][a-zA-Z0-9:-]*)/.exec(body);
    if (!tagMatch) {
      out += `&lt;${escapeHtml(inner)}&gt;`;
      continue;
    }

    const tagName = tagMatch[1];
    const tagLower = tagName.toLowerCase();
    if (FORBIDDEN_ELEMENTS.has(tagLower)) {
      continue;
    }

    if (isClosing) {
      out += `</${tagName}>`;
    } else {
      const rawAttrs = selfClosing
        ? body.slice(tagName.length, -1)
        : body.slice(tagName.length);
      const safeAttrs = sanitizeTagAttributes(rawAttrs);
      out += `<${tagName}${safeAttrs}${selfClosing ? ' /' : ''}>`;
    }
  }

  return out;
}

/**
 * Isolates Anki notetype CSS strictly inside `.anki-card-content` using CSS `@scope`
 * (natively supported in Electron 35 / Chromium 134) so deck `:root`, `*`, `button`, or `table`
 * rules never leak into LumenPDF's UI!
 */
export function scopeAnkiCss(rawCss: string, importId: string): string {
  if (!rawCss || !rawCss.trim()) return '';
  let css = rawCss
    .replace(/<\/style/gi, '')
    .replace(/@import[^;]+;/gi, '')
    .replace(/expression\s*\(/gi, '');

  css = css.replace(/url\(\s*(['"]?)([^)'"]+)\1\s*\)/gi, (_m, q: string, val: string) => {
    const s = val.trim();
    if (!s || s.startsWith('http') || s.startsWith('data:') || s.startsWith('lumen-anki://')) {
      return `url(${q}${s}${q})`;
    }
    return `url(${q}${buildMediaUrl(importId, s)}${q})`;
  });

  css = css.replace(/(^|[}\s,])(:root|html|body|\.card)(?=[\s{,:.\[#])/gi, '$1:scope');
  return `@scope (.anki-card-content) {\n${css}\n}`;
}

export function renderAnkiCard(card: AnkiCardView): RenderedAnkiCard {
  const shortDeck = card.deckName.split('::').pop()?.trim() || card.deckName;
  const specials: Record<string, string> = {
    Tags: card.tags.join(' '),
    Deck: card.deckName,
    Subdeck: shortDeck,
    Type: card.modelName,
    Card: card.templateName,
  };

  let expectedTypeAnswer: string | null = null;

  const renderTemplate = (
    rawTpl: string,
    side: 'front' | 'back',
    frontSideRendered?: string,
  ): string => {
    let tpl = expandConditionals(rawTpl, card.fields, specials);

    tpl = tpl.replace(/\{\{([^{}]+)\}\}/g, (_match, rawExpr: string) => {
      const expr = rawExpr.trim();
      if (!expr) return '';
      if (expr === 'FrontSide') {
        return frontSideRendered ?? '';
      }
      if (expr in specials) {
        return escapeHtml(specials[expr]);
      }

      const parts = expr.split(':');
      const fieldName = parts[parts.length - 1].trim();
      const modifiers = parts.slice(0, -1).map((m) => m.trim().toLowerCase());
      let val = getFieldValue(card.fields, fieldName);

      if (modifiers.includes('type')) {
        if (modifiers.includes('cloze')) {
          const clozeRes = renderClozeField(val, card.ord, side, true);
          if (clozeRes.matchedAnswers.length > 0) {
            expectedTypeAnswer = clozeRes.matchedAnswers.join(' ');
          }
        } else {
          expectedTypeAnswer = stripHtmlToText(val);
        }
        return side === 'front' ? '<div class="lumen-type-placeholder"></div>' : '';
      }

      if (modifiers.includes('cloze') || modifiers.includes('cloze-only')) {
        const res = renderClozeField(val, card.ord, side, modifiers.includes('cloze-only'));
        val = res.html;
      } else if (card.isCloze && /\{\{c\d+::/i.test(val)) {
        val = renderClozeField(val, card.ord, side, false).html;
      }

      if (modifiers.includes('text')) {
        val = escapeHtml(stripHtmlToText(val));
      }
      if (modifiers.includes('furigana')) {
        val = renderFurigana(val, 'furigana');
      } else if (modifiers.includes('kana')) {
        val = renderFurigana(val, 'kana');
      } else if (modifiers.includes('kanji')) {
        val = renderFurigana(val, 'kanji');
      }

      if (modifiers.includes('hint')) {
        if (!stripHtmlToText(val) && !/<img|<svg|\[sound:/i.test(val)) return '';
        return `<details class="lumen-hint-box"><summary>💡 Ver pista: ${escapeHtml(fieldName)}</summary><div class="lumen-hint-body">${val}</div></details>`;
      }

      return val;
    });

    return tpl;
  };

  const frontAudios: RenderedAnkiAudio[] = [];
  const backAudios: RenderedAnkiAudio[] = [];

  const frontRaw = renderTemplate(card.qfmt, 'front');
  const frontPrepared = sanitizeCardHtml(
    renderLatexWithKatex(rewriteMediaAndSounds(frontRaw, card.importId, frontAudios)),
  );

  const frontForBack = frontRaw.replace(/\[sound:[^\]]+\]/gi, '');
  const backRaw = renderTemplate(card.afmt, 'back', frontForBack);
  const backPrepared = sanitizeCardHtml(
    renderLatexWithKatex(rewriteMediaAndSounds(backRaw, card.importId, backAudios)),
  );

  const firstField = card.fieldOrder[0] ? card.fields[card.fieldOrder[0]] ?? '' : '';
  const secondField = card.fieldOrder[1] ? card.fields[card.fieldOrder[1]] ?? '' : '';

  const plainFrontPreview =
    stripHtmlToText(frontPrepared) || stripHtmlToText(firstField) || '(Tarjeta visual / multimedia)';

  let plainBackPreview = '';
  if (card.isCloze) {
    const clozeRes = renderClozeField(firstField, card.ord, 'front', false);
    plainBackPreview = clozeRes.matchedAnswers.join(' · ') || stripHtmlToText(backPrepared);
  } else {
    const hrSplit = backPrepared.split(/<hr[^>]*id=["']?answer["']?[^>]*>/i);
    const answerPart = hrSplit.length > 1 ? hrSplit.slice(1).join(' ') : secondField || backPrepared;
    plainBackPreview =
      stripHtmlToText(answerPart) || stripHtmlToText(secondField) || stripHtmlToText(backPrepared);
  }

  return {
    frontHtml: frontPrepared,
    backHtml: backPrepared,
    frontAudios,
    backAudios,
    expectedTypeAnswer,
    plainFrontPreview: plainFrontPreview.slice(0, 220),
    plainBackPreview: plainBackPreview.slice(0, 220),
    scopedCss: scopeAnkiCss(card.css, card.importId),
  };
}

/**
 * Character-by-character diff for Anki `{{type:...}}` answer verification.
 */
export function diffTypedAnswer(typedRaw: string, expectedRaw: string): TypedDiffResult {
  const typed = typedRaw.trim();
  const expected = expectedRaw.trim();
  if (!expected) {
    return { segments: [], exactMatch: true, similarityPercent: 100 };
  }
  if (typed.toLowerCase() === expected.toLowerCase()) {
    return {
      segments: [{ text: expected, status: 'match' }],
      exactMatch: true,
      similarityPercent: 100,
    };
  }

  const a = Array.from(typed);
  const b = Array.from(expected);
  const n = a.length;
  const m = b.length;

  if (n * m > 40000) {
    return {
      segments: [
        ...(typed ? [{ text: typed, status: 'extra' as const }] : []),
        { text: expected, status: 'missing' as const },
      ],
      exactMatch: false,
      similarityPercent: 0,
    };
  }

  const dp: number[][] = Array.from({ length: n + 1 }, () => new Array<number>(m + 1).fill(0));
  for (let i = n - 1; i >= 0; i--) {
    for (let j = m - 1; j >= 0; j--) {
      if (a[i].toLowerCase() === b[j].toLowerCase()) {
        dp[i][j] = dp[i + 1][j + 1] + 1;
      } else {
        dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
      }
    }
  }

  const rawSegs: TypedDiffSegment[] = [];
  let i = 0;
  let j = 0;
  let matchedChars = 0;
  while (i < n && j < m) {
    if (a[i].toLowerCase() === b[j].toLowerCase()) {
      rawSegs.push({ text: b[j], status: 'match' });
      matchedChars++;
      i++;
      j++;
    } else if (dp[i + 1][j] >= dp[i][j + 1]) {
      rawSegs.push({ text: a[i], status: 'extra' });
      i++;
    } else {
      rawSegs.push({ text: b[j], status: 'missing' });
      j++;
    }
  }
  while (i < n) rawSegs.push({ text: a[i++], status: 'extra' });
  while (j < m) rawSegs.push({ text: b[j++], status: 'missing' });

  const merged: TypedDiffSegment[] = [];
  for (const seg of rawSegs) {
    const last = merged[merged.length - 1];
    if (last && last.status === seg.status) {
      last.text += seg.text;
    } else {
      merged.push({ ...seg });
    }
  }

  const denom = Math.max(n, m, 1);
  return {
    segments: merged,
    exactMatch: false,
    similarityPercent: Math.round((matchedChars / denom) * 100),
  };
}

function fmtInterval(ms: number): string {
  const mins = Math.max(1, Math.round(ms / MINUTE_MS));
  if (mins < 60) return `${mins} min`;
  const hours = mins / 60;
  if (hours < 24) return `${Math.round(hours)} h`;
  const days = ms / DAY_MS;
  if (days < 1.5) return '1 día';
  if (days < 30) return `${Math.round(days)} días`;
  const months = days / 30;
  if (months < 12) return `${months >= 10 ? Math.round(months) : months.toFixed(1).replace('.', ',')} mes${months >= 1.5 ? 'es' : ''}`;
  const years = days / 365;
  return `${years.toFixed(1).replace('.', ',')} año${years >= 1.5 ? 's' : ''}`;
}

export function previewIntervalsForCard(card: AnkiCardView): AnkiIntervalPreview {
  const ease = Math.max(1.3, card.easeFactor || 2.5);
  const ivl = Math.max(1, card.intervalDays || 1);

  if (card.state === 'NEW' || card.state === 'LEARNING' || card.state === 'RELEARNING') {
    const hardMs = (card.state === 'NEW' ? 6 : 10) * MINUTE_MS;
    const goodMs =
      card.state === 'NEW'
        ? 10 * MINUTE_MS
        : Math.max(1, Math.round(card.state === 'RELEARNING' ? card.intervalDays || 1 : 1)) * DAY_MS;
    const easyDays =
      card.state === 'RELEARNING' ? Math.max(2, Math.round((card.intervalDays || 1) * 1.5)) : 4;
    return {
      again: fmtInterval(1 * MINUTE_MS),
      hard: fmtInterval(hardMs),
      good: fmtInterval(goodMs),
      easy: fmtInterval(easyDays * DAY_MS),
    };
  }

  const hardDays = Math.max(ivl + 1, Math.round(ivl * 1.2));
  const goodDays = Math.max(ivl + 1, Math.round(ivl * ease));
  const easyDays = Math.max(ivl + 2, Math.round(ivl * Math.min(3.5, ease + 0.15) * 1.3));
  return {
    again: fmtInterval(10 * MINUTE_MS),
    hard: fmtInterval(hardDays * DAY_MS),
    good: fmtInterval(goodDays * DAY_MS),
    easy: fmtInterval(easyDays * DAY_MS),
  };
}
