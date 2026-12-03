package com.lumenpdf.reader.anki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets

class AnkiEngineTest {

  private fun encodeVarint(value: Int): ByteArray {
    val out = ByteArrayOutputStream()
    var v = value
    while ((v and 0x7F.inv()) != 0) {
      out.write((v and 0x7F) or 0x80)
      v = v ushr 7
    }
    out.write(v)
    return out.toByteArray()
  }

  private fun protoVarint(field: Int, value: Int): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(encodeVarint((field shl 3) or 0))
    out.write(encodeVarint(value))
    return out.toByteArray()
  }

  private fun protoBytes(field: Int, payload: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(encodeVarint((field shl 3) or 2))
    out.write(encodeVarint(payload.size))
    out.write(payload)
    return out.toByteArray()
  }

  private fun protoString(field: Int, text: String): ByteArray =
    protoBytes(field, text.toByteArray(StandardCharsets.UTF_8))

  @Test
  fun decodesNotetypeAndTemplateConfigProtobufs() {
    val ntBlob = ByteArrayOutputStream().apply {
      write(protoVarint(1, 1)) // KIND_CLOZE
      write(protoString(3, ".card { font-size: 20px; }"))
    }.toByteArray()

    val parsedNt = AnkiProtobuf.parseNotetypeConfig(ntBlob)
    assertEquals(1, parsedNt.kind)
    assertEquals(".card { font-size: 20px; }", parsedNt.css)

    val tplBlob = ByteArrayOutputStream().apply {
      write(protoString(1, "{{cloze:Text}}"))
      write(protoString(2, "{{cloze:Text}}<hr id=answer>{{Extra}}"))
    }.toByteArray()

    val parsedTpl = AnkiProtobuf.parseTemplateConfig(tplBlob)
    assertEquals("{{cloze:Text}}", parsedTpl.qfmt)
    assertEquals("{{cloze:Text}}<hr id=answer>{{Extra}}", parsedTpl.afmt)
  }

  @Test
  fun decodesMediaManifestProtobufWithLegacyIndices() {
    val entry0 = ByteArrayOutputStream().apply {
      write(protoString(1, "heart.png"))
      write(protoVarint(2, 2048))
    }.toByteArray()
    val entry1 = ByteArrayOutputStream().apply {
      write(protoString(1, "voice.mp3"))
      write(protoVarint(255, 9))
    }.toByteArray()
    val manifest = ByteArrayOutputStream().apply {
      write(protoBytes(1, entry0))
      write(protoBytes(1, entry1))
    }.toByteArray()

    val map = AnkiProtobuf.parseMediaManifest(manifest)
    assertEquals("heart.png", map["0"])
    assertEquals("voice.mp3", map["9"])
  }

  @Test
  fun rendersClozeMediaSoundAndOfflineMathTemplates() {
    val card = AnkiCard(
      id = "c1",
      deckId = "d1",
      importId = "imp1",
      noteId = "n1",
      ord = 0,
      deckName = "Medicina::Cardiología",
      modelName = "Cloze",
      templateName = "Cloze",
      isCloze = true,
      css = ".card { color: #fff; }",
      qfmt = "{{cloze:Text}}{{#Hint}}{{hint:Hint}}{{/Hint}}",
      afmt = "{{cloze:Text}}<hr id=answer>{{Extra}}",
      fields = mapOf(
        "Text" to "La válvula {{c1::mitral::bicúspide}} separa AI y VI <img src=\"valve.png\">[sound:lubdub.mp3]",
        "Hint" to "Lado izquierdo",
        "Extra" to """Fórmula: \(\frac{a}{b} = c^2\)""",
      ),
      fieldOrder = listOf("Text", "Hint", "Extra"),
      tags = listOf("cardio", "anatomia"),
      state = AnkiCardState.NEW,
      dueAt = 0L,
      intervalDays = 0.0,
      easeFactor = 2.5,
      reps = 0,
      lapses = 0,
      flagged = false,
      suspended = false,
    )

    val rendered = AnkiTemplateEngine.renderCard(card)
    assertTrue(rendered.frontHtml.contains("[bicúspide]"))
    assertTrue(rendered.frontHtml.contains("https://lumen-anki.local/media/imp1/valve.png"))
    assertEquals(1, rendered.frontAudios.size)
    assertEquals("lubdub.mp3", rendered.frontAudios.first().filename)
    assertTrue(rendered.frontHtml.contains("Ver pista"))
    assertTrue(rendered.backHtml.contains("lumen-cloze-revealed"))
    assertTrue(rendered.backHtml.contains("lumen-frac"))
    assertTrue(rendered.plainBackPreview.contains("mitral"))
  }

  @Test
  fun computesSpacedRepetitionIntervalsAndTypingDiff() {
    val snapNew = AnkiCardSnapshot(AnkiCardState.NEW, 0L, 0.0, 2.5, 0, 0)
    val easy = AnkiScheduler.computeNext(snapNew, 4, nowMs = 1_000_000L)
    assertEquals(AnkiCardState.REVIEW, easy.state)
    assertEquals(4.0, easy.intervalDays, 0.01)

    val reviewSnap = AnkiCardSnapshot(AnkiCardState.REVIEW, 1_000_000L, 10.0, 2.5, 4, 0)
    val good = AnkiScheduler.computeNext(reviewSnap, 3, nowMs = 1_000_000L)
    assertEquals(25.0, good.intervalDays, 0.01)

    val exact = AnkiTemplateEngine.diffTypedAnswer("Mitocondria", "mitocondria")
    assertTrue(exact.exactMatch)
    assertEquals(100, exact.similarityPercent)

    val partial = AnkiTemplateEngine.diffTypedAnswer("mitocondra", "mitocondria")
    assertFalse(partial.exactMatch)
    assertTrue(partial.segments.any { it.status == DiffSegmentStatus.MISSING && it.text == "i" })
  }

  @Test
  fun streamCopyAutoDecompressZstdClosesWrapperWithoutClosingUnderlyingZipStream() {
    var underlyingClosed = false
    var wrapperClosed = false
    val zstdMagicAndPayload = byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte(), 1, 2, 3, 4)
    val underlying = object : ByteArrayInputStream(zstdMagicAndPayload) {
      override fun close() {
        underlyingClosed = true
        super.close()
      }
    }
    val tempOut = File.createTempFile("lumen_zstd_test_", ".bin")
    try {
      AnkiProtobuf.streamCopyAutoDecompressZstd(underlying, tempOut) { inner: InputStream ->
        object : FilterInputStream(inner) {
          override fun close() {
            wrapperClosed = true
            super.close()
          }
        }
      }
      assertTrue("Zstd wrapper must be closed deterministically after entry", wrapperClosed)
      assertFalse("Underlying ZipInputStream must NOT be closed mid-archive", underlyingClosed)
      assertEquals(zstdMagicAndPayload.size.toLong(), tempOut.length())
    } finally {
      tempOut.delete()
    }
  }

  @Test
  fun handlesNestedBraceClozeInequalitiesSanitizationAndPlusMediaUrls() {
    val card = AnkiCard(
      id = "c_sec",
      deckId = "d_sec",
      importId = "imp_sec",
      noteId = "n_sec",
      ord = 0,
      deckName = "Matemática",
      modelName = "Cloze",
      templateName = "Cloze",
      isCloze = true,
      css = ".card { color: #fff; } </style><script>evil()</script>",
      qfmt = "{{cloze:Text}}",
      afmt = "{{cloze:Text}}<hr id=answer>{{Extra}}",
      fields = mapOf(
        "Text" to """Valor: {{c1::\(\frac{1}{\sqrt{2}}\)::<b>pista</b>}} <img src="C++.png" onerror="alert(1)"><script>bad()</script>""",
        "Extra" to """Desigualdad: \(a &lt; b\) [sound:audio+1.mp3]""",
      ),
      fieldOrder = listOf("Text", "Extra"),
      tags = emptyList(),
      state = AnkiCardState.NEW,
      dueAt = 0L,
      intervalDays = 0.0,
      easeFactor = 2.5,
      reps = 0,
      lapses = 0,
      flagged = false,
      suspended = false,
    )

    val rendered = AnkiTemplateEngine.renderCard(card)
    assertFalse(rendered.frontHtml.contains("<script"))
    assertFalse(rendered.frontHtml.contains("onerror"))
    assertFalse(rendered.scopedCss.contains("</style"))
    assertTrue(rendered.frontHtml.contains("[&lt;b&gt;pista&lt;/b&gt;]"))
    assertTrue(rendered.frontHtml.contains("C%2B%2B.png"))
    assertTrue(rendered.backHtml.contains("lumen-frac"))
    assertTrue(rendered.backHtml.contains("&lt;"))
    assertEquals(listOf(1, 2), AnkiTemplateEngine.extractClozeNumbers("{{c1::uno}} y {{c2::dos}}"))
  }
}
