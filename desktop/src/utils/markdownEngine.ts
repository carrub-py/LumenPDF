import katex from 'katex';

export interface MarkdownHeading {
  index: number;
  level: number; // 1..6
  text: string;
  id: string;
  line: number;
}

export interface MarkdownFrontmatter {
  title?: string;
  author?: string;
  date?: string;
  tags: string[];
  extra: Record<string, string>;
}

export interface ParsedMarkdownDocument {
  html: string;
  headings: MarkdownHeading[];
  frontmatter: MarkdownFrontmatter;
  plainText: string;
  sectionsPlainText: string[];
  wordCount: number;
  estimatedReadMinutes: number;
  virtualPageCount: number;
}

export interface ExtractedMarkdownCard {
  front: string;
  back: string;
  tags: string[];
  isCloze: boolean;
  sourceSection: string;
}

const ALERT_META: Record<
  string,
  { label: string; kindClass: string }
> = {
  NOTE: { label: 'Nota', kindClass: 'md-alert-note' },
  TIP: { label: 'Consejo', kindClass: 'md-alert-tip' },
  IMPORTANT: { label: 'Importante', kindClass: 'md-alert-important' },
  WARNING: { label: 'Atención', kindClass: 'md-alert-warning' },
  CAUTION: { label: 'Precaución', kindClass: 'md-alert-caution' },
};

const CODE_KEYWORDS = new Set([
  'abstract', 'as', 'async', 'await', ' boolean', 'break', 'case', 'catch', 'class', 'const',
  'continue', 'data', 'def', 'default', 'delete', 'do', 'elif', 'else', 'enum', 'export',
  'extends', 'false', 'final', 'finally', 'fn', 'for', 'from', 'fun', 'function', 'if',
  'implements', 'import', 'in', 'inline', 'interface', 'internal', 'is', 'let', 'match',
  'mut', 'namespace', 'new', 'none', 'null', 'object', 'open', 'override', 'package',
  'private', 'protected', 'pub', 'public', 'raise', 'readonly', 'return', 'sealed', 'select',
  'self', 'static', 'struct', 'super', 'suspend', 'switch', 'then', 'this', 'throw', 'true',
  'try', 'type', 'typeof', 'undefined', 'use', 'val', 'var', 'void', 'when', 'where', 'while',
  'with', 'yield', 'SELECT', 'FROM', 'WHERE', 'INSERT', 'INTO', 'UPDATE', 'DELETE', 'JOIN',
  'LEFT', 'INNER', 'GROUP', 'BY', 'ORDER', 'LIMIT', 'CREATE', 'TABLE', 'AND', 'OR', 'NOT',
]);

export function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function slugifyHeading(text: string, index: number): string {
  const base = text
    .toLowerCase()
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 48);
  return base ? `md-h-${index}-${base}` : `md-h-${index}`;
}

export function extractFrontmatter(rawMarkdown: string): {
  frontmatter: MarkdownFrontmatter;
  body: string;
} {
  const normalized = rawMarkdown.replace(/^\uFEFF/, '').replace(/\r\n/g, '\n');
  const fm: MarkdownFrontmatter = { tags: [], extra: {} };
  if (!normalized.startsWith('---\n')) {
    return { frontmatter: fm, body: normalized };
  }
  const endIdx = normalized.indexOf('\n---\n', 4);
  const altEnd = endIdx < 0 && normalized.endsWith('\n---') ? normalized.length - 4 : endIdx;
  if (altEnd < 0 || altEnd > 4000) {
    return { frontmatter: fm, body: normalized };
  }

  const block = normalized.slice(4, altEnd);
  for (const line of block.split('\n')) {
    const colon = line.indexOf(':');
    if (colon <= 0) continue;
    const key = line.slice(0, colon).trim().toLowerCase();
    const val = line
      .slice(colon + 1)
      .trim()
      .replace(/^["']|["']$/g, '');
    if (!val) continue;
    if (key === 'title' || key === 'titulo' || key === 'título') fm.title = val;
    else if (key === 'author' || key === 'autor') fm.author = val;
    else if (key === 'date' || key === 'fecha') fm.date = val;
    else if (key === 'tags' || key === 'etiquetas') {
      fm.tags = val
        .replace(/^\[|\]$/g, '')
        .split(/[,;]/)
        .map((t) => t.trim().replace(/^["']|["']$/g, ''))
        .filter(Boolean);
    } else {
      fm.extra[key] = val;
    }
  }

  const body = normalized.slice(altEnd + 4).replace(/^\n+/, '');
  return { frontmatter: fm, body };
}

/**
 * Lightweight, zero-XSS token syntax highlighter for fenced code blocks.
 */
export function highlightCodeTokens(code: string, lang: string): string {
  const cleanLang = lang.trim().toLowerCase();
  if (!cleanLang || cleanLang === 'text' || cleanLang === 'txt' || cleanLang === 'plaintext') {
    return escapeHtml(code);
  }
  const tokenRegex =
    /(\/\/[^\n]*|#[^\n]*|\/\*[\s\S]*?\*\/)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|`(?:\\.|[^`\\])*`)|\b(0x[0-9a-fA-F]+|\d+(?:\.\d+)?)\b|\b([A-Za-z_][A-Za-z0-9_]*)\b/g;

  let out = '';
  let lastIdx = 0;
  let match: RegExpExecArray | null;
  while ((match = tokenRegex.exec(code)) !== null) {
    if (match.index > lastIdx) {
      out += escapeHtml(code.slice(lastIdx, match.index));
    }
    const [full, comment, str, num, ident] = match;
    if (comment !== undefined) {
      out += `<span class="md-tok-comment">${escapeHtml(comment)}</span>`;
    } else if (str !== undefined) {
      out += `<span class="md-tok-string">${escapeHtml(str)}</span>`;
    } else if (num !== undefined) {
      out += `<span class="md-tok-number">${escapeHtml(num)}</span>`;
    } else if (ident !== undefined) {
      if (CODE_KEYWORDS.has(ident)) {
        out += `<span class="md-tok-keyword">${escapeHtml(ident)}</span>`;
      } else if (/^[A-Z][A-Za-z0-9_]*$/.test(ident)) {
        out += `<span class="md-tok-type">${escapeHtml(ident)}</span>`;
      } else {
        out += escapeHtml(ident);
      }
    } else {
      out += escapeHtml(full);
    }
    lastIdx = match.index + full.length;
  }
  if (lastIdx < code.length) {
    out += escapeHtml(code.slice(lastIdx));
  }
  return out;
}

function renderKatexSafe(tex: string, displayMode: boolean): string {
  const trimmed = tex.trim();
  if (!trimmed) return '';
  try {
    return katex.renderToString(trimmed, {
      displayMode,
      throwOnError: false,
      strict: 'ignore',
      trust: false,
    });
  } catch {
    return `<code class="md-math-fallback">${escapeHtml(trimmed)}</code>`;
  }
}

function sanitizeHref(rawUrl: string): string | null {
  const u = rawUrl.trim();
  if (!u) return null;
  if (u.startsWith('#')) return u;
  const lower = u.toLowerCase();
  if (
    lower.startsWith('javascript:') ||
    lower.startsWith('vbscript:') ||
    lower.startsWith('data:text/html') ||
    lower.startsWith('file:')
  ) {
    return null;
  }
  if (
    lower.startsWith('https://') ||
    lower.startsWith('http://') ||
    lower.startsWith('mailto:')
  ) {
    return u;
  }
  return u;
}

function renderInlineMarkdown(text: string): string {
  const placeholders: string[] = [];
  const stash = (renderedHtml: string): string => {
    const id = `\u0000MDPH_${placeholders.length}\u0000`;
    placeholders.push(renderedHtml);
    return id;
  };

  // 1. Protect inline code spans first (`...` or ``...``)
  let s = text.replace(/(`+)([^`]|[^`][\s\S]*?[^`])\1(?!`)/g, (_m, _ticks: string, code: string) => {
    return stash(`<code class="md-inline-code">${escapeHtml(code.trim())}</code>`);
  });

  // 2. Display math inside inline context ($$...$$ or \[...\])
  s = s.replace(/\$\$([\s\S]+?)\$\$/g, (_m, tex: string) =>
    stash(`<span class="md-math-block">${renderKatexSafe(tex, true)}</span>`),
  );
  s = s.replace(/\\\[([\s\S]+?)\\\]/g, (_m, tex: string) =>
    stash(`<span class="md-math-block">${renderKatexSafe(tex, true)}</span>`),
  );

  // 3. Inline math: \(...\) and $...$ (ignoring currency like "$100 and $200" or escaped \$)
  s = s.replace(/\\\(([\s\S]+?)\\\)/g, (_m, tex: string) =>
    stash(`<span class="md-math-inline">${renderKatexSafe(tex, false)}</span>`),
  );
  s = s.replace(/\\\$/g, () => stash('$'));
  s = s.replace(/(^|[^$\\])\$(?!\s)([^$\n]+?)(?<!\s)\$(?!\d)/g, (_m, prefix: string, tex: string) => {
    // Avoid false positive when tex is purely digits/punctuation like "$100"
    if (/^\d+(?:[.,]\d+)?$/.test(tex.trim())) {
      return `${prefix}$${tex}$`;
    }
    return `${prefix}${stash(`<span class="md-math-inline">${renderKatexSafe(tex, false)}</span>`)}`;
  });

  // 4. Escape raw HTML so untrusted .md files can never execute XSS
  s = escapeHtml(s);

  // 5. Images ![alt](url "title")
  s = s.replace(
    /!\[([^\]]*)\]\(([^)\s]+)(?:\s+&quot;([^&]*)&quot;)?\)/g,
    (_m, alt: string, rawSrc: string, title?: string) => {
      const safe = sanitizeHref(rawSrc);
      if (!safe) return '';
      const titleAttr = title ? ` title="${title}"` : '';
      return stash(
        `<img class="md-img" src="${safe}" alt="${alt}" loading="lazy"${titleAttr} />`,
      );
    },
  );

  // 6. Links [label](url "title")
  s = s.replace(
    /\[([^\]]+)\]\(([^)\s]+)(?:\s+&quot;([^&]*)&quot;)?\)/g,
    (_m, label: string, rawHref: string, title?: string) => {
      const safe = sanitizeHref(rawHref);
      if (!safe) return label;
      const titleAttr = title ? ` title="${title}"` : '';
      const isAnchor = safe.startsWith('#');
      return stash(
        `<a class="md-link" href="${safe}"${isAnchor ? '' : ' data-external="1"'}${titleAttr}>${label}</a>`,
      );
    },
  );

  // 7. Auto-link bare https:// URLs
  s = s.replace(/(^|[\s(])(https?:\/\/[^\s<)]+)/g, (_m, pre: string, url: string) => {
    return `${pre}${stash(`<a class="md-link" href="${url}" data-external="1">${url}</a>`)}`;
  });

  // 8. Interactive Cloze preview inside Markdown (`{{c1::answer::hint}}` or `{{c1::answer}}`)
  s = s.replace(
    /\{\{c\d+::([\s\S]*?)(?:::([\s\S]*?))?\}\}/gi,
    (_m, ans: string, hint?: string) => {
      const label = hint?.trim() ? `[${hint.trim()}]` : ans;
      return `<mark class="md-cloze-pill" title="Hueco Cloze para Anki">${label}</mark>`;
    },
  );

  // 9. Bold, italic, strikethrough, ==highlight==
  s = s.replace(/==([^=\n]+)==/g, '<mark class="md-highlight">$1</mark>');
  s = s.replace(/\*\*\*([^*\n]+)\*\*\*/g, '<strong><em>$1</em></strong>');
  s = s.replace(/\*\*([^*\n]+)\*\*/g, '<strong>$1</strong>');
  s = s.replace(/__([^_\n]+)__/g, '<strong>$1</strong>');
  s = s.replace(/(^|[^*])\*([^*\n]+)\*(?!\*)/g, '$1<em>$2</em>');
  s = s.replace(/(^|[^A-Za-z0-9_])_([^_\n]+)_(?![A-Za-z0-9_])/g, '$1<em>$2</em>');
  s = s.replace(/~~([^~\n]+)~~/g, '<del>$1</del>');

  // Restore stashed tokens (run twice in case links contained inline code/math)
  for (let pass = 0; pass < 2; pass++) {
    s = s.replace(/\u0000MDPH_(\d+)\u0000/g, (_m, idxStr: string) => {
      return placeholders[Number(idxStr)] ?? '';
    });
  }

  return s;
}

function splitTableCells(line: string): string[] {
  let trimmed = line.trim();
  if (trimmed.startsWith('|')) trimmed = trimmed.slice(1);
  if (trimmed.endsWith('|') && !trimmed.endsWith('\\|')) trimmed = trimmed.slice(0, -1);
  const cells: string[] = [];
  let cur = '';
  for (let i = 0; i < trimmed.length; i++) {
    if (trimmed[i] === '\\' && trimmed[i + 1] === '|') {
      cur += '|';
      i++;
    } else if (trimmed[i] === '|') {
      cells.push(cur.trim());
      cur = '';
    } else {
      cur += trimmed[i];
    }
  }
  cells.push(cur.trim());
  return cells;
}

function isTableSeparatorLine(line: string): boolean {
  const trimmed = line.trim();
  if (!trimmed.includes('|') && !trimmed.includes('-')) return false;
  const cells = splitTableCells(trimmed);
  return cells.length >= 1 && cells.every((c) => /^:?-{3,}:?$/.test(c));
}

function stripMarkdownSyntaxToText(md: string): string {
  return md
    .replace(/```[\s\S]*?```/g, (block) => block.replace(/```\w*\n?/g, ' '))
    .replace(/\$\$([\s\S]+?)\$\$/g, ' $1 ')
    .replace(/\{\{c\d+::([\s\S]*?)(?:::[\s\S]*?)?\}\}/gi, '$1')
    .replace(/!\[([^\]]*)\]\([^)]+\)/g, '$1')
    .replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
    .replace(/^#{1,6}\s+/gm, '')
    .replace(/^>\s*(\[!(?:NOTE|TIP|IMPORTANT|WARNING|CAUTION)\])?/gim, '')
    .replace(/[*_~`==]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
}

/**
 * Parses GFM Markdown into themed, sanitized HTML + structured TOC headings + TTS sections.
 */
export function parseMarkdownDocument(rawMarkdown: string): ParsedMarkdownDocument {
  const { frontmatter, body } = extractFrontmatter(rawMarkdown);
  const lines = body.split('\n');
  const htmlParts: string[] = [];
  const headings: MarkdownHeading[] = [];
  const sectionsRaw: string[] = [];
  let currentSectionLines: string[] = [];
  let taskIndex = 0;
  let codeBlockIndex = 0;

  const pushCurrentSection = () => {
    const plain = stripMarkdownSyntaxToText(currentSectionLines.join('\n'));
    if (plain) sectionsRaw.push(plain);
    currentSectionLines = [];
  };

  let i = 0;
  while (i < lines.length) {
    const line = lines[i];
    const trimmed = line.trim();

    // Blank line
    if (!trimmed) {
      i++;
      continue;
    }

    // 1. Fenced code block (```lang or ~~~lang)
    const fenceMatch = /^(`{3,}|~{3,})\s*([^\s`~]*)/.exec(trimmed);
    if (fenceMatch) {
      const fence = fenceMatch[1];
      const lang = fenceMatch[2] || '';
      const codeLines: string[] = [];
      i++;
      while (i < lines.length && !lines[i].trim().startsWith(fence)) {
        codeLines.push(lines[i]);
        i++;
      }
      if (i < lines.length) i++; // consume closing fence
      const rawCode = codeLines.join('\n');
      currentSectionLines.push(rawCode);
      const highlighted = highlightCodeTokens(rawCode, lang);
      const langBadge = escapeHtml(lang || 'código');
      const blockId = `md-code-${codeBlockIndex++}`;
      htmlParts.push(
        `<div class="md-code-card">` +
          `<div class="md-code-header">` +
          `<span class="md-code-lang">${langBadge}</span>` +
          `<button type="button" class="md-copy-code-btn" data-copy-target="${blockId}">Copiar</button>` +
          `</div>` +
          `<pre class="md-pre"><code id="${blockId}">${highlighted}</code></pre>` +
          `</div>`,
      );
      continue;
    }

    // 2. Multiline Display Math block ($$ ... $$)
    if (trimmed.startsWith('$$')) {
      if (trimmed.endsWith('$$') && trimmed.length > 4) {
        const tex = trimmed.slice(2, -2);
        htmlParts.push(`<div class="md-math-display">${renderKatexSafe(tex, true)}</div>`);
        i++;
        continue;
      }
      const mathLines: string[] = [trimmed.slice(2)];
      i++;
      while (i < lines.length && !lines[i].trim().endsWith('$$')) {
        mathLines.push(lines[i]);
        i++;
      }
      if (i < lines.length) {
        mathLines.push(lines[i].trim().slice(0, -2));
        i++;
      }
      htmlParts.push(`<div class="md-math-display">${renderKatexSafe(mathLines.join('\n'), true)}</div>`);
      continue;
    }

    // 3. ATX Heading (# .. ######)
    const headingMatch = /^(#{1,6})\s+(.+?)\s*#*$/.exec(trimmed);
    if (headingMatch) {
      pushCurrentSection();
      const level = headingMatch[1].length;
      const rawHeading = headingMatch[2].trim();
      const plainHeading = stripMarkdownSyntaxToText(rawHeading);
      const idx = headings.length;
      const id = slugifyHeading(plainHeading, idx);
      headings.push({ index: idx, level, text: plainHeading, id, line: i });
      currentSectionLines.push(plainHeading);
      htmlParts.push(
        `<h${level} id="${id}" data-section-index="${idx}" class="md-heading md-h${level}">${renderInlineMarkdown(rawHeading)}</h${level}>`,
      );
      i++;
      continue;
    }

    // 4. Horizontal Rule (---, ***, ___)
    if (/^(?:-\s*){3,}$|^(?:\*\s*){3,}$|^(?:_\s*){3,}$/.test(trimmed)) {
      htmlParts.push('<hr class="md-hr" />');
      i++;
      continue;
    }

    // 5. GFM Table (header row + separator row)
    if (trimmed.includes('|') && i + 1 < lines.length && isTableSeparatorLine(lines[i + 1])) {
      const headers = splitTableCells(lines[i]);
      const aligns = splitTableCells(lines[i + 1]).map((sep) => {
        const left = sep.startsWith(':');
        const right = sep.endsWith(':');
        if (left && right) return 'center';
        if (right) return 'right';
        return 'left';
      });
      currentSectionLines.push(headers.join(' — '));
      i += 2;
      const bodyRows: string[][] = [];
      while (i < lines.length && lines[i].trim().includes('|') && lines[i].trim() !== '') {
        const rowCells = splitTableCells(lines[i]);
        bodyRows.push(rowCells);
        currentSectionLines.push(rowCells.join(' '));
        i++;
      }
      const thHtml = headers
        .map(
          (h, colIdx) =>
            `<th style="text-align:${aligns[colIdx] || 'left'}">${renderInlineMarkdown(h)}</th>`,
        )
        .join('');
      const trsHtml = bodyRows
        .map((row) => {
          const tds = headers
            .map(
              (_h, colIdx) =>
                `<td style="text-align:${aligns[colIdx] || 'left'}">${renderInlineMarkdown(row[colIdx] ?? '')}</td>`,
            )
            .join('');
          return `<tr>${tds}</tr>`;
        })
        .join('');
      htmlParts.push(
        `<div class="md-table-wrap"><table class="md-table"><thead><tr>${thHtml}</tr></thead><tbody>${trsHtml}</tbody></table></div>`,
      );
      continue;
    }

    // 6. Blockquotes & GitHub Alerts (> [!NOTE], > [!TIP], > [!IMPORTANT], > [!WARNING], > [!CAUTION])
    if (trimmed.startsWith('>')) {
      const quoteLines: string[] = [];
      while (i < lines.length && lines[i].trim().startsWith('>')) {
        quoteLines.push(lines[i].trim().replace(/^>\s?/, ''));
        i++;
      }
      currentSectionLines.push(...quoteLines);
      const firstLine = quoteLines[0]?.trim() || '';
      const alertMatch = /^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*(.*)$/i.exec(firstLine);
      if (alertMatch) {
        const alertKey = alertMatch[1].toUpperCase();
        const meta = ALERT_META[alertKey] || ALERT_META.NOTE;
        const customTitle = alertMatch[2]?.trim();
        const restBody = quoteLines
          .slice(1)
          .filter((l) => l.trim().length > 0)
          .map((l) => `<p>${renderInlineMarkdown(l)}</p>`)
          .join('');
        htmlParts.push(
          `<div class="md-alert ${meta.kindClass}">` +
            `<div class="md-alert-title">${escapeHtml(customTitle || meta.label)}</div>` +
            `<div class="md-alert-body">${restBody}</div>` +
            `</div>`,
        );
      } else {
        const inner = quoteLines
          .filter((l) => l.trim().length > 0)
          .map((l) => `<p>${renderInlineMarkdown(l)}</p>`)
          .join('');
        htmlParts.push(`<blockquote class="md-blockquote">${inner}</blockquote>`);
      }
      continue;
    }

    // 7. Lists (Unordered, Ordered, and Interactive GFM Task Lists `- [ ]` / `- [x]`)
    const listMatch = /^(\s*)([-*+]|\d+\.)\s+(.+)$/.exec(line);
    if (listMatch) {
      const ordered = /^\d+\.$/.test(listMatch[2]);
      const itemsHtml: string[] = [];
      while (i < lines.length) {
        const m = /^(\s*)([-*+]|\d+\.)\s+(.+)$/.exec(lines[i]);
        if (!m) break;
        const itemBody = m[3].trim();
        currentSectionLines.push(itemBody);
        const taskMatch = /^\[([ xX])\]\s+(.+)$/.exec(itemBody);
        if (taskMatch) {
          const checked = taskMatch[1].toLowerCase() === 'x';
          const tIdx = taskIndex++;
          itemsHtml.push(
            `<li class="md-task-item">` +
              `<label class="md-task-label">` +
              `<input type="checkbox" class="md-task-checkbox" data-task-idx="${tIdx}"${checked ? ' checked' : ''} />` +
              `<span>${renderInlineMarkdown(taskMatch[2])}</span>` +
              `</label>` +
              `</li>`,
          );
        } else {
          itemsHtml.push(`<li>${renderInlineMarkdown(itemBody)}</li>`);
        }
        i++;
      }
      const tag = ordered ? 'ol' : 'ul';
      htmlParts.push(`<${tag} class="md-list">${itemsHtml.join('')}</${tag}>`);
      continue;
    }

    // 8. Standard Paragraph (merge consecutive non-special lines)
    const paraLines: string[] = [];
    while (i < lines.length) {
      const cur = lines[i];
      const curTrim = cur.trim();
      if (
        !curTrim ||
        /^(`{3,}|~{3,})/.test(curTrim) ||
        curTrim.startsWith('$$') ||
        /^(#{1,6})\s+/.test(curTrim) ||
        curTrim.startsWith('>') ||
        /^(\s*)([-*+]|\d+\.)\s+/.test(cur) ||
        /^(?:-\s*){3,}$|^(?:\*\s*){3,}$|^(?:_\s*){3,}$/.test(curTrim) ||
        (curTrim.includes('|') && i + 1 < lines.length && isTableSeparatorLine(lines[i + 1]))
      ) {
        break;
      }
      paraLines.push(curTrim);
      i++;
    }
    if (paraLines.length > 0) {
      currentSectionLines.push(...paraLines);
      const joined = paraLines.map((l) => renderInlineMarkdown(l)).join('<br />');
      htmlParts.push(`<p class="md-p">${joined}</p>`);
    } else {
      i++;
    }
  }

  pushCurrentSection();

  const plainText = sectionsRaw.join('\n\n').trim();
  const words = plainText ? plainText.split(/\s+/).filter(Boolean).length : 0;
  const estimatedReadMinutes = Math.max(1, Math.round(words / 210));
  const virtualPageCount = Math.max(1, headings.length > 0 ? headings.length : Math.ceil(words / 260));

  return {
    html: htmlParts.join('\n'),
    headings,
    frontmatter,
    plainText,
    sectionsPlainText: sectionsRaw.length > 0 ? sectionsRaw : [plainText || 'Documento Markdown vacío.'],
    wordCount: words,
    estimatedReadMinutes,
    virtualPageCount,
  };
}

/**
 * Extracts study-ready Anki flashcards from a Markdown file in 1 click:
 * 1. Explicit Cloze deletions (`{{c1::...}}`)
 * 2. Explicit `Pregunta :: Respuesta` or `P: ... / R: ...` (`Q: ... / A: ...`) lines
 * 3. Two-column definition tables (`| Concepto | Definición |`)
 * 4. Headings (`##` / `###`) followed by concise explanation paragraphs or bullets
 */
export function extractAnkiCardsFromMarkdown(
  rawMarkdown: string,
  docTitle: string,
): ExtractedMarkdownCard[] {
  const { frontmatter, body } = extractFrontmatter(rawMarkdown);
  const baseTags = ['markdown', ...frontmatter.tags.map((t) => t.replace(/\s+/g, '_'))];
  const cards: ExtractedMarkdownCard[] = [];
  const seenKeys = new Set<string>();

  const addCard = (card: ExtractedMarkdownCard) => {
    const frontClean = card.front.trim();
    const backClean = card.back.trim();
    if (!frontClean || (!card.isCloze && !backClean)) return;
    const key = `${card.isCloze ? 'C' : 'B'}:${frontClean.toLowerCase()}`;
    if (seenKeys.has(key)) return;
    seenKeys.add(key);
    cards.push({
      ...card,
      front: frontClean,
      back: backClean,
    });
  };

  const lines = body.split('\n');
  let currentH1 = docTitle;
  let activeHeading: { level: number; text: string; lines: string[] } | null = null;
  let inFence = false;

  const flushHeadingCard = () => {
    if (!activeHeading) return;
    const hText = activeHeading.text.trim();
    const rawBody = activeHeading.lines.join('\n').trim();
    const plainBody = stripMarkdownSyntaxToText(rawBody);
    if (
      activeHeading.level >= 2 &&
      hText.length >= 3 &&
      plainBody.length >= 10 &&
      plainBody.length <= 900
    ) {
      const contextPrefix = currentH1 && currentH1 !== hText ? `<small>${escapeHtml(currentH1)}</small><br>` : '';
      const bulletHtml = activeHeading.lines
        .map((l) => l.trim())
        .filter(Boolean)
        .slice(0, 8)
        .map((l) => escapeHtml(l.replace(/^[-*+]\s+/, '• ')))
        .join('<br>');
      addCard({
        front: `${contextPrefix}${escapeHtml(hText)}`,
        back: bulletHtml,
        tags: baseTags,
        isCloze: false,
        sourceSection: hText,
      });
    }
    activeHeading = null;
  };

  for (let i = 0; i < lines.length; i++) {
    const rawLine = lines[i];
    const trimmed = rawLine.trim();
    if (/^(`{3,}|~{3,})/.test(trimmed)) {
      inFence = !inFence;
      continue;
    }
    if (inFence || !trimmed) continue;

    const hMatch = /^(#{1,6})\s+(.+?)\s*#*$/.exec(trimmed);
    if (hMatch) {
      flushHeadingCard();
      const lvl = hMatch[1].length;
      const text = stripMarkdownSyntaxToText(hMatch[2]);
      if (lvl === 1) currentH1 = text;
      else activeHeading = { level: lvl, text, lines: [] };
      continue;
    }

    // 1. Cloze line (`{{c1::...}}`)
    if (/\{\{c\d+::/i.test(trimmed)) {
      addCard({
        front: trimmed.replace(/^[-*+]\s+/, ''),
        back: activeHeading?.text || currentH1,
        tags: [...baseTags, 'cloze'],
        isCloze: true,
        sourceSection: activeHeading?.text || currentH1,
      });
      continue;
    }

    // 2. Explicit `Term :: Definition`
    const sepIdx = trimmed.indexOf(' :: ');
    if (sepIdx > 1) {
      const left = stripMarkdownSyntaxToText(trimmed.slice(0, sepIdx).replace(/^[-*+]\s+/, ''));
      const right = stripMarkdownSyntaxToText(trimmed.slice(sepIdx + 4));
      if (left && right) {
        addCard({
          front: escapeHtml(left),
          back: escapeHtml(right),
          tags: baseTags,
          isCloze: false,
          sourceSection: activeHeading?.text || currentH1,
        });
        continue;
      }
    }

    // 3. Explicit Q:/A: or P:/R: pairs
    const qaMatch = /^(?:Q|P|Pregunta)\s*:\s*(.+)$/i.exec(trimmed);
    if (qaMatch && i + 1 < lines.length) {
      const ansMatch = /^(?:A|R|Respuesta)\s*:\s*(.+)$/i.exec(lines[i + 1].trim());
      if (ansMatch) {
        addCard({
          front: escapeHtml(stripMarkdownSyntaxToText(qaMatch[1])),
          back: escapeHtml(stripMarkdownSyntaxToText(ansMatch[1])),
          tags: baseTags,
          isCloze: false,
          sourceSection: activeHeading?.text || currentH1,
        });
        i++;
        continue;
      }
    }

    // 4. Two-column GFM definition table
    if (trimmed.includes('|') && i + 1 < lines.length && isTableSeparatorLine(lines[i + 1])) {
      const headers = splitTableCells(trimmed);
      i += 2;
      while (i < lines.length && lines[i].trim().includes('|')) {
        const cells = splitTableCells(lines[i]);
        if (headers.length >= 2 && cells.length >= 2) {
          const term = stripMarkdownSyntaxToText(cells[0]);
          const def = stripMarkdownSyntaxToText(cells.slice(1).join(' — '));
          if (term && def) {
            addCard({
              front: `<small>${escapeHtml(activeHeading?.text || headers[0])}</small><br>${escapeHtml(term)}`,
              back: escapeHtml(def),
              tags: [...baseTags, 'tabla'],
              isCloze: false,
              sourceSection: activeHeading?.text || currentH1,
            });
          }
        }
        i++;
      }
      i--;
      continue;
    }

    if (activeHeading) {
      activeHeading.lines.push(trimmed);
    }
  }

  flushHeadingCard();
  return cards;
}

/**
 * Generates a crisp cover thumbnail data URL for `.md` documents in the Library Grid.
 */
export function generateMarkdownThumbnailDataUrl(title: string, rawMarkdown: string): string | null {
  if (typeof document === 'undefined') return null;
  try {
    const canvas = document.createElement('canvas');
    canvas.width = 320;
    canvas.height = 420;
    const ctx = canvas.getContext('2d');
    if (!ctx) return null;

    // Warm dark editorial paper gradient
    const grad = ctx.createLinearGradient(0, 0, 320, 420);
    grad.addColorStop(0, '#182235');
    grad.addColorStop(1, '#101726');
    ctx.fillStyle = grad;
    ctx.fillRect(0, 0, 320, 420);

    // Top accent bar
    ctx.fillStyle = '#7DA6FF';
    ctx.fillRect(0, 0, 320, 8);

    // "MD" badge pill
    ctx.fillStyle = 'rgba(125, 166, 255, 0.2)';
    ctx.beginPath();
    ctx.roundRect(22, 24, 62, 26, 8);
    ctx.fill();
    ctx.fillStyle = '#8FB4FF';
    ctx.font = 'bold 13px "Segoe UI", sans-serif';
    ctx.fillText('MD', 41, 42);

    // Title (up to 3 wrapped lines)
    ctx.fillStyle = '#F3F6FC';
    ctx.font = 'bold 19px "Segoe UI", sans-serif';
    const titleWords = title.split(/\s+/);
    let line = '';
    let y = 84;
    let titleLines = 0;
    for (const w of titleWords) {
      const test = line ? `${line} ${w}` : w;
      if (ctx.measureText(test).width > 272 && line) {
        ctx.fillText(line, 22, y);
        line = w;
        y += 25;
        titleLines++;
        if (titleLines >= 2) break;
      } else {
        line = test;
      }
    }
    if (line) {
      ctx.fillText(line.slice(0, 28), 22, y);
      y += 30;
    }

    // Divider
    ctx.strokeStyle = 'rgba(255,255,255,0.12)';
    ctx.beginPath();
    ctx.moveTo(22, y - 10);
    ctx.lineTo(298, y - 10);
    ctx.stroke();

    // Preview lines from Markdown body
    const previewLines = rawMarkdown
      .replace(/^---[\s\S]*?---\n/, '')
      .split('\n')
      .map((l) => l.trim())
      .filter(Boolean)
      .slice(0, 11);

    ctx.font = '12.5px "Segoe UI", sans-serif';
    for (const pl of previewLines) {
      if (y > 392) break;
      if (pl.startsWith('#')) {
        ctx.fillStyle = '#F5BA4B';
        ctx.font = 'bold 13px "Segoe UI", sans-serif';
        ctx.fillText(pl.replace(/^#+\s*/, '').slice(0, 36), 22, y);
        ctx.font = '12.5px "Segoe UI", sans-serif';
      } else {
        ctx.fillStyle = 'rgba(226, 232, 245, 0.72)';
        ctx.fillText(pl.replace(/[*_`>#]/g, '').slice(0, 40), 22, y);
      }
      y += 22;
    }

    return canvas.toDataURL('image/jpeg', 0.86);
  } catch {
    return null;
  }
}
