package pt.escolapais.app.ui.finance

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.escolapais.core.model.InvoiceDocument
import java.io.File

/**
 * Grava o PDF da fatura na cache da app (`cache/faturas/`, apagada ao limpar) e abre-o com um visualizador via
 * `FileProvider` (só leitura); sem visualizador, oferece partilhar. Devolve `false` se o conteúdo for inválido.
 */
internal suspend fun openInvoiceDocument(context: Context, doc: InvoiceDocument, chooserTitle: String): Boolean {
    val file = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = Base64.decode(doc.base64, Base64.DEFAULT)
            if (bytes.isEmpty()) return@runCatching null
            val dir = File(context.cacheDir, "faturas").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() } // só o último fica
            File(dir, safeName(doc.fileName)).also { it.writeBytes(bytes) }
        }.getOrNull()
    } ?: return false
    val mime = doc.mimeType?.takeIf { it.contains('/') } ?: "application/pdf"
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    return try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
        true
    } catch (_: ActivityNotFoundException) {
        runCatching {
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    chooserTitle,
                ),
            )
        }.isSuccess
    }
}

private fun safeName(name: String?): String {
    val base = name?.substringAfterLast('/')?.replace(Regex("[^A-Za-z0-9._-]"), "_")?.takeIf { it.isNotBlank() } ?: "fatura"
    return if (base.contains('.')) base else "$base.pdf"
}
