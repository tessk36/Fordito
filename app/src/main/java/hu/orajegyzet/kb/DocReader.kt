package hu.orajegyzet.kb

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Szöveg kinyerése a telefonon: PDF (Android 15+), DOCX, TXT, MD. Semmi nem hagyja el a készüléket. */
object DocReader {
    fun name(ctx: Context, uri: Uri): String =
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "dokumentum"

    /** title: a fájl saját címe, ha van (weboldalnál). */
    class Source(val name: String, val text: String, val title: String? = null)

    val SUPPORTED = setOf("pdf", "docx", "txt", "md", "html", "htm", "zip")
    private const val MAX_ENTRY = 60L * 1024 * 1024

    /** Egy fájlból egy forrás, ZIP-ből (pl. Confluence HTML-export) annyi, ahány olvasható fájl van benne. */
    fun read(ctx: Context, uri: Uri, name: String, each: (Source) -> Unit) {
        val ext = name.substringAfterLast('.', "").lowercase()
        when (ext) {
            "pdf" -> each(Source(name, pdf(ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw IllegalArgumentException("A fájl nem nyitható meg."))))
            "zip" -> ctx.contentResolver.openInputStream(uri)!!.use { zip(ctx, it, each) }
            in SUPPORTED -> each(ctx.contentResolver.openInputStream(uri)!!.use { bytes(name, it.readBytes()) })
            else -> throw IllegalArgumentException("Ezt a fájltípust nem tudom beolvasni (.$ext). PDF, DOCX, TXT, MD, HTML vagy ZIP kell.")
        }
    }

    private fun bytes(name: String, b: ByteArray): Source = when (name.substringAfterLast('.').lowercase()) {
        "docx" -> Source(name, docx(b.inputStream()))
        "html", "htm" -> plain(b).let { Source(name, TextClean.html(it), TextClean.htmlTitle(it)) }
        else -> Source(name, plain(b))
    }

    private fun zip(ctx: Context, input: InputStream, each: (Source) -> Unit) {
        var found = 0
        ZipInputStream(input.buffered()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val name = e.name.substringAfterLast('/')
                val ext = name.substringAfterLast('.', "").lowercase()
                if (e.isDirectory || ext == "zip" || ext !in SUPPORTED || name.startsWith(".") || e.size > MAX_ENTRY) continue
                val tmp = File.createTempFile("kb", ".$ext", ctx.cacheDir)
                try {
                    // a fejlécben hamis méret is állhat, ezért másolás közben is korlátozzuk
                    val size = tmp.outputStream().use { o -> val buf = ByteArray(65536); var n = 0L; while (n <= MAX_ENTRY) { val r = z.read(buf); if (r < 0) break; o.write(buf, 0, r); n += r }; n }
                    if (size > MAX_ENTRY) continue
                    runCatching { each(if (ext == "pdf") Source(name, pdf(ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY))) else bytes(name, tmp.readBytes())) }
                    found++
                } finally { tmp.delete() }
            }
        }
        if (found == 0) throw IllegalArgumentException("A ZIP-ben nincs olvasható dokumentum.")
    }

    private fun plain(b: ByteArray): String {
        val utf = String(b, Charsets.UTF_8)
        return if ('\uFFFD' in utf) String(b, charset("windows-1250")) else utf.removePrefix("\uFEFF")
    }

    private fun pdf(fd: ParcelFileDescriptor): String {
        if (Build.VERSION.SDK_INT < 35) { fd.close(); throw IllegalArgumentException("PDF beolvasásához Android 15 vagy újabb kell. Mentsd el DOCX vagy TXT formátumban.") }
        return fd.use {
            android.graphics.pdf.PdfRenderer(it).use { r ->
                TextClean.pdf((0 until r.pageCount).map { i -> r.openPage(i).use { p -> p.textContents.joinToString("\n") { c -> c.text } } })
            }
        }
    }

    /** A mappa olvasható fájljai az almappákkal; a közvetlen almappa neve lesz a téma. */
    fun folder(ctx: Context, tree: Uri): List<Triple<Uri, String, String>> {
        val out = mutableListOf<Triple<Uri, String, String>>()
        fun walk(id: String, topic: String, depth: Int) {
            if (depth > 6 || out.size >= 500) return
            ctx.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val child = c.getString(0); val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) walk(child, topic.ifEmpty { name }, depth + 1)
                    else if (name.substringAfterLast('.', "").lowercase() in SUPPORTED) out += Triple(DocumentsContract.buildDocumentUriUsingTree(tree, child), name, topic)
                }
            }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), "", 0)
        return out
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
        // táblázat: egy sor egy szövegsor, „cella | cella” alakban
        var depth = 0; val cells = mutableListOf<String>(); val cell = StringBuilder()
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            val tag = p.name?.substringAfter(':')
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (tag) {
                    "p" -> { line.clear(); heading = 0 }
                    "tr" -> if (depth++ == 0) cells.clear()
                    "tc" -> if (depth == 1) cell.clear()
                    "pStyle" -> Regex("(?i)(?:heading|cmsor|címsor)\\s*(\\d)").find(p.getAttributeValue(null, "w:val") ?: p.getAttributeValue(0) ?: "")
                        ?.let { heading = it.groupValues[1].toInt().coerceIn(1, 4) }
                    "t" -> text = true
                    "tab" -> line.append(' ')
                    "br" -> line.append('\n')
                }
                XmlPullParser.TEXT -> if (text) line.append(p.text)
                XmlPullParser.END_TAG -> when (tag) {
                    "t" -> text = false
                    "tc" -> if (depth == 1) cells += cell.toString().trim()
                    "tr" -> if (--depth == 0 && cells.any { it.isNotEmpty() }) out.append(cells.joinToString(" | ")).append('\n')
                    "p" -> if (depth > 0) { if (line.isNotBlank()) cell.append(line.toString().replace('\n', ' ').trim()).append(' ') }
                        else if (line.isNotBlank()) out.append(if (heading > 0) "#".repeat(heading) + " " else "").append(line).append('\n')
                }
            }
        }
        return out.toString()
    }
}
