package com.rialkhan.app.data.network

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

sealed class GeminiResult {
    data class Success(val text: String, val usageTokens: Int = 0) : GeminiResult()
    data class Error(val errorMessage: String, val isSanctionBlocked: Boolean = false) : GeminiResult()
}

// Request Models
data class GeminiRequestBody(
    @SerializedName("contents") val contents: List<GeminiContent>,
    @SerializedName("system_instruction") val systemInstruction: GeminiContent? = null,
    @SerializedName("generationConfig") val generationConfig: GenerationConfig? = null
)

data class GeminiContent(
    @SerializedName("role") val role: String = "user",
    @SerializedName("parts") val parts: List<GeminiPart>
)

sealed class GeminiPart {
    data class TextPart(
        @SerializedName("text") val text: String
    ) : GeminiPart()

    data class InlineDataPart(
        @SerializedName("inline_data") val inlineData: InlineData
    ) : GeminiPart()
}

data class InlineData(
    @SerializedName("mime_type") val mimeType: String,
    @SerializedName("data") val base64Data: String
)

data class GenerationConfig(
    @SerializedName("temperature") val temperature: Double = 0.4,
    @SerializedName("maxOutputTokens") val maxOutputTokens: Int = 2048
)

// Response Models
data class GeminiResponseBody(
    @SerializedName("candidates") val candidates: List<GeminiCandidate>?,
    @SerializedName("usageMetadata") val usageMetadata: UsageMetadata?,
    @SerializedName("error") val error: GeminiApiError?
)

data class GeminiCandidate(
    @SerializedName("content") val content: GeminiCandidateContent?
)

data class GeminiCandidateContent(
    @SerializedName("parts") val parts: List<GeminiResponsePart>?,
    @SerializedName("role") val role: String?
)

data class GeminiResponsePart(
    @SerializedName("text") val text: String?
)

data class UsageMetadata(
    @SerializedName("promptTokenCount") val promptTokenCount: Int = 0,
    @SerializedName("candidatesTokenCount") val candidatesTokenCount: Int = 0,
    @SerializedName("totalTokenCount") val totalTokenCount: Int = 0
)

data class GeminiApiError(
    @SerializedName("code") val code: Int?,
    @SerializedName("message") val message: String?,
    @SerializedName("status") val status: String?
)

class GeminiClient(
    private val networkManager: AppNetworkManager,
    private val gson: Gson = Gson()
) {
    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        const val FALLBACK_MODEL = "gemini-1.5-flash"

        val FINANCIAL_SYSTEM_INSTRUCTION = """
شما دستیار هوشمند و تحلیل‌گر ارشد مالی در اپلیکیشن تخصصی «ریال‌خوان» هستید.
وظیفه اصلی شما:
۱. تبدیل فوق‌العاده دقیق و بدون ابهام مبالغ بین «ریال» و «تومان» (هر ۱۰ ریال = ۱ تومان).
۲. شفاف‌سازی ابهامات بانکی برای کاربران، خصوصاً رفع خطای متداول جابجایی صفرها در مبالغ فیش‌های پایا، ساتنا، چک‌های صیادی و قراردادها.
۳. در صورت مواجهه با تصویر یا متن فیش و چک بانکی:
   - مبلغ اصلی را تفکیک کنید.
   - نام بانک، شماره پیگیری، تاریخ، شماره حساب یا شبا و طرفین تراکنش را استخراج و مرتب بیان کنید.
   - اگر ابهامی در تشخیص رقم وجود دارد (مانند خط‌خوردگی یا تفاوت بین رقم و حروف)، آن را با هشدار صریح به کاربر یادآوری کنید.
۴. لحن شما همواره فارسی، روان، مودبانه، مطمئن و از دید یک کارشناس خبره بانکی و مالی در ایران است.
""".trimIndent()
    }

    suspend fun generateResponse(
        apiKey: String,
        prompt: String,
        imageBase64: String? = null,
        imageMimeType: String = "image/jpeg",
        model: String = DEFAULT_MODEL
    ): GeminiResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext GeminiResult.Error("کلید API جِمینای تعریف نشده است. لطفاً در بخش تنظیمات کلید معتبر وارد کنید.")
        }

        val parts = mutableListOf<GeminiPart>()
        if (!imageBase64.isNullOrBlank()) {
            parts.add(GeminiPart.InlineDataPart(InlineData(imageMimeType, imageBase64)))
        }
        parts.add(GeminiPart.TextPart(prompt))

        val requestBody = GeminiRequestBody(
            contents = listOf(
                GeminiContent(role = "user", parts = parts)
            ),
            systemInstruction = GeminiContent(
                role = "system",
                parts = listOf(GeminiPart.TextPart(FINANCIAL_SYSTEM_INSTRUCTION))
            ),
            generationConfig = GenerationConfig(temperature = 0.3, maxOutputTokens = 2048)
        )

        val json = gson.toJson(requestBody)
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body = json.toRequestBody(mediaType)

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val request = Request.Builder()
            .url(url)
            .post(body)
            .header("Content-Type", "application/json")
            .build()

        try {
            val response = networkManager.getClient().newCall(request).execute()
            val responseStr = response.body?.string() ?: ""
            val code = response.code

            if (code == 403) {
                val isSanction = responseStr.contains("User location is not supported", ignoreCase = true) ||
                        responseStr.contains("country", ignoreCase = true)
                return@withContext GeminiResult.Error(
                    errorMessage = if (isSanction) {
                        "خطای دسترسی جغرافیایی گوگل (تحریم ۴۰۳). لطفاً تنظیمات دی‌ان‌اس ضدتحریم (شکن یا الکترو) را فعال کنید."
                    } else {
                        "خطای مجوز ۴۰۳: کلید API نامعتبر است یا دسترسی به جِمینای محدود شده است."
                    },
                    isSanctionBlocked = isSanction
                )
            }

            if (!response.isSuccessful) {
                val errorParsed = try {
                    gson.fromJson(responseStr, GeminiResponseBody::class.java)?.error?.message
                } catch (_: Exception) {
                    null
                }
                return@withContext GeminiResult.Error(
                    errorMessage = errorParsed ?: "خطای سرور گوگل جِمینای (کد $code): $responseStr"
                )
            }

            val parsed = gson.fromJson(responseStr, GeminiResponseBody::class.java)
            val candidateText = parsed?.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text

            if (candidateText != null) {
                val totalTokens = parsed.usageMetadata?.totalTokenCount ?: 0
                GeminiResult.Success(text = candidateText, usageTokens = totalTokens)
            } else {
                GeminiResult.Error("پاسخ متنی از مدل دریافت نشد.")
            }
        } catch (e: Exception) {
            GeminiResult.Error("خطا در ارتباط با جِمینای: ${e.localizedMessage ?: e.message}")
        }
    }
}
