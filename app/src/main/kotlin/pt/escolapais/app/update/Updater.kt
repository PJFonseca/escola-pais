package pt.escolapais.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Atualizações fora da Play Store: pergunta ao GitHub Releases se há versão nova, descarrega o APK
 * (com verificação do SHA-256) e entrega-o ao instalador do Android, que pede a confirmação e
 * recusa um APK assinado com outra chave.
 */
class Updater(
    private val context: Context,
    private val client: OkHttpClient,
    private val userAgent: String,
    private val currentVersionCode: Int,
) {
    @Volatile private var lastCheck = 0L

    /** A versão publicada se for mais recente; `null` se não há, ou falhou ([force] ignora o limite de 30 s). */
    suspend fun newer(force: Boolean = false): ReleaseInfo? = check(force).getOrNull()

    /** Como [newer], mas distingue "sem atualização" (sucesso com `null`) de falha de rede. */
    suspend fun check(force: Boolean = false): Result<ReleaseInfo?> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && now - lastCheck < THROTTLE_MS) return@withContext Result.success(null)
        lastCheck = now
        runCatching {
            val req = Request.Builder().url(ReleaseRules.LATEST_URL).header("User-Agent", userAgent).header("Cache-Control", "no-cache").build()
            client.newCall(req).execute().use { r ->
                check(r.isSuccessful) { "HTTP ${r.code}" }
                ReleaseRules.accept(r.body?.string().orEmpty(), currentVersionCode)
            }
        }
    }

    /** Descarrega o APK para a cache e confere o SHA-256. `null` se falhar ou não bater certo. */
    suspend fun download(rel: ReleaseInfo, onProgress: (Float) -> Unit = {}): File? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "atualizacao").apply { mkdirs() }
            val file = File(dir, "escola-pais-${rel.versionCode}.apk")
            // Já descarregado antes ("Mais tarde"): serve se o SHA-256 bater certo.
            if (file.exists() && sha256(file) == rel.sha256) return@runCatching file
            dir.listFiles()?.forEach { it.delete() }
            val digest = MessageDigest.getInstance("SHA-256")
            val req = Request.Builder().url(rel.url).header("User-Agent", userAgent).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val body = r.body ?: return@use null
                val total = body.contentLength()
                var done = 0L
                body.byteStream().use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                if (digest.digest().toHex() == rel.sha256) file else { file.delete(); null }
            }
        }.getOrNull()
    }

    /** O Android só entrega APKs ao instalador a quem tiver a autorização "instalar apps desconhecidas". */
    fun canInstall(): Boolean = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun askPermission() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun sha256(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; d.update(buf, 0, n) }
        }
        return d.digest().toHex()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    companion object {
        const val THROTTLE_MS = 30_000L
    }
}
