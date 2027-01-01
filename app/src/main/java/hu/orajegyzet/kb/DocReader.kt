package hu.orajegyzet.kb

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Szöveg kinyerése a telefonon: PDF (Android 15+), DOCX, TXT, MD. Semmi nem hagyja el a készüléket. */
object DocReader {
    fun name(ctx: Context, uri: Uri): String =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "dokumentum"

    fun read(ctx: Context, uri: Uri, name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "pdf" -> pdf(ctx, uri)
            "docx" -> ctx.contentResolver.openInputStream(uri)!!.use { docx(it) }
            "txt", "md" -> ctx.contentResolver.openInputStream(uri)!!.use { plain(it.readBytes()) }
            else -> throw IllegalArgumentException("Ezt a fájltípust nem tudom beolvasni (.$ext). PDF, DOCX, TXT vagy MD kell.")
        }
    }

    private fun plain(b: ByteArray): String {
        val utf = String(b, Charsets.UTF_8)
        return if ('\uFFFD' in utf) String(b, charset("windows-1250")) else utf.removePrefix("\uFEFF")
    }

    private fun pdf(ctx: Context, uri: Uri): String {
        if (Build.VERSION.SDK_INT < 35) throw IllegalArgumentException("PDF beolvasásához Android 15 vagy újabb kell. Mentsd el DOCX vagy TXT formátumban.")
        val fd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw IllegalArgumentException("A fájl nem nyitható meg.")
        return fd.use {
            android.graphics.pdf.PdfRenderer(it).use { r ->
                (0 until r.pageCount).joinToString("\n") { i ->
                    r.openPage(i).use { p -> p.textContents.joinToString("\n") { c -> c.text } }
                }
            }
        }
    }

    fun docx(input: InputStream): String {
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == "word/document.xml") return docxXml(zip)
            }
        }
        throw IllegalArgumentException("Ez nem érvényes Word-dokumentum.")
    }

    private fun docxXml(input: InputStream): String {
        val p = Xml.newPullParser().apply { setInput(input, null) }
        val out = StringBuilder(); val line = StringBuilder()
        var heading = 0; var text = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            val tag = p.name?.substringAfter(':')
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (tag) {
                    "p" -> { line.clear(); heading = 0 }
                    "pStyle" -> Regex("(?i)(?:heading|cmsor|címsor)\\s*(\\d)").find(p.getAttributeValue(null, "w:val") ?: p.getAttributeValue(0) ?: "")
                        ?.let { heading = it.groupValues[1].toInt().coerceIn(1, 4) }
                    "t" -> text = true
                    "tab" -> line.append(' ')
                    "br" -> line.append('\n')
                }
                XmlPullParser.TEXT -> if (text) line.append(p.text)
                XmlPullParser.END_TAG -> when (tag) {
                    "t" -> text = false
                    "p" -> if (line.isNotBlank()) out.append(if (heading > 0) "#".repeat(heading) + " " else "").append(line).append('\n')
                }
            }
        }
        return out.toString()
    }
}
