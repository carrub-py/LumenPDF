package com.lumenpdf.reader.markdown

import com.lumenpdf.reader.model.ReadingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownEngineTest {

  @Test
  fun parsesFrontmatterGfmTablesCodeMathAlertsChecklistsAndBlocksXss() {
    val md = """
      ---
      title: Apuntes de Química
      author: LumenPDF
      tags: [quimica, final]
      ---

      # Equilibrio Químico
      La constante es ${'$'}K_c = \frac{[C]}{[A][B]}${'$'} y el libro cuesta ${'$'}150 o ${'$'}200.

      > [!WARNING] Cuidado con la temperatura
      > ${'$'}K_c${'$'} depende únicamente de la temperatura ${'$'}T \geq 273${'$'}.

      ## Lista de estudio
      - [x] Balancear ecuaciones
      - [ ] Calcular ==pH==

      ```kotlin
      fun calcularPh(concentracionH: Double): Double {
          // Logaritmo negativo
          return -kotlin.math.log10(concentracionH)
      }
      ```

      | Ácido | Fórmula |
      | :--- | :---: |
      | Clorhídrico | HCl |

      <script>evil()</script> [peligro](javascript:alert(1)) [web](https://example.com)
    """.trimIndent()

    val parsed = MarkdownEngine.parse(md)
    assertEquals("Apuntes de Química", parsed.frontmatter.title)
    assertEquals(listOf("quimica", "final"), parsed.frontmatter.tags)
    assertEquals(2, parsed.headings.size)
    assertEquals("Equilibrio Químico", parsed.headings[0].text)

    assertTrue(parsed.htmlBody.contains("md-frac"))
    assertTrue(parsed.htmlBody.contains("\$150 o \$200"))
    assertTrue(parsed.htmlBody.contains("md-alert-warning"))
    assertTrue(parsed.htmlBody.contains("md-task-item"))
    assertTrue(parsed.htmlBody.contains("md-tok-keyword"))
    assertTrue(parsed.htmlBody.contains("<table class=\"md-table\">"))
    assertTrue(parsed.htmlBody.contains("<mark class=\"md-highlight\">pH</mark>"))

    // XSS prevention
    assertFalse(parsed.htmlBody.contains("<script>"))
    assertFalse(parsed.htmlBody.contains("javascript:"))
    assertTrue(parsed.htmlBody.contains("href=\"https://example.com\""))

    val webDoc = MarkdownEngine.buildWebViewDocument(parsed, ReadingTheme.NIGHT, 18)
    assertTrue(webDoc.contains("#111622"))
  }

  @Test
  fun extractsAnkiCardsFromClozeColonPairsQaTablesAndHeadings() {
    val md = """
      # Fisiología
      El {{c1::sodio}} predomina en el líquido extracelular.
      Nefrona :: Unidad funcional del riñón
      P: ¿Cuál es el marcapasos natural del corazón?
      R: El nodo sinoauricular

      | Hormona | Órgano |
      | --- | --- |
      | Insulina | Páncreas |

      ## ¿Qué hace la aldosterona?
      Aumenta la reabsorción de sodio y la excreción de potasio.
    """.trimIndent()

    val cards = MarkdownEngine.extractAnkiCards(md, "Fisiología")
    assertEquals(5, cards.size)
    assertTrue(cards.any { it.isCloze && it.front.contains("{{c1::sodio}}") })
    assertTrue(cards.any { it.front == "Nefrona" && it.back.contains("riñón") })
    assertTrue(cards.any { it.front.contains("marcapasos") && it.back.contains("sinoauricular") })
    assertTrue(cards.any { it.front.contains("Insulina") && it.back.contains("Páncreas") })
    assertTrue(cards.any { it.front.contains("¿Qué hace la aldosterona?") })
  }
}
