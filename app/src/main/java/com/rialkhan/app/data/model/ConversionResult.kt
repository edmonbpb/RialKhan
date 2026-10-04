package com.rialkhan.app.data.model

/**
 * مدل داده غیرقابل‌تغییر (Immutable) نگه‌دارنده نتیجه تبدیل ریال به تومان،
 * شامل مبالغ عددی، تفکیک خرد، نگارش رسمی حروفی فارسی و مقادیر فرمت‌شده با کاما.
 *
 * @property rialAmount مبلغ ورودی به ریال (دقت ۶۴ بیتی Long)
 * @property tomanAmount جزء صحیح مبلغ تبدیل‌شده به تومان (rialAmount / 10)
 * @property remainderRial باقیمانده به ریال (rialAmount % 10 بین 0 تا 9)
 * @property tomanWords نگارش حروفی سلیس و رسمی تومان همراه با پسوند "تومان تمام" یا عبارت خرد نیم تومان
 * @property rialWords نگارش حروفی ریال ورودی همراه با پسوند "ریال تمام"
 * @property formattedToman نمایش عددی تومان با تفکیک ۳ رقمی (مثلاً "1,250,000,000" یا "9.5")
 * @property formattedRial نمایش عددی ریال با تفکیک ۳ رقمی (مثلاً "12,500,000,000")
 */
data class ConversionResult(
    val rialAmount: Long,
    val tomanAmount: Long,
    val remainderRial: Long,
    val tomanWords: String,
    val rialWords: String,
    val formattedToman: String,
    val formattedRial: String
)
