package com.rialkhan.app.data.model

import android.graphics.Rect

/**
 * کاندیدای استخراج‌شده برای مبلغ تراکنش از پردازشگر رسید
 *
 * @property amount مبلغ عددی خالص به ریال (دقت ۶۴ بیتی Long)
 * @property formattedText متن اصلی یا فرمت‌شده با کاما (مثلاً ۲,۵۰۰,۰۰۰)
 * @property confidence ضریب اطمینان کاندیدا بین ۰ تا ۱۰۰
 * @property boundingBox موقعیت مستطیل متن در تصویر (اختیاری)
 * @property label برچسب شناسایی‌شده مجاور (مانند «مبلغ قابل پرداخت»، «خرید»، «تخفیف»)
 * @property currencyUnit واحد پول شناسایی‌شده («ریال» یا «تومان»)
 */
data class OcrCandidate(
    val amount: Long,
    val formattedText: String,
    val confidence: Int,
    val boundingBox: Rect? = null,
    val label: String? = null,
    val currencyUnit: String? = "ریال"
)
