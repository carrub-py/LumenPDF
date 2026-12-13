import { describe, expect, it } from 'vitest';
import { PDFDocument } from 'pdf-lib';
import {
  extractAnkiCardsFromMarkdown,
  parseMarkdownDocument,
} from '../src/utils/markdownEngine';
import { convertMarkdownToPdfBytes } from '../src/pdf/markdownToPdf';
import { isMarkdownDocument, isMarkdownPath } from '../src/types/lumen';

describe('LumenPDF v2.6.0 — Native Markdown Engine, Anki Extractor & PDF Converter', () => {
  it('recognizes .md and .markdown paths and document records accurately', () => {
    expect(isMarkdownPath('C:\\Apuntes\\Termodinamica.md')).toBe(true);
    expect(isMarkdownPath('/storage/emulated/0/Download/resumen.MARKDOWN')).toBe(true);
    expect(isMarkdownPath('libro.pdf')).toBe(false);
    expect(
      isMarkdownDocument({
        format: 'MARKDOWN',
        filePath: 'C:\\cached\\123',
        sourceUri: 'content://doc/123',
      }),
    ).toBe(true);
  });

  it('parses frontmatter, GFM tables, syntax-highlighted code, KaTeX math, GitHub alerts, checklists & blocks XSS', () => {
    const sample = [
      '---',
      'title: Resumen de Física Cuántica',
      'author: LumenPDF',
      'tags: [fisica, parcial2]',
      '---',
      '',
      '# Introducción',
      'La energía del fotón es $E = h \\nu$ y cuesta $100 o $250 en libros.',
      '',
      '$$',
      '\\int_0^{\\infty} e^{-x^2} dx = \\frac{\\sqrt{\\pi}}{2}',
      '$$',
      '',
      '> [!IMPORTANT] Concepto clave',
      '> El principio de incertidumbre relaciona $\\Delta x \\cdot \\Delta p \\geq \\hbar / 2$.',
      '',
      '## Tareas de repaso',
      '- [x] Leer capítulo 1',
      '- [ ] Resolver ejercicios con ==fórmulas==',
      '',
      '```python',
      'def energia(frecuencia: float) -> float:',
      '    # Constante de Planck',
      '    return 6.626e-34 * frecuencia',
      '```',
      '',
      '| Partícula | Carga |',
      '| :--- | :---: |',
      '| Electrón | -1 |',
      '| Protón | +1 |',
      '',
      '<script>alert("xss")</script> [malo](javascript:alert(1)) [bueno](https://example.com)',
    ].join('\n');

    const parsed = parseMarkdownDocument(sample);
    expect(parsed.frontmatter.title).toBe('Resumen de Física Cuántica');
    expect(parsed.frontmatter.tags).toEqual(['fisica', 'parcial2']);
    expect(parsed.headings).toHaveLength(2);
    expect(parsed.headings[0].text).toBe('Introducción');
    expect(parsed.headings[1].text).toBe('Tareas de repaso');

    // KaTeX rendered without eating "$100 o $250" currency
    expect(parsed.html).toContain('katex');
    expect(parsed.html).toContain('$100 o $250');

    // GitHub alert, interactive task list, syntax tokens, and GFM table
    expect(parsed.html).toContain('md-alert-important');
    expect(parsed.html).toContain('md-task-checkbox');
    expect(parsed.html).toContain('md-tok-keyword');
    expect(parsed.html).toContain('<table class="md-table">');
    expect(parsed.html).toContain('<mark class="md-highlight">fórmulas</mark>');

    // Strict XSS prevention
    expect(parsed.html).not.toContain('<script>');
    expect(parsed.html).not.toContain('href="javascript:');
    expect(parsed.html).toContain('href="https://example.com"');
  });

  it('extracts Anki flashcards from Cloze, :: pairs, P:/R:, 2-column tables, and ## headings', () => {
    const md = [
      '# Biología Celular',
      '',
      'La {{c1::mitocondria}} produce ATP mediante respiración aeróbica.',
      'Ribosoma :: Orgánulo encargado de la síntesis de proteínas',
      'P: ¿Dónde ocurre la glucólisis?',
      'R: En el citosol celular',
      '',
      '| Enzima | Función |',
      '| --- | --- |',
      '| Helicasa | Separa las hebras de ADN |',
      '',
      '## ¿Qué es la ósmosis?',
      'Transporte pasivo de agua a través de una membrana semipermeable.',
    ].join('\n');

    const cards = extractAnkiCardsFromMarkdown(md, 'Biología');
    expect(cards.length).toBe(5);
    expect(cards.some((c) => c.isCloze && c.front.includes('{{c1::mitocondria}}'))).toBe(true);
    expect(cards.some((c) => c.front === 'Ribosoma' && c.back.includes('síntesis de proteínas'))).toBe(true);
    expect(cards.some((c) => c.front.includes('glucólisis') && c.back.includes('citosol'))).toBe(true);
    expect(cards.some((c) => c.front.includes('Helicasa') && c.back.includes('hebras de ADN'))).toBe(true);
    expect(cards.some((c) => c.front.includes('¿Qué es la ósmosis?'))).toBe(true);
  });

  it('converts rich Markdown with math, code, alerts, and tables into a valid paginated PDF', async () => {
    const md = [
      '# Apuntes de Álgebra y Cálculo',
      '',
      '> [!TIP]',
      '> Recordá que $\\alpha + \\beta \\leq \\pi$ y $\\frac{1}{\\sqrt{2}} \\rightarrow 0.707$.',
      '',
      '```ts',
      'export const suma = (a: number, b: number) => a + b;',
      '```',
      '',
      '- [x] Repasar matrices',
      '- [ ] Practicar autovalores',
      '',
      '| Teorema | Aplicación |',
      '| --- | --- |',
      '| Bolzano | Raíces de funciones continuas |',
    ].join('\n');

    const pdfBytes = await convertMarkdownToPdfBytes(md, 'Algebra');
    expect(pdfBytes.byteLength).toBeGreaterThan(500);
    const loaded = await PDFDocument.load(pdfBytes);
    expect(loaded.getPageCount()).toBeGreaterThanOrEqual(1);
  });
});
