package com.negil.tasker.data

import android.content.Context
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class ServerConnectionState(
    val checking: Boolean = false,
    val configured: Boolean = false,
    val online: Boolean? = null,
    val version: Int? = null,
    val error: String? = null,
    val checkedAt: Long = 0L,
)

/**
 * Периодическая проверка доступности SFTP-сервера.
 * Пока сервер недоступен, отправка и скачивание блокируются в интерфейсе.
 */
object SftpConnectionMonitor {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(ServerConnectionState())
    val state: StateFlow<ServerConnectionState> = _state
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch {
            while (isActive) {
                checkNow(app)
                delay(60_000L)
            }
        }
    }

    fun check(context: Context) {
        scope.launch { checkNow(context.applicationContext) }
    }

    private fun checkNow(context: Context) {
        val prefs = context.getSharedPreferences("tasker_cloud", Context.MODE_PRIVATE)
        val host = prefs.getString("sftp_host", "").orEmpty()
        val port = prefs.getInt("sftp_port", 22)
        val user = prefs.getString("sftp_user", "").orEmpty()
        val password = prefs.getString("sftp_password", "").orEmpty()
        val root = prefs.getString("sftp_root", "tasker").orEmpty()
            .trim('/').ifBlank { "tasker" }
        val fingerprint = prefs.getString("sftp_fingerprint", "").orEmpty()

        if (host.isBlank() || user.isBlank() || password.isBlank()) {
            _state.value = ServerConnectionState(
                configured = false,
                online = false,
                error = "Сервер не настроен",
                checkedAt = System.currentTimeMillis(),
            )
            return
        }
        _state.value = _state.value.copy(checking = true, configured = true)
        try {
            val version = probe(host, port, user, password, root, fingerprint)
            _state.value = ServerConnectionState(
                checking = false,
                configured = true,
                online = true,
                version = version,
                checkedAt = System.currentTimeMillis(),
            )
        } catch (error: Exception) {
            _state.value = ServerConnectionState(
                checking = false,
                configured = true,
                online = false,
                error = error.message ?: error.javaClass.simpleName,
                checkedAt = System.currentTimeMillis(),
            )
        }
    }

    private fun probe(
        host: String,
        port: Int,
        user: String,
        password: String,
        root: String,
        fingerprint: String,
    ): Int? {
        val jsch = JSch()
        val session = jsch.getSession(user, host, port)
        session.setPassword(password)
        session.setConfig("StrictHostKeyChecking", "no")
        session.setConfig("FingerprintHash", "sha256")
        session.connect(12_000)
        try {
            val fp = session.getHostKey()?.getFingerPrint(jsch).orEmpty()
            if (fingerprint.isNotBlank() && fp.isNotBlank() && fingerprint != fp) {
                throw CloudException("Отпечаток ключа сервера изменился")
            }
            val channel = session.openChannel("sftp") as ChannelSftp
            channel.connect(12_000)
            try {
                val path = "$root/sync-meta.json"
                if (runCatching { channel.stat(path) }.isFailure) return null
                val temp = File.createTempFile("tasker-probe", ".json")
                return try {
                    channel.get(path, FileOutputStream(temp))
                    JSONObject(temp.readText()).optInt("version").takeIf { it > 0 }
                } finally {
                    temp.delete()
                }
            } finally {
                runCatching { channel.disconnect() }
            }
        } finally {
            runCatching { session.disconnect() }
        }
    }
}
