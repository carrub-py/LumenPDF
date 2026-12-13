import { PDFDocument, PDFFont, PDFPage, rgb, StandardFonts } from 'pdf-lib';
import { extractFrontmatter } from '../utils/markdownEngine';

const PAGE_W = 595.28; // A4 width pt
const PAGE_H = 841.89; // A4 height pt
const MARGIN_X = 52;
const MARGIN_TOP = 56;
const MARGIN_BOTTOM = 54;
const CONTENT_W = PAGE_W - MARGIN_X * 2;

/**
 * Normalizes LaTeX / Unicode symbols to WinAnsi-safe readable notation so pdf-lib's StandardFonts
 * never throw encoding errors on math symbols, Greek letters, emojis, or box-drawing glyphs!
 */
function toWinAnsiSafe(input: string): string {
  const replacements: Array<[RegExp, string]> = [
    [/\\alpha\b/g, 'alpha'],
    [/\\beta\b/g, 'beta'],
    [/\\gamma\b/g, 'gamma'],
    [/\\delta\b/g, 'delta'],
    [/\\Delta\b/g, 'Delta'],
    [/\\pi\b/g, 'pi'],
    [/\\sigma\b/g, 'sigma'],
    [/\\omega\b/g, 'omega'],
    [/\\theta\b/g, 'theta'],
    [/\\lambda\b/g, 'lambda'],
    [/\\mu\b/g, 'mu'],
    [/\\infty\b/g, 'inf'],
    [/\\pm\b/g, '+/-'],
    [/\\times\b/g, 'x'],
    [/\\cdot\b/g, '·'],
    [/\\leq?\b/g, '<='],
    [/\\geq?\b/g, '>='],
    [/\\neq?\b/g, '!='],
    [/\\approx\b/g, '~='],
    [/\\rightarrow\b|\\to\b|→/g, '->'],
    [/\\leftarrow\b|←/g, '<-'],
    [/\\Rightarrow\b|⇒/g, '=>'],
    [/\\frac\{([^{}]+)\}\{([^{}]+)\}/g, '($1)/($2)'],
    [/\\sqrt\{([^{}]+)\}/g, 'sqrt($1)'],
    [/\\(?:text|mathrm|mathbf)\{([^{}]+)\}/g, '$1'],
    [/\{\{c\d+::([\s\S]*?)(?:::[\s\S]*?)?\}\}/gi, '[$1]'],
    [/[“”]/g, '"'],
    [/[‘’]/g, "'"],
    [/—/g, '--'],
    [/–/g, '-'],
    [/…/g, '...'],
    [/•/g, '-'],
    [/✓|✔/g, '[x]'],
    [/☐/g, '[ ]'],
  ];

  let out = input;
  for (const [re, rep] of replacements) {
    out = out.replace(re, rep);
  }
  // Keep Latin-1 / WinAnsi printable range (0x20..0xFF) so StandardFonts encode 100% reliably
  let safe = '';
  for (let i = 0; i < out.length; i++) {
    const code = out.charCodeAt(i);
    if (code === 9) {
      safe += '  ';
    } else if (code >= 0x20 && code <= 0xff) {
      safe += out[i];
    }
  }
  return safe;
}

function stripInlineFormatting(text: string): string {
  return toWinAnsiSafe(
    text
      .replace(/!\[([^\]]*)\]\([^)]+\)/g, '[Imagen: $1]')
      .replace(/\[([^\]]+)\]\(([^)]+)\)/g, '$1 ($2)')
      .replace(/\$\$([\s\S]+?)\$\$/g, '$1')
      .replace(/\$([^$\n]+)\$/g, '$1')
      .replace(/\\\(([\s\S]+?)\\\)/g, '$1')
      .replace(/\\\[([\s\S]+?)\\\]/g, '$1')
      .replace(/(\*\*\*|\*\*|__|~~|==|`)/g, '')
      .replace(/(^|[^*])\*([^*\n]+)\*(?!\*)/g, '$1$2'),
  );
}

function wrapLines(text: string, font: PDFFont, fontSize: number, maxWidth: number): string[] {
  const clean = toWinAnsiSafe(text);
  if (!clean.trim()) return [''];
  const words = clean.split(/\s+/);
  const lines: string[] = [];
  let current = '';

  for (const word of words) {
    const candidate = current ? `${current} ${word}` : word;
    if (font.widthOfTextAtSize(candidate, fontSize) <= maxWidth) {
      current = candidate;
    } else {
      if (current) lines.push(current);
      if (font.widthOfTextAtSize(word, fontSize) <= maxWidth) {
        current = word;
      } else {
        // Hard-break extra-long URLs / tokens
        let chunk = '';
        for (const ch of word) {
          if (font.widthOfTextAtSize(chunk + ch, fontSize) > maxWidth && chunk) {
            lines.push(chunk);
            chunk = ch;
          } else {
            chunk += ch;
          }
        }
        current = chunk;
      }
    }
  }
  if (current) lines.push(current);
  return lines.length > 0 ? lines : [''];
}

/**
 * Converts a Markdown (`.md`) document into a crisp, paginated A4 PDF (`Uint8Array`)
 * ready to be annotated with freehand highlighters, pen, boxes, and signatures in LumenPDF!
 */
export async function convertMarkdownToPdfBytes(
  rawMarkdown: string,
  fallbackTitle: string,
): Promise<Uint8Array> {
  const { frontmatter, body } = extractFrontmatter(rawMarkdown);
  const docTitle = frontmatter.title || fallbackTitle || 'Documento Markdown';

  const pdfDoc = await PDFDocument.create();
  pdfDoc.setTitle(toWinAnsiSafe(docTitle) || 'Documento Markdown');
  pdfDoc.setCreator('LumenPDF Markdown Studio');

  const fontRegular = await pdfDoc.embedFont(StandardFonts.Helvetica);
  const fontBold = await pdfDoc.embedFont(StandardFonts.HelveticaBold);
  const fontItalic = await pdfDoc.embedFont(StandardFonts.HelveticaOblique);
  const fontMono = await pdfDoc.embedFont(StandardFonts.Courier);

  let currentPage: PDFPage = pdfDoc.addPage([PAGE_W, PAGE_H]);
  let cursorY = PAGE_H - MARGIN_TOP;

  const ensureSpace = (neededHeight: number) => {
    if (cursorY - neededHeight < MARGIN_BOTTOM) {
      currentPage = pdfDoc.addPage([PAGE_W, PAGE_H]);
      cursorY = PAGE_H - MARGIN_TOP;
    }
  };

  // Document Header Banner if frontmatter title or no immediate H1
  const firstNonEmpty = body.split('\n').find((l) => l.trim().length > 0)?.trim() || '';
  if (!firstNonEmpty.startsWith('# ')) {
    const titleLines = wrapLines(stripInlineFormatting(docTitle), fontBold, 20, CONTENT_W);
    for (const tl of titleLines) {
      ensureSpace(26);
      currentPage.drawText(tl, {
        x: MARGIN_X,
        y: cursorY - 20,
        size: 20,
        font: fontBold,
        color: rgb(0.11, 0.16, 0.27),
      });
      cursorY -= 26;
    }
    const metaParts = [frontmatter.author, frontmatter.date, frontmatter.tags.join(', ')].filter(Boolean);
    if (metaParts.length > 0) {
      const metaLine = toWinAnsiSafe(metaParts.join('  •  '));
      currentPage.drawText(metaLine, {
        x: MARGIN_X,
        y: cursorY - 12,
        size: 9.5,
        font: fontItalic,
        color: rgb(0.4, 0.45, 0.55),
      });
      cursorY -= 18;
    }
    currentPage.drawLine({
      start: { x: MARGIN_X, y: cursorY - 2 },
      end: { x: PAGE_W - MARGIN_X, y: cursorY - 2 },
      thickness: 0.8,
      color: rgb(0.82, 0.85, 0.9),
    });
    cursorY -= 16;
  }

  const lines = body.split('\n');
  let i = 0;

  while (i < lines.length) {
    const rawLine = lines[i];
    const trimmed = rawLine.trim();

    if (!trimmed) {
      cursorY -= 6;
      i++;
      continue;
    }

    // 1. Fenced Code Block
    const fenceMatch = /^(`{3,}|~{3,})\s*([^\s`~]*)/.exec(trimmed);
    if (fenceMatch) {
      const fence = fenceMatch[1];
      const lang = fenceMatch[2];
      const codeLines: string[] = [];
      i++;
      while (i < lines.length && !lines[i].trim().startsWith(fence)) {
        const wrapped = wrapLines(lines[i], fontMono, 9, CONTENT_W - 20);
        codeLines.push(...wrapped);
        i++;
      }
      if (i < lines.length) i++;

      const lineH = 13;
      // Render code lines in page-fitting shaded cards
      let offset = 0;
      while (offset < codeLines.length || (codeLines.length === 0 && offset === 0)) {
        const availLines = Math.max(
          1,
          Math.floor((cursorY - MARGIN_BOTTOM - 22) / lineH),
        );
        if (availLines < 2 && codeLines.length - offset >= 2) {
          currentPage = pdfDoc.addPage([PAGE_W, PAGE_H]);
          cursorY = PAGE_H - MARGIN_TOP;
          continue;
        }
        const slice = codeLines.slice(offset, offset + availLines);
        const headerH = offset === 0 && lang ? 14 : 0;
        const boxH = Math.max(1, slice.length) * lineH + 14 + headerH;
        ensureSpace(boxH + 6);
        currentPage.drawRectangle({
          x: MARGIN_X,
          y: cursorY - boxH,
          width: CONTENT_W,
          height: boxH,
          color: rgb(0.95, 0.96, 0.98),
          borderColor: rgb(0.84, 0.87, 0.92),
          borderWidth: 0.7,
        });
        let textY = cursorY - 12;
        if (headerH > 0) {
          currentPage.drawText(toWinAnsiSafe(lang.toUpperCase()), {
            x: MARGIN_X + 10,
            y: textY,
            size: 7.5,
            font: fontBold,
            color: rgb(0.35, 0.43, 0.58),
          });
          textY -= headerH;
        }
        for (const cl of slice) {
          currentPage.drawText(cl, {
            x: MARGIN_X + 10,
            y: textY,
            size: 9,
            font: fontMono,
            color: rgb(0.14, 0.18, 0.26),
          });
          textY -= lineH;
        }
        cursorY -= boxH + 10;
        offset += Math.max(1, slice.length);
        if (codeLines.length === 0) break;
      }
      continue;
    }

    // 2. Headings (# .. ######)
    const hMatch = /^(#{1,6})\s+(.+?)\s*#*$/.exec(trimmed);
    if (hMatch) {
      const lvl = hMatch[1].length;
      const size = lvl === 1 ? 19 : lvl === 2 ? 15.5 : lvl === 3 ? 13 : 11.5;
      const lineH = size * 1.35;
      cursorY -= lvl <= 2 ? 10 : 6;
      const wrapped = wrapLines(stripInlineFormatting(hMatch[2]), fontBold, size, CONTENT_W);
      for (const wl of wrapped) {
        ensureSpace(lineH + 4);
        currentPage.drawText(wl, {
          x: MARGIN_X,
          y: cursorY - size,
          size,
          font: fontBold,
          color: lvl <= 2 ? rgb(0.1, 0.17, 0.32) : rgb(0.16, 0.21, 0.31),
        });
        cursorY -= lineH;
      }
      if (lvl === 1 || lvl === 2) {
        currentPage.drawLine({
          start: { x: MARGIN_X, y: cursorY + 2 },
          end: { x: PAGE_W - MARGIN_X, y: cursorY + 2 },
          thickness: 0.5,
          color: rgb(0.86, 0.88, 0.93),
        });
        cursorY -= 6;
      }
      i++;
      continue;
    }

    // 3. Horizontal Rule
    if (/^(?:-\s*){3,}$|^(?:\*\s*){3,}$|^(?:_\s*){3,}$/.test(trimmed)) {
      ensureSpace(16);
      currentPage.drawLine({
        start: { x: MARGIN_X, y: cursorY - 6 },
        end: { x: PAGE_W - MARGIN_X, y: cursorY - 6 },
        thickness: 0.8,
        color: rgb(0.8, 0.83, 0.89),
      });
      cursorY -= 16;
      i++;
      continue;
    }

    // 4. Blockquote / Callout Alert
    if (trimmed.startsWith('>')) {
      const qLines: string[] = [];
      while (i < lines.length && lines[i].trim().startsWith('>')) {
        qLines.push(lines[i].trim().replace(/^>\s?/, ''));
        i++;
      }
      const wrappedAll: string[] = [];
      for (const ql of qLines) {
        const cleanQ = stripInlineFormatting(ql.replace(/^\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*/i, '[$1] '));
        if (cleanQ) wrappedAll.push(...wrapLines(cleanQ, fontItalic, 10.5, CONTENT_W - 22));
      }
      if (wrappedAll.length > 0) {
        const lineH = 14.5;
        const boxH = wrappedAll.length * lineH + 10;
        ensureSpace(boxH + 8);
        currentPage.drawRectangle({
          x: MARGIN_X,
          y: cursorY - boxH,
          width: CONTENT_W,
          height: boxH,
          color: rgb(0.96, 0.97, 1.0),
        });
        currentPage.drawRectangle({
          x: MARGIN_X,
          y: cursorY - boxH,
          width: 3.2,
          height: boxH,
          color: rgb(0.28, 0.46, 0.82),
        });
        let ty = cursorY - 13;
        for (const wl of wrappedAll) {
          currentPage.drawText(wl, {
            x: MARGIN_X + 12,
            y: ty,
            size: 10.5,
            font: fontItalic,
            color: rgb(0.2, 0.25, 0.36),
          });
          ty -= lineH;
        }
        cursorY -= boxH + 8;
      }
      continue;
    }

    // 5. Lists & Task Lists
    const listMatch = /^(\s*)([-*+]|\d+\.)\s+(.+)$/.exec(rawLine);
    if (listMatch) {
      const indent = Math.min(3, Math.floor(listMatch[1].length / 2)) * 14;
      const marker = /^\d+\.$/.test(listMatch[2]) ? listMatch[2] : '-';
      let itemBody = listMatch[3].trim();
      const taskMatch = /^\[([ xX])\]\s+(.+)$/.exec(itemBody);
      const bulletLabel = taskMatch
        ? taskMatch[1].toLowerCase() === 'x'
          ? '[x]'
          : '[ ]'
        : marker;
      if (taskMatch) itemBody = taskMatch[2];

      const textX = MARGIN_X + indent + 20;
      const wrapped = wrapLines(stripInlineFormatting(itemBody), fontRegular, 10.5, PAGE_W - MARGIN_X - textX);
      const lineH = 15;
      ensureSpace(lineH);
      currentPage.drawText(bulletLabel, {
        x: MARGIN_X + indent + 2,
        y: cursorY - 11,
        size: 10,
        font: fontBold,
        color: rgb(0.25, 0.38, 0.68),
      });
      for (const wl of wrapped) {
        ensureSpace(lineH);
        currentPage.drawText(wl, {
          x: textX,
          y: cursorY - 11,
          size: 10.5,
          font: fontRegular,
          color: rgb(0.14, 0.17, 0.23),
        });
        cursorY -= lineH;
      }
      cursorY -= 2;
      i++;
      continue;
    }

    // 6. Table rows (render cleanly with column spacing)
    if (trimmed.includes('|')) {
      if (/^\|?[\s:-]+\|[\s|:-]*$/.test(trimmed)) {
        i++;
        continue;
      }
      const cells = trimmed
        .replace(/^\||\|$/g, '')
        .split('|')
        .map((c) => stripInlineFormatting(c.trim()));
      const rowText = cells.join('   |   ');
      const wrapped = wrapLines(rowText, fontRegular, 9.8, CONTENT_W - 12);
      const boxH = wrapped.length * 13.5 + 8;
      ensureSpace(boxH + 2);
      currentPage.drawRectangle({
        x: MARGIN_X,
        y: cursorY - boxH,
        width: CONTENT_W,
        height: boxH,
        color: rgb(0.975, 0.98, 0.99),
        borderColor: rgb(0.87, 0.89, 0.93),
        borderWidth: 0.5,
      });
      let ty = cursorY - 11.5;
      for (const wl of wrapped) {
        currentPage.drawText(wl, {
          x: MARGIN_X + 6,
          y: ty,
          size: 9.8,
          font: fontRegular,
          color: rgb(0.15, 0.19, 0.27),
        });
        ty -= 13.5;
      }
      cursorY -= boxH + 1;
      i++;
      continue;
    }

    // 7. Regular Paragraph / Display Math line
    const cleanPara = stripInlineFormatting(trimmed);
    const wrapped = wrapLines(cleanPara, fontRegular, 10.8, CONTENT_W);
    const lineH = 15.5;
    for (const wl of wrapped) {
      ensureSpace(lineH);
      currentPage.drawText(wl, {
        x: MARGIN_X,
        y: cursorY - 11,
        size: 10.8,
        font: fontRegular,
        color: rgb(0.13, 0.16, 0.22),
      });
      cursorY -= lineH;
    }
    cursorY -= 5;
    i++;
  }

  // Stamp page numbers at the bottom of every page
  const pages = pdfDoc.getPages();
  pages.forEach((p, idx) => {
    const footer = `${toWinAnsiSafe(docTitle).slice(0, 56)}  —  Pag. ${idx + 1} / ${pages.length}`;
    const fw = fontRegular.widthOfTextAtSize(footer, 8.5);
    p.drawText(footer, {
      x: (PAGE_W - fw) / 2,
      y: 24,
      size: 8.5,
      font: fontRegular,
      color: rgb(0.5, 0.54, 0.62),
    });
  });

  return pdfDoc.save();
}
