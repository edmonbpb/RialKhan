package com.rialkhan.app.data.model

import android.graphics.Rect

/**
 * کاندیدای استخراج‌شده برای مبلغ تراکنش از پردازشگر رسید
 *
 * @property amount عدد خامِ چاپ‌شده روی رسید (دقت ۶۴ بیتی Long)؛ واحد آن همین‌جا معلوم نیست و
 *   باید از [currencyUnit] خوانده شود. هر مصرف‌کننده‌ای پیش از تبدیل باید تومان را در ۱۰ ضرب کند؛
 *   این فیلد به‌تنهایی «ریال» نیست.
 * @property formattedText متن اصلی یا فرمت‌شده با کاما (مثلاً ۲,۵۰۰,۰۰۰)
 * @property confidence ضریب اطمینان کاندیدا بین ۰ تا ۱۰۰
 * @property boundingBox موقعیت مستطیل متن در تصویر (اختیاری)
 * @property label برچسب شناسایی‌شده مجاور (مانند «مبلغ قابل پرداخت»، «خرید»، «تخفیف»)
 * @property currencyUnit واحد پول شناسایی‌شده («ریال» یا «تومان»)؛ همان کلیدی که معنی [amount] را
 *   تعیین می‌کند. `null` یعنی موتور از مجاورت رقم هیچ واحدی پیدا نکرد — و نبودِ شاهد با «ریال بودن»
 *   یکی نیست، پس پیش‌فرض عمداً `null` است: یک حدسِ بی‌شاهد، دقیقاً یک خطای ده‌برابری است که با
 *   اطمینان خوانده می‌شود. مصرف‌کننده باید `null` را «بپرس» بفهمد، نه «ریال».
 */
data class OcrCandidate(
    val amount: Long,
    val formattedText: String,
    val confidence: Int,
    val boundingBox: Rect? = null,
    val label: String? = null,
    val currencyUnit: String? = null
)
