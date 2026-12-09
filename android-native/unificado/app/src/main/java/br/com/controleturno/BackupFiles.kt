package br.com.controleturno

import android.content.Context
import android.net.Uri
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BackupFiles {
    private const val FORMAT = "br.com.controleturno.backup"
    private const val VERSION = 1
    private const val ITERATIONS = 210_000
    private const val MAX_BYTES = 64 * 1024 * 1024
    private val random = SecureRandom()

    fun write(context: Context, uri: Uri, snapshot: String, password: CharArray) {
        try {
            val payload = JSONObject().put("data", JSONObject(snapshot))
                .put("created", Instant.now().toString())
                .put("cycleVersion", 1)
                .put("cycle", context.assets.open("cycle.json").bufferedReader().use { it.readText() })
                .put("c04Version", 1)
                .put("c04Codes", JSONObject().apply { C04.codes.forEach { (code, description) -> put(code, description) } })
            val envelope = pack(payload, password)
            val encoded = envelope.toString().toByteArray(Charsets.UTF_8)
            require(encoded.size <= MAX_BYTES) { "A cópia excede o limite de 64 MiB por arquivo." }
            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Não foi possível gravar no destino escolhido.")
            stream.use { it.write(encoded) }
        } finally {
            password.fill('\u0000')
        }
    }

    fun read(context: Context, uri: Uri, password: CharArray): JSONObject {
        try {
            val input = context.contentResolver.openInputStream(uri) ?: error("Não foi possível abrir a cópia.")
            val envelope = input.use { stream ->
                val buffer = ByteArray(32 * 1024)
                val output = ByteArrayOutputStream()
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    require(output.size() <= MAX_BYTES - count) { "A cópia excede o limite de 64 MiB por arquivo." }
                    output.write(buffer, 0, count)
                }
                JSONObject(output.toString("UTF-8"))
            }
            return unpack(envelope, password)
        } finally {
            password.fill('\u0000')
        }
    }

    internal fun pack(payload: JSONObject, password: CharArray): JSONObject {
        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
        val envelope = JSONObject().put("format", FORMAT).put("version", VERSION)
        if (password.isEmpty()) {
            envelope.put("protection", "none").put("payload", encode(bytes))
                .put("sha256", encode(MessageDigest.getInstance("SHA-256").digest(bytes)))
        } else {
            val salt = ByteArray(16).also(random::nextBytes)
            val iv = ByteArray(12).also(random::nextBytes)
            val encrypted = cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(bytes)
            envelope.put("protection", "aes256-gcm").put("salt", encode(salt))
                .put("iv", encode(iv)).put("payload", encode(encrypted))
        }
        return envelope
    }

    internal fun unpack(envelope: JSONObject, password: CharArray): JSONObject {
        require(envelope.optString("format") == FORMAT) { "Este arquivo não é uma cópia do Controle de Turno." }
        require(envelope.optInt("version") == VERSION) { "Versão de backup incompatível. Verifique a versão do aplicativo." }
        val stored = decode(envelope.getString("payload"))
        val clear = when (envelope.getString("protection")) {
            "none" -> stored.also {
                require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(it), decode(envelope.getString("sha256")))) {
                    "Arquivo de backup corrompido."
                }
            }
            "aes256-gcm" -> {
                require(password.isNotEmpty()) { "Informe a senha usada ao exportar esta cópia." }
                val salt = decode(envelope.getString("salt"))
                val iv = decode(envelope.getString("iv"))
                require(salt.size == 16 && iv.size == 12) { "Cabeçalho da cópia inválido." }
                try {
                    cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(stored)
                } catch (e: AEADBadTagException) {
                    throw IllegalArgumentException("Senha incorreta ou cópia danificada.", e)
                }
            }
            else -> error("Proteção de backup desconhecida.")
        }
        val payload = JSONObject(String(clear, Charsets.UTF_8))
        require(payload.getInt("cycleVersion") == 1 && payload.getInt("c04Version") == 1) {
            "A cópia utiliza outra versão da escala ou do modelo C04."
        }
        return payload.getJSONObject("data")
    }

    fun summary(obj: JSONObject): String {
        val profile = obj.optJSONObject("profile")?.optString("name").orEmpty().ifBlank { "Sem nome informado" }
        val counts = obj.keys().asSequence().mapNotNull { key ->
            val count = when (val value = obj.opt(key)) {
                is JSONArray -> value.length()
                is JSONObject -> if (key == "profile") return@mapNotNull null else value.length()
                else -> return@mapNotNull null
            }
            labels.getOrDefault(key, key) + " · " + count
        }.toList().sorted()
        return (listOf("Perfil · $profile") + counts).joinToString("\n")
    }

    private val labels = mapOf("history" to "Alterações no histórico", "records" to "Jornadas registradas",
        "groups" to "Vigências de grupo", "tolerances" to "Vigências de tolerância", "absences" to "Ausências",
        "vacations" to "Férias", "periods" to "Períodos aquisitivos", "swaps" to "Permutas",
        "uses" to "Utilizações do banco", "overrides" to "Exceções da escala",
        "alarms" to "Alarmes", "schoolHolidays" to "Férias escolares")

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try {
                Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(mode, SecretKeySpec(raw, "AES"), GCMParameterSpec(128, iv))
                    updateAAD("$FORMAT/$VERSION".toByteArray(Charsets.UTF_8))
                }
            } finally { raw.fill(0) }
        } finally { spec.clearPassword() }
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    private fun decode(value: String): ByteArray = Base64.getDecoder().decode(value)
}
