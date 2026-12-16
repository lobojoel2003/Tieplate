package tieplate.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import tieplate.core.api.ErrorDto
import tieplate.core.api.LoginRequest
import tieplate.core.api.LoginResponse
import tieplate.core.api.PhotoReceipt
import tieplate.core.api.PushRequest
import tieplate.core.api.PushResult
import tieplate.core.api.RecordsPage
import tieplate.core.api.RegisterKeyRequest
import tieplate.core.api.RegisterKeyResponse
import tieplate.core.ledger.Ed25519
import tieplate.core.ledger.SignedRecord
import tieplate.core.record.ReferenceData
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(
    val status: Int,
    message: String,
) : IOException(message)

/** The Tieplate server API over HTTPS. */
class ApiClient(
    baseUrl: String,
    private val token: () -> String?,
    private val http: OkHttpClient = defaultClient,
) {
    private val base = baseUrl.trimEnd('/')
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun login(
        username: String,
        password: String,
    ): LoginResponse = post("/api/v1/auth/login", LoginRequest.serializer(), LoginRequest(username.trim().lowercase(), password), LoginResponse.serializer())

    suspend fun registerKey(
        deviceId: String,
        publicKey: ByteArray,
    ): RegisterKeyResponse =
        post(
            "/api/v1/keys",
            RegisterKeyRequest.serializer(),
            RegisterKeyRequest(deviceId, Ed25519.encode(publicKey)),
            RegisterKeyResponse.serializer(),
        )

    suspend fun reference(): ReferenceData = get("/api/v1/reference", ReferenceData.serializer())

    /** Uploads records. A 409 still carries receipts for the records stored before the one refused. */
    suspend fun push(records: List<SignedRecord>): PushResult =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(PushRequest.serializer(), PushRequest(records)).toRequestBody(jsonType)
            execute(request("/api/v1/records").post(body).build(), PushResult.serializer(), allow409 = true)
        }

    suspend fun pull(
        after: Long,
        limit: Int = 500,
    ): RecordsPage = get("/api/v1/records?after=$after&limit=$limit", RecordsPage.serializer())

    suspend fun uploadPhoto(
        sha256: String,
        file: File,
        mime: String,
    ): PhotoReceipt =
        withContext(Dispatchers.IO) {
            execute(request("/api/v1/photos/$sha256").put(file.asRequestBody(mime.toMediaType())).build(), PhotoReceipt.serializer())
        }

    private suspend fun <T> get(
        path: String,
        out: KSerializer<T>,
    ): T =
        withContext(Dispatchers.IO) {
            execute(request(path).get().build(), out)
        }

    private suspend fun <I, O> post(
        path: String,
        inSer: KSerializer<I>,
        body: I,
        out: KSerializer<O>,
    ): O =
        withContext(Dispatchers.IO) {
            execute(request(path).post(json.encodeToString(inSer, body).toRequestBody(jsonType)).build(), out)
        }

    private fun request(path: String): Request.Builder =
        Request.Builder().url(base + path).apply {
            token()?.let { header("Authorization", "Bearer $it") }
            header("User-Agent", "Tieplate-Android")
        }

    private fun <T> execute(
        req: Request,
        out: KSerializer<T>,
        allow409: Boolean = false,
    ): T =
        http.newCall(req).execute().use { res ->
            val text = res.body.string()
            if (res.isSuccessful || (allow409 && res.code == 409)) return json.decodeFromString(out, text)
            val msg = runCatching { json.decodeFromString(ErrorDto.serializer(), text).error }.getOrNull() ?: "HTTP ${res.code}"
            throw ApiException(res.code, msg)
        }

    companion object {
        val defaultClient: OkHttpClient =
            OkHttpClient
                .Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build()
    }
}
