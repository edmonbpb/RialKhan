package com.rialkhan.app.ui.screens.account

/**
 * The one home for every Persian sentence the account lane shows. The verify screen and the login
 * screen both read this object; neither holds a copy of its own wording.
 *
 * A sentence lives here so the two screens cannot drift apart on the words a person reads. The
 * gateway keeps its own failure sentences (they arrive inside `AccountState.Failed.messageFa`) and a
 * screen renders what it was handed or falls back to [GENERIC_ERROR_FA]; it never invents a reason.
 *
 * Shapes to keep in mind at the call sites:
 *  - [VERIFY_BODY_FA] carries one `%s` for the address the link was sent to, so it is filled with
 *    `String.format(Locale.US, AccountStrings.VERIFY_BODY_FA, email)`.
 *  - the eye toggle's two descriptions are content descriptions only; they are never painted.
 *  - [BUSY_LABEL_FA] is the accessibility label for the small progress ring, and the text beside it.
 */
object AccountStrings {

    /** The account screen's own title, above the two tabs. */
    const val LOGIN_SCREEN_TITLE_FA = "ورود یا ثبت‌نام"

    /** The first tab's label: the sign-in side of the account screen. */
    const val SIGN_IN_TAB_FA = "ورود"

    /** The second tab's label: the register side of the account screen. */
    const val REGISTER_TAB_FA = "ثبت‌نام"

    /** The label over the e-mail field on both tabs. */
    const val EMAIL_FIELD_LABEL_FA = "نشانی ایمیل"

    /** The hint inside the empty e-mail field, telling the person what shape to type. */
    const val EMAIL_FIELD_HINT_FA = "مثلاً name@example.com"

    /** The label over the password field on both tabs. */
    const val PASSWORD_FIELD_LABEL_FA = "گذرواژه"

    /** The hint under the password field, stating the shortest password the service accepts. */
    const val PASSWORD_FIELD_HINT_FA = "دست‌کم شش نویسه."

    /** The eye button's content description while the password is hidden, i.e. the tap that shows it. */
    const val SHOW_PASSWORD_FA = "نمایش گذرواژه"

    /** The eye button's content description while the password is visible, i.e. the tap that hides it. */
    const val HIDE_PASSWORD_FA = "پنهان کردن گذرواژه"

    /** The label beside the remember-me tick on the sign-in tab. */
    const val REMEMBER_ME_FA = "مرا به خاطر بسپار"

    /** The text link under the password field on the sign-in tab only. */
    const val FORGOT_PASSWORD_FA = "گذرواژه را فراموش کرده‌ام"

    /** The Google door's button label on the register tab only. */
    const val GOOGLE_BUTTON_FA = "ثبت‌نام با حساب گوگل"

    /** The sign-in tab's submit button. The tab label is the name of the tab; this is the action. */
    const val SIGN_IN_SUBMIT_FA = "ورود به حساب"

    /** The register tab's submit button, named as an action rather than as the tab it sits on. */
    const val REGISTER_SUBMIT_FA = "ساختن حساب"

    /**
     * What the screen says in place of every form when the package carries no `google-services.json`.
     * The gateway answers [com.rialkhan.app.auth.account.AccountState.Unavailable] for every call in
     * that state, so the screen names the reason up front and disables the actions rather than letting
     * a person fill in a form whose submit can only answer the same nothing.
     */
    const val ACCOUNT_UNAVAILABLE_FA =
        "حساب کاربری روی این نصب از برنامه پیکربندی نشده است: فایل پیکربندی فایربیس " +
            "(app/google-services.json) در دسترس نیست، پس نه حسابی ساخته می‌شود و نه نشستی؛ " +
            "پیش از هر تپ، دکمه‌های این صفحه از کار افتاده‌اند."

    /**
     * The fallback the red error bar shows when nothing handed a sentence down. Byte-for-byte the
     * label `auth/GoogleSignInLauncher.kt` already uses for an answer that carried no text, so the
     * app has one such line and not two.
     */
    const val GENERIC_ERROR_FA = "خطای ناشناخته"

    /** The title of the «waiting for e-mail verification» screen. */
    const val VERIFY_TITLE_FA = "تأیید ایمیل"

    /** The body line under the title; `%s` is the address the verification link was sent to. */
    const val VERIFY_BODY_FA =
        "پیوند تأیید به نشانی %s فرستاده شد؛ روی پیوند در صندوق ورودی بزن و سپس وضعیت را بررسی کن."

    /** The verify screen's primary button: asks the gateway whether the address is verified yet. */
    const val VERIFY_CHECK_STATUS_FA = "بررسی وضعیت تأیید"

    /** The verify screen's resend button: asks for a fresh verification mail. */
    const val VERIFY_RESEND_EMAIL_FA = "دوباره فرستادن ایمیل"

    /** The verify screen's way out: drops back to the sign-in tab. */
    const val VERIFY_BACK_TO_SIGN_IN_FA = "بازگشت به ورود"

    /** The notice after a check that came back unverified. */
    const val VERIFY_STILL_UNVERIFIED_FA =
        "هنوز تأیید نشده است؛ پیوند را در صندوق ورودی باز کن و بعد دوباره بررسی کن."

    /** The notice after a resend the service accepted. */
    const val VERIFY_EMAIL_SENT_FA =
        "ایمیل تأیید دوباره فرستاده شد؛ چند دقیقه صبر کن و صندوق ورودی را ببین."

    /** The accessibility label and the visible caption for the small progress ring while an action runs. */
    const val BUSY_LABEL_FA = "در حال انجام، کمی صبر کن"

    /**
     * The Settings card's sign-out row, shown only while the ACCOUNT is signed in. It deliberately adds
     * «کاربری» to the plain «خروج از حساب» the Drive row carries (`GoogleSignInControl`), so the two
     * buttons — the account session and the Drive session — read as two different actions on one screen.
     */
    const val ACCOUNT_SIGN_OUT_FA = "خروج کامل از حساب"
}
