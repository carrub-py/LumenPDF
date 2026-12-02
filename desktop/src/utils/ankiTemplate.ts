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

export function buildMediaUrl(importId: string, filename: string): string {
  const clean = filename.trim().replace(/^\/+/, '');
  return `lumen-anki://media/${encodeURIComponent(importId)}/${encodeURIComponent(clean)}`;
}

export function stripHtmlToText(html: string): string {
  return html
    .replace(/\[sound:[^\]]+\]/gi, '')
    .replace(/<style[\s\S]*?<\/style>/gi, ' ')
    .replace(/<script[\s\S]*?<\/script>/gi, ' ')
    .replace(/<br\s*\/?>/gi, ' ')
    .replace(/<\/p>|<\/div>|<\/li>/gi, ' ')
    .replace(/<[^>]+>/g, '')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&amp;/gi, '&')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;/gi, "'")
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
  // Converts Anki Japanese syntax `漢字[かんじ]`
  return html.replace(/([^\s<>[\]]+)\[([^\]]+)\]/g, (_m, base: string, reading: string) => {
    if (mode === 'kana') return reading;
    if (mode === 'kanji') return base;
    return `<ruby>${base}<rt>${reading}</rt></ruby>`;
  });
}

function renderClozeField(
  rawHtml: string,
  targetClozeOrd: number,
  side: 'front' | 'back',
  clozeOnly = false,
): { html: string; matchedAnswers: string[] } {
  const targetNum = targetClozeOrd + 1;
  const matchedAnswers: string[] = [];
  const regex = /\{\{c(\d+)::([\s\S]*?)(?:::([\s\S]*?))?\}\}/gi;

  const replaced = rawHtml.replace(regex, (_match, numStr: string, answer: string, hint?: string) => {
    const num = Number.parseInt(numStr, 10);
    if (num === targetNum) {
      matchedAnswers.push(stripHtmlToText(answer));
      if (side === 'front') {
        const displayHint = hint && hint.trim() ? hint.trim() : '...';
        const encodedAns = escapeHtml(stripHtmlToText(answer));
        return `<span class="lumen-cloze lumen-cloze-hidden" data-cloze-answer="${encodedAns}" title="Clic para espiar">[${displayHint}]</span>`;
      }
      return `<span class="lumen-cloze lumen-cloze-revealed">${answer}</span>`;
    }
    return clozeOnly ? '' : answer;
  });

  if (clozeOnly && side === 'front' && matchedAnswers.length === 0) {
    return { html: '', matchedAnswers };
  }
  return { html: replaced, matchedAnswers };
}

function expandConditionals(
  template: string,
  fields: Record<string, string>,
  specials: Record<string, string>,
): string {
  let out = template;
  // Iterative expansion handles nested {{#A}}{{#B}}...{{/B}}{{/A}}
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
    const decoded = tex
      .replace(/&amp;/g, '&')
      .replace(/&lt;/g, '<')
      .replace(/&gt;/g, '>')
      .replace(/<br\s*\/?>/gi, '\n')
      .replace(/<[^>]+>/g, '')
      .trim();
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
  // Block math: \[ ... \], [$$]...[/$$], [latex]...[/latex]
  out = out.replace(/\\\[([\s\S]*?)\\\]/g, (_m, tex: string) => renderMath(tex, true));
  out = out.replace(/\[\$\$\]([\s\S]*?)\[\/\$\$\]/gi, (_m, tex: string) => renderMath(tex, true));
  out = out.replace(/\[latex\]([\s\S]*?)\[\/latex\]/gi, (_m, tex: string) => renderMath(tex, true));
  // Inline math: \( ... \), [$]...[/$]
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

  // 1. Replace [sound:filename.mp3] with clean inline audio trigger pills
  let out = html.replace(/\[sound:([^\]]+)\]/gi, (_m, rawName: string) => {
    const filename = rawName.trim();
    if (!filename) return '';
    const url = buildMediaUrl(importId, filename);
    if (!seenAudio.has(filename.toLowerCase())) {
      seenAudio.add(filename.toLowerCase());
      audiosOut.push({ filename, url });
    }
    return `<button type="button" class="lumen-audio-pill" data-audio-url="${escapeHtml(url)}" data-audio-name="${escapeHtml(filename)}">🔊 ${escapeHtml(filename)}</button>`;
  });

  // 2. Rewrite relative <img src="...">, <source src="...">, <audio src="...">, SVG <image href="...">
  const rewriteAttrUrl = (rawSrc: string): string => {
    const s = rawSrc.trim();
    if (
      !s ||
      s.startsWith('http://') ||
      s.startsWith('https://') ||
      s.startsWith('data:') ||
      s.startsWith('lumen-anki://') ||
      s.startsWith('#')
    ) {
      return s;
    }
    return buildMediaUrl(importId, s);
  };

  out = out.replace(
    /(\b(?:src|href|xlink:href)\s*=\s*)(["'])([^"']+)\2/gi,
    (_m, attr: string, quote: string, val: string) => {
      // Do not rewrite anchor href links to web pages or mailto
      if (/^href/i.test(attr) && (/^(mailto:|javascript:|#)/i.test(val.trim()) || /\.(html?)$/i.test(val.trim()))) {
        return `${attr}${quote}${val}${quote}`;
      }
      return `${attr}${quote}${rewriteAttrUrl(val)}${quote}`;
    },
  );

  // Also rewrite CSS url('foo.png') inside inline styles
  out = out.replace(/url\(\s*(['"]?)([^)'"]+)\1\s*\)/gi, (_m, q: string, val: string) => {
    return `url(${q}${rewriteAttrUrl(val)}${q})`;
  });

  return out;
}

function sanitizeCardHtml(html: string): string {
  return html
    .replace(/<script[\s\S]*?<\/script>/gi, '')
    .replace(/<iframe[\s\S]*?<\/iframe>/gi, '')
    .replace(/<object[\s\S]*?<\/object>/gi, '')
    .replace(/\son(?:load|error|mouseover|focus|blur|keydown|keyup)\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)/gi, '');
}

/**
 * Lightly scopes Anki notetype CSS inside `.anki-card-content` so deck stylesheets
 * style the flashcard beautifully without breaking LumenPDF's outer app layout.
 */
export function scopeAnkiCss(rawCss: string, importId: string): string {
  if (!rawCss || !rawCss.trim()) return '';
  let css = rawCss.replace(/@import[^;]+;/gi, '');
  // Rewrite url(...) references in CSS (custom fonts / background images)
  css = css.replace(/url\(\s*(['"]?)([^)'"]+)\1\s*\)/gi, (_m, q: string, val: string) => {
    const s = val.trim();
    if (!s || s.startsWith('http') || s.startsWith('data:') || s.startsWith('lumen-anki://')) {
      return `url(${q}${s}${q})`;
    }
    return `url(${q}${buildMediaUrl(importId, s)}${q})`;
  });

  // Replace top-level `.card`, `body`, `html` selectors with `.anki-card-content`
  css = css.replace(/(^|[}\s,])(html|body|\.card)(?=[\s{,:.\[#])/gi, '$1.anki-card-content');
  return css;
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

      // Split modifiers e.g. `type:cloze:Text`, `cloze:Text`, `hint:Extra`, `text:Front`, `furigana:Reading`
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
        // Typing input UI is rendered natively by React for full keyboard & diff interactivity
        return side === 'front'
          ? '<div class="lumen-type-placeholder"></div>'
          : '';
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
  const frontPrepared = renderLatexWithKatex(
    rewriteMediaAndSounds(sanitizeCardHtml(frontRaw), card.importId, frontAudios),
  );

  // Anki replaces {{FrontSide}} on the back without duplicating front sounds in the back audio bar
  const frontForBack = sanitizeCardHtml(frontRaw).replace(/\[sound:[^\]]+\]/gi, '');
  const backRaw = renderTemplate(card.afmt, 'back', frontForBack);
  const backPrepared = renderLatexWithKatex(
    rewriteMediaAndSounds(sanitizeCardHtml(backRaw), card.importId, backAudios),
  );

  // Plain-text previews for Browser & Quiz choices
  const firstField = card.fieldOrder[0] ? card.fields[card.fieldOrder[0]] ?? '' : '';
  const secondField = card.fieldOrder[1] ? card.fields[card.fieldOrder[1]] ?? '' : '';

  const plainFrontPreview =
    stripHtmlToText(frontPrepared) || stripHtmlToText(firstField) || '(Tarjeta visual / multimedia)';

  let plainBackPreview = '';
  if (card.isCloze) {
    const clozeRes = renderClozeField(firstField, card.ord, 'front', false);
    plainBackPreview = clozeRes.matchedAnswers.join(' · ') || stripHtmlToText(backPrepared);
  } else {
    // Prefer content after <hr id=answer> if present
    const hrSplit = backPrepared.split(/<hr[^>]*id=["']?answer["']?[^>]*>/i);
    const answerPart = hrSplit.length > 1 ? hrSplit.slice(1).join(' ') : secondField || backPrepared;
    plainBackPreview = stripHtmlToText(answerPart) || stripHtmlToText(secondField) || stripHtmlToText(backPrepared);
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

  // Guard LCS matrix size for very long answers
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

  // Merge adjacent segments with identical status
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
