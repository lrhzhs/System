package dev.cascade.launcher.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import org.json.JSONException
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException

/** DataStore serializer that stores [T] as JSON, encrypted with the Keystore key ([Crypto]). */
internal class EncryptedJsonSerializer<T>(
    override val defaultValue: T,
    private val encode: (T) -> JSONObject,
    private val decode: (JSONObject) -> T,
) : Serializer<T> {

    override suspend fun readFrom(input: InputStream): T {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return defaultValue
        return try {
            decode(JSONObject(String(Crypto.decrypt(bytes), Charsets.UTF_8)))
        } catch (e: GeneralSecurityException) {
            throw CorruptionException("Could not decrypt", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Unknown format", e)
        } catch (e: JSONException) {
            throw CorruptionException("Malformed", e)
        }
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        output.write(Crypto.encrypt(encode(t).toString().toByteArray(Charsets.UTF_8)))
    }
}

internal fun org.json.JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else List(length()) { getString(it) }

internal fun org.json.JSONArray?.ints(): List<Int> =
    if (this == null) emptyList() else List(length()) { getInt(it) }
