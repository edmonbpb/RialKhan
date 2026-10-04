package com.rialkhan.app.data.model

/**
 * خروجی جامع پردازش OCR رسید بانکی
 *
 * @property primaryCandidate کاندیدای برتر و منتخب سیستم با بالاترین ضریب اطمینان
 * @property alternatives سایر کاندیداهای معتبر استخراج‌شده، مرتب‌شده به ترتیب نزولی اطمینان
 * @property allCandidates لیست کامل تمامی کاندیداهای شناسایی‌شده
 * @property rawText متن خام پردازش‌شده توسط موتور OCR
 * @property filteredCardNumbers لیست شماره کارت‌های ۱۶ رقمی محافظت‌شده و فیلترشده
 * @property filteredDates لیست تاریخ‌های تراکنش فیلترشده
 * @property filteredIbans لیست شماره‌های شبای فیلترشده
 * @property filteredTrackingCodes لیست کدهای پیگیری، ارجاع و پایانه‌های فیلترشده
 */
data class OcrResult(
    val primaryCandidate: OcrCandidate?,
    val alternatives: List<OcrCandidate> = emptyList(),
    val allCandidates: List<OcrCandidate> = emptyList(),
    val rawText: String = "",
    val filteredCardNumbers: List<String> = emptyList(),
    val filteredDates: List<String> = emptyList(),
    val filteredIbans: List<String> = emptyList(),
    val filteredTrackingCodes: List<String> = emptyList()
) {
    val hasAmount: Boolean get() = primaryCandidate != null
}
