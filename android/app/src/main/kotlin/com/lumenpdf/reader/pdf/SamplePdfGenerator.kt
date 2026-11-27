package com.lumenpdf.reader.pdf

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Generates an updated 3-page welcome & practice PDF highlighting all LumenPDF 2.0 features.
 */
object SamplePdfGenerator {

  suspend fun createWelcomeGuidePdf(context: Context): File = withContext(Dispatchers.IO) {
    val dir = File(context.filesDir, "pdfs").apply { mkdirs() }
    val outFile = File(dir, "guia_rapida_lumenpdf.pdf")

    val pdf = PdfDocument()
    try {
      writePage(pdf, 1) { canvas, w, _ ->
        val bgAccent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#18223A") }
        canvas.drawRoundRect(RectF(36f, 36f, w - 36f, 162f), 16f, 16f, bgAccent)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.parseColor("#F5BA4B")
          textSize = 27f
          typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.parseColor("#E3EAF8")
          textSize = 13.5f
        }
        canvas.drawText("LumenPDF 2.0 — Guía Rápida", 60f, 92f, titlePaint)
        canvas.drawText("Tu estudio personal de lectura y subrayado para Redmi Pad", 60f, 122f, subtitlePaint)
        canvas.drawText("Probá marcar estas líneas con tus dedos o escucharla en voz alta.", 60f, 144f, subtitlePaint)

        var y = 206f
        y = drawSection(
          canvas,
          y,
          w,
          "1. Brillo, Filtro Cálido y Perfiles en 1 toque",
          listOf(
            "• Deslizá el pulgar sobre el borde izquierdo para ajustar el brillo al instante sin cambiar el sistema.",
            "• Desde el ícono del Sol elegí perfiles rápidos (Día, Cálida, Noche, Estudio), activá el Filtro Cálido anti luz azul, el Modo Ultra Tenue para leer a oscuras o el Recorte automático de márgenes blancos.",
          ),
        )
        y = drawSection(
          canvas,
          y + 10f,
          w,
          "2. Marcado con dedos de nivel profesional",
          listOf(
            "• 7 colores en 1 toque con control de opacidad (30% / 44% / 60%) y 3 grosores.",
            "• Herramientas: Resaltador libre, Línea recta, Subrayado recto, Recuadro para gráficos o fórmulas, Lápiz fino, Borrador por trazo y Notas adhesivas.",
            "• Con 1 dedo marcás y con 2 dedos hacés zoom o scroll sin salir del modo marcado.",
          ),
        )
        drawSection(
          canvas,
          y + 10f,
          w,
          "3. Búsqueda, Voz Alta, Auto-Scroll y Respaldo",
          listOf(
            "• Lupa superior: buscá cualquier palabra en el PDF y volvé a tu página anterior en 1 toque.",
            "• Auriculares: escuchá tus PDFs en voz alta offline con velocidad ajustable y cambio automático de página.",
            "• También tenés Auto-scroll manos libres, Temporizador Pomodoro, cambio de página con botones de volumen y respaldo JSON desde la biblioteca.",
          ),
        )
      }

      writePage(pdf, 2) { canvas, w, _ ->
        var y = 68f
        y = drawSection(
          canvas,
          y,
          w,
          "Página de práctica: Probá subrayar, recuadrar y filtrar por color",
          listOf(
            "En el panel de Notas podés filtrar tus páginas marcadas por color (por ejemplo, ver solo las marcas amarillas o rojas) y compartir un resumen de todas tus notas.",
          ),
        )

        val quoteBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F4F6FA") }
        canvas.drawRoundRect(RectF(44f, y + 8f, w - 44f, y + 156f), 12f, 12f, quoteBg)

        val quotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.parseColor("#242936")
          textSize = 13.5f
        }
        val practiceLines = listOf(
          "Amarillo: ideas principales o definiciones clave para repasar rápido.",
          "Verde: ejemplos prácticos, datos confirmados o pasos completados.",
          "Celeste: fechas, nombres, referencias o conceptos técnicos.",
          "Rosa / Rojo: dudas importantes, errores frecuentes o temas de examen.",
          "Recuadro: arrastrá en diagonal sobre este bloque para encerrar un gráfico o fórmula.",
        )
        var qy = y + 36f
        for (line in practiceLines) {
          canvas.drawText(line, 62f, qy, quotePaint)
          qy += 24f
        }

        drawSection(
          canvas,
          y + 186f,
          w,
          "Atajos rápidos en tu Redmi Pad",
          listOf(
            "• Botones de Volumen (+ / -): pasá de página cómodamente con una sola mano.",
            "• Doble toque en modo lectura: acerca o aleja rápidamente al 220%.",
            "• Toque simple al centro: activa o desactiva pantalla completa sin distracciones.",
            "• Exportar: guardá una copia nueva del PDF con tus marcas o compartí el resumen de notas.",
          ),
        )
      }

      writePage(pdf, 3) { canvas, w, h ->
        var y = 70f
        y = drawSection(
          canvas,
          y,
          w,
          "Hoja libre para notas, lápiz y recuadros",
          listOf(
            "Probá dibujar con el lápiz fino, hacer recuadros o pegar notas adhesivas sobre estos renglones.",
          ),
        )
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.parseColor("#D8DEE9")
          strokeWidth = 1f
        }
        var ly = y + 26f
        while (ly < h - 64f) {
          canvas.drawLine(48f, ly, w - 48f, ly, linePaint)
          ly += 30f
        }
      }

      FileOutputStream(outFile).use { pdf.writeTo(it) }
    } finally {
      pdf.close()
    }
    outFile
  }

  private fun writePage(
    pdf: PdfDocument,
    pageNumber: Int,
    drawContent: (android.graphics.Canvas, Float, Float) -> Unit,
  ) {
    val pageW = 595
    val pageH = 842
    val info = PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create()
    val page = pdf.startPage(info)
    page.canvas.drawColor(Color.WHITE)
    drawContent(page.canvas, pageW.toFloat(), pageH.toFloat())

    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#7D8597")
      textSize = 10f
      textAlign = Paint.Align.CENTER
    }
    page.canvas.drawText("LumenPDF 2.0 • Página $pageNumber de 3", pageW / 2f, pageH - 26f, footerPaint)
    pdf.finishPage(page)
  }

  private fun drawSection(
    canvas: android.graphics.Canvas,
    startY: Float,
    pageW: Float,
    heading: String,
    paragraphs: List<String>,
  ): Float {
    val headingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#1E3A6D")
      textSize = 16.5f
      typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#2B303A")
      textSize = 12.8f
    }
    var y = startY
    canvas.drawText(heading, 48f, y, headingPaint)
    y += 23f

    val maxLineWidth = pageW - 96f
    for (p in paragraphs) {
      val words = p.split(" ")
      val line = StringBuilder()
      for (word in words) {
        val candidate = if (line.isEmpty()) word else "$line $word"
        if (bodyPaint.measureText(candidate) > maxLineWidth && line.isNotEmpty()) {
          canvas.drawText(line.toString(), 48f, y, bodyPaint)
          y += 19f
          line.clear().append(word)
        } else {
          line.clear().append(candidate)
        }
      }
      if (line.isNotEmpty()) {
        canvas.drawText(line.toString(), 48f, y, bodyPaint)
        y += 23f
      }
    }
    return y
  }
}
