package com.negil.tasker.data

import android.content.Context
import android.content.SharedPreferences
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpProgressMonitor
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class BatchDownloadResult(
    val downloaded: List<String>,
    val failed: List<String>,
)

class SftpSync(
    context: Context,
    private val repository: TaskerRepository,
    private val prefs: SharedPreferences,
) {
    private val appContext = context.applicationContext

    fun isConfigured(): Boolean = host().isNotBlank() && user().isNotBlank() &&
        password().isNotBlank()

    val lastManifest: CloudManifest?
        get() = prefs.getString("sftp_manifest", null)?.let { raw ->
            runCatching { parseManifest(JSONObject(raw)) }.getOrNull()
        }

    fun host(): String = prefs.getString("sftp_host", "").orEmpty()
    fun port(): Int = prefs.getInt("sftp_port", 22)
    fun user(): String = prefs.getString("sftp_user", "").orEmpty()
    fun password(): String = prefs.getString("sftp_password", "").orEmpty()
    fun root(): String = prefs.getString("sftp_root", "tasker").orEmpty().trim().trim('/')
    fun fingerprint(): String = prefs.getString("sftp_fingerprint", "").orEmpty()

    fun clearFingerprint() {
        prefs.edit().remove("sftp_fingerprint").apply()
    }

    fun localVersion(): Int = lastManifest?.version ?: -1

    fun hasLocalChanges(): Boolean {
        val stored = prefs.getString("sftp_local_fingerprint", null) ?: return true
        return stored != repository.localDataFingerprint()
    }

    fun recordSync(version: Int, fingerprint: String) {
        prefs.edit().putString("sftp_local_fingerprint", fingerprint).apply()
    }

    fun lazyAttachments(): Boolean = prefs.getBoolean("lazy_attachments", true)

    fun setLazyAttachments(value: Boolean) {
        prefs.edit().putBoolean("lazy_attachments", value).apply()
    }

    fun save(host: String, port: Int, user: String, password: String, root: String) {
        prefs.edit()
            .putString("sftp_host", host.trim())
            .putInt("sftp_port", port.coerceIn(1, 65535))
            .putString("sftp_user", user.trim())
            .putString("sftp_password", password)
            .putString("sftp_root", root.trim().trim('/'))
            .apply()
    }

    suspend fun test(): String = withContext(Dispatchers.IO) {
        withClient { client, _, fp ->
            val dir = root().ifBlank { "tasker" }
            ensureDirs(client, listOf(dir, "$dir/tasker_files"))
            if (fingerprint().isBlank()) {
                prefs.edit().putString("sftp_fingerprint", fp).apply()
            }
            "SSH-соединение установлено"
        }
    }

    suspend fun downloadMany(
        relatives: List<String>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): BatchDownloadResult = withContext(Dispatchers.IO) {
        if (relatives.isEmpty()) return@withContext BatchDownloadResult(emptyList(), emptyList())
        val base = root().ifBlank { "tasker" }
        val downloaded = mutableListOf<String>()
        val failed = mutableListOf<String>()
        withClient { client, _, _ ->
            val manifest = lastManifest ?: readManifest(client, "$base/sync-meta.json")
            var done = 0
            for (relative in relatives) {
                val target = TaskerRepository.safeAttachment(repository.filesDir, relative)
                if (target == null) {
                    failed += relative
                    done++
                    onProgress(done, relatives.size)
                    continue
                }
                if (!target.isFile) {
                    val remotePath = manifest?.files
                        ?.firstOrNull { it.storagePath == relative }
                        ?.remotePath
                        ?: File(relative).name
                    val full = "$base/tasker_files/$remotePath"
                    if (!exists(client, full)) {
                        failed += relative
                    } else {
                        runCatching {
                            target.parentFile?.mkdirs()
                            client.get(full, FileOutputStream(target), progressMonitor { })
                        }.onSuccess {
                            downloaded += relative
                        }.onFailure {
                            failed += relative
                        }
                    }
                }
                done++
                onProgress(done, relatives.size)
            }
        }
        BatchDownloadResult(downloaded, failed)
    }

    suspend fun remoteVersion(): Int? = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext null
        runCatching {
            withClient { client, _, _ ->
                readManifest(client, "${root().ifBlank { "tasker" }}/sync-meta.json")?.version
            }
        }.getOrNull()
    }

    suspend fun downloadAttachment(relative: String): File = withContext(Dispatchers.IO) {
        val target = TaskerRepository.safeAttachment(repository.filesDir, relative)
            ?: throw CloudException("Некорректный путь вложения")
        if (target.isFile) return@withContext target
        val base = root().ifBlank { "tasker" }
        withClient { client, _, _ ->
            val manifest = lastManifest ?: readManifest(client, "$base/sync-meta.json")
            val remotePath = manifest?.files
                ?.firstOrNull { it.storagePath == relative }
                ?.remotePath
                ?: File(relative).name
            val full = "$base/tasker_files/$remotePath"
            if (!exists(client, full)) {
                throw CloudException("На SFTP-сервере нет файла $remotePath")
            }
            target.parentFile?.mkdirs()
            client.get(full, FileOutputStream(target), progressMonitor { })
        }
        target
    }

    suspend fun send(onProgress: (SyncProgressInfo) -> Unit = {}): CloudManifest {
        val snapshot = repository.createSnapshot()
        try {
            return withClient { client, _, _ ->
                val base = root().ifBlank { "tasker" }
                ensureDirs(client, listOf(base, "$base/tasker_files"))
                val remoteManifest = readManifest(client, "$base/sync-meta.json")
                val plans = planFiles(remoteManifest, snapshot)
                val allPaths = plans.map { it.remotePath }
                if (allPaths.toSet().size != allPaths.size) {
                    throw CloudException("В облаке несколько файлов получили одинаковый путь")
                }
                val missingLocal = plans.filter { it.local == null }
                val absent = missingLocal.filter {
                    !exists(client, "$base/tasker_files/${it.remotePath}")
                }
                if (absent.isNotEmpty()) {
                    throw CloudException(
                        "Ленивые вложения отсутствуют локально и на сервере: " +
                            absent.take(3).joinToString { it.remotePath },
                    )
                }
                val totalBytes = plans.sumOf { plan ->
                    plan.local?.length()
                        ?: size(client, "$base/tasker_files/${plan.remotePath}")
                }
                var done = missingLocal.size
                var bytesDone = missingLocal.sumOf {
                    size(client, "$base/tasker_files/${it.remotePath}")
                }
                onProgress(SyncProgressInfo("Файлы", done, plans.size, bytesDone, totalBytes))
                val folderNames = plans.map { it.remotePath.substringBeforeLast('/', "") }
                    .filter { it.isNotBlank() }
                    .distinct()
                ensureDirs(client, folderNames.map { "$base/tasker_files/$it" })
                for (plan in plans) {
                    val file = plan.local ?: continue
                    val remotePath = "$base/tasker_files/${plan.remotePath}"
                    val existing = size(client, remotePath)
                    if (existing == file.length()) {
                        // Размер совпал — считаем неизменённым (SFTP не даёт MD5).
                        done++
                        bytesDone += file.length()
                        onProgress(
                            SyncProgressInfo("Файлы", done, plans.size, bytesDone, totalBytes),
                        )
                        continue
                    }
                    ensureDirs(client, listOf(remotePath.substringBeforeLast('/', "")))
                    client.put(
                        FileInputStream(file),
                        remotePath,
                        progressMonitor { sent ->
                            onProgress(
                                SyncProgressInfo(
                                    "Файлы",
                                    done,
                                    plans.size,
                                    bytesDone + sent,
                                    totalBytes,
                                ),
                            )
                        },
                        ChannelSftp.OVERWRITE,
                    )
                    done++
                    bytesDone += file.length()
                    onProgress(
                        SyncProgressInfo("Файлы", done, plans.size, bytesDone, totalBytes),
                    )
                }
                onProgress(SyncProgressInfo("База данных"))
                val dbBytes = snapshot.database.readBytes()
                val checksum = sha256Hex(dbBytes)
                client.put(
                    FileInputStream(snapshot.database),
                    "$base/tasker.db",
                    progressMonitor { },
                    ChannelSftp.OVERWRITE,
                )
                onProgress(SyncProgressInfo("Манифест"))
                val manifest = CloudManifest(
                    version = (remoteManifest?.version ?: 0) + 1,
                    device = android.os.Build.MODEL.ifBlank { "Android" },
                    updatedAt = nowIso(),
                    sha256 = checksum,
                    size = dbBytes.size.toLong(),
                    schema = 5,
                    attachments = plans.size,
                    attachmentsSize = totalBytes,
                    provider = "sftp",
                    files = plans.map { plan ->
                        CloudFileEntry(
                            storagePath = plan.attachment.storagePath,
                            remotePath = plan.remotePath,
                            size = plan.local?.length()
                                ?: size(client, "$base/tasker_files/${plan.remotePath}"),
                        )
                    },
                )
                writeManifest(client, "$base/sync-meta.json", manifest)
                prefs.edit()
                    .putString("sftp_manifest", manifestToJson(manifest))
                    .apply()
                manifest
            }
        } finally {
            snapshot.cleanup()
        }
    }

    suspend fun receive(
        lazyAttachments: Boolean = false,
        onProgress: (SyncProgressInfo) -> Unit = {},
    ): CloudReceiveResult {
        val rootDir = File(appContext.cacheDir, "tasker-sftp-${System.currentTimeMillis()}")
        rootDir.mkdirs()
        return try {
            withClient { client, _, _ ->
                val base = root().ifBlank { "tasker" }
                onProgress(SyncProgressInfo("Манифест"))
                val manifest = readManifest(client, "$base/sync-meta.json")
                    ?.validated()
                    ?: throw CloudException("На SFTP-сервере нет резервной копии Tasker")
                val dbFile = File(rootDir, "tasker.db")
                val filesRoot = File(rootDir, "tasker_files")
                onProgress(SyncProgressInfo("База данных"))
                client.get("$base/tasker.db", FileOutputStream(dbFile), progressMonitor { })
                val dbPaths = readStoragePaths(dbFile)
                val mapping = manifest.files.takeIf { it.isNotEmpty() }
                    ?.associate { it.storagePath to it.remotePath }
                if (mapping != null && dbPaths != null && mapping.keys != dbPaths.toSet()) {
                    throw CloudException("Манифест не содержит все вложения базы")
                }
                val storagePaths = mapping?.keys?.toList() ?: dbPaths
                filesRoot.mkdirs()
                if (storagePaths != null) {
                    val totalBytes = storagePaths.sumOf { relative ->
                        manifest.files.firstOrNull { it.storagePath == relative }?.size ?: 0L
                    }
                    // Сохраняем уже существующие локальные файлы, совпадающие по
                    // размеру, чтобы добавленные с телефона вложения не исчезали
                    // и не скачивались повторно.
                    val toDownload = mutableListOf<String>()
                    var preserved = 0
                    for (relative in storagePaths) {
                        val local = TaskerRepository.safeAttachment(repository.filesDir, relative)
                        val expected = manifest.files.firstOrNull { it.storagePath == relative }?.size ?: 0L
                        val target = TaskerRepository.safeAttachment(filesRoot, relative)
                            ?: throw CloudException("Некорректный путь вложения: $relative")
                        if (local?.isFile == true && local.length() == expected) {
                            target.parentFile?.mkdirs()
                            local.copyTo(target, overwrite = true)
                            preserved++
                        } else if (!lazyAttachments) {
                            toDownload += relative
                        }
                    }
                    if (!lazyAttachments) {
                        var received = preserved
                        var receivedBytes = 0L
                        for (relative in toDownload) {
                            val remotePath = mapping?.get(relative) ?: File(relative).name
                            val target = TaskerRepository.safeAttachment(filesRoot, relative)
                                ?: throw CloudException("Некорректный путь вложения: $relative")
                            target.parentFile?.mkdirs()
                            client.get(
                                "$base/tasker_files/$remotePath",
                                FileOutputStream(target),
                                progressMonitor { sent ->
                                    onProgress(
                                        SyncProgressInfo(
                                            "Файлы",
                                            received,
                                            storagePaths.size,
                                            receivedBytes + sent,
                                            totalBytes,
                                        ),
                                    )
                                },
                            )
                            receivedBytes += target.length()
                            received++
                            onProgress(
                                SyncProgressInfo("Файлы", received, storagePaths.size, receivedBytes, totalBytes),
                            )
                        }
                    }
                }
                repository.replaceFromSnapshot(dbFile, filesRoot)
                prefs.edit()
                    .putString("sftp_manifest", manifestToJson(manifest))
                    .apply()
                if (lazyAttachments) {
                    CloudReceiveResult(0, storagePaths?.size ?: 0, true)
                } else {
                    val count = storagePaths?.size ?: 0
                    CloudReceiveResult(count, count, false)
                }
            }
        } finally {
            rootDir.deleteRecursively()
        }
    }

    private fun <T> withClient(block: (ChannelSftp, Session, String) -> T): T {
        val jsch = JSch()
        val session = jsch.getSession(user(), host(), port())
        session.setPassword(password())
        session.setConfig("StrictHostKeyChecking", "no")
        session.setConfig("FingerprintHash", "sha256")
        session.connect(15_000)
        val fp = session.getHostKey()?.getFingerPrint(jsch).orEmpty()
        val pinned = fingerprint()
        if (pinned.isNotBlank() && fp.isNotBlank() && pinned != fp) {
            runCatching { session.disconnect() }
            throw CloudException(
                "Отпечаток ключа сервера изменился: $fp (ожидался $pinned)",
            )
        }
        val channel = session.openChannel("sftp") as ChannelSftp
        channel.connect(15_000)
        try {
            return block(channel, session, fp)
        } finally {
            runCatching { channel.disconnect() }
            runCatching { session.disconnect() }
        }
    }

    private fun ensureDirs(client: ChannelSftp, paths: List<String>) {
        for (path in paths.distinct()) {
            if (path.isBlank()) continue
            runCatching { client.stat(path) }.getOrElse {
                try {
                    client.mkdir(path)
                } catch (_: Exception) {
                    // уже создана параллельно/или является родителем
                }
            }
        }
    }

    private fun exists(client: ChannelSftp, path: String): Boolean =
        runCatching { client.stat(path) }.isSuccess

    private fun size(client: ChannelSftp, path: String): Long =
        runCatching { client.lstat(path).size }.getOrDefault(0L)

    private fun readManifest(client: ChannelSftp, path: String): CloudManifest? {
        val file = File.createTempFile("tasker-sftp-manifest", ".json")
        return try {
            if (!exists(client, path)) return null
            client.get(path, FileOutputStream(file), progressMonitor { })
            parseManifest(JSONObject(file.readText()))
        } finally {
            file.delete()
        }
    }

    private fun writeManifest(client: ChannelSftp, path: String, manifest: CloudManifest) {
        val temp = File.createTempFile("tasker-sftp-manifest", ".json")
        try {
            temp.writeText(manifestToJson(manifest))
            client.put(FileInputStream(temp), path, progressMonitor { }, ChannelSftp.OVERWRITE)
        } finally {
            temp.delete()
        }
    }

    private fun parseManifest(json: JSONObject): CloudManifest = CloudManifest(
        version = json.optInt("version"),
        device = json.optString("device"),
        updatedAt = json.optString("updated_at").takeIf { it.isNotBlank() },
        sha256 = json.optString("sha256").takeIf { it.isNotBlank() },
        size = json.optLong("size"),
        schema = json.optInt("schema"),
        attachments = json.optInt("attachments"),
        attachmentsSize = json.optLong("attachments_size"),
        provider = json.optString("provider", "sftp"),
        files = parseFiles(json),
    )

    private fun manifestToJson(manifest: CloudManifest): String = JSONObject().apply {
        put("format", 1)
        put("provider", "sftp")
        put("version", manifest.version)
        put("device", manifest.device)
        put("updated_at", manifest.updatedAt)
        put("sha256", manifest.sha256)
        put("size", manifest.size)
        put("schema", manifest.schema)
        put("attachments", manifest.attachments)
        put("attachments_size", manifest.attachmentsSize)
        if (manifest.files.isNotEmpty()) {
            put(
                "files",
                JSONArray().apply {
                    manifest.files.forEach { entry ->
                        put(
                            JSONObject().apply {
                                put("storage_path", entry.storagePath)
                                put("remote_path", entry.remotePath)
                                put("size", entry.size)
                            },
                        )
                    }
                },
            )
        }
    }.toString(2)

    private fun parseFiles(json: JSONObject): List<CloudFileEntry> {
        val array = json.optJSONArray("files") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val storage = item.optString("storage_path")
                val remote = item.optString("remote_path")
                if (storage.isNotBlank() && remote.isNotBlank()) {
                    add(CloudFileEntry(storage, remote, item.optLong("size")))
                }
            }
        }
    }

    private fun readStoragePaths(dbFile: File): List<String>? {
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(
            dbFile.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY,
        )
        return try {
            val columns = db.rawQuery("PRAGMA table_info(attachments)", null).use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                    }
                }
            }
            if ("storage_path" !in columns) return null
            db.rawQuery("SELECT storage_path FROM attachments", null).use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
        } finally {
            db.close()
        }
    }

    private fun progressMonitor(onBytes: (Long) -> Unit): SftpProgressMonitor =
        object : SftpProgressMonitor {
            override fun init(op: Int, src: String, dest: String, max: Long) {}
            override fun count(count: Long): Boolean {
                onBytes(count)
                return true
            }

            override fun end() {}
        }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun nowIso(): String = java.text.SimpleDateFormat(
        "yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US,
    ).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
}
