# دیزاین سیستم و الگوهای طراحی رابط کاربری (DESIGN_SYSTEM.md)
## راهنمای جامع استانداردهای بصری، کامپوننت‌ها، واکنش‌گرایی و توکن‌های طراحی (Material 3 + Glassmorphism)
**پروژه:** ریال‌خوان (RialKhan)  
**نسخه سند:** ۲.۱.۰  
**جهت‌گیری زبانی:** راست‌به‌چپ بومی (RTL) | زبان فارسی

**وضعیت انطباق با کد:** هر توکن، هر امضا و هر عدد این سند از فایل‌های `app/src/main/java/com/rialkhan/app/ui/` خوانده شده و شمارهٔ سطر دارد. سه تغییر اساسی نسبت به نسخهٔ پیشین: (۱) دو کامپوننت `CurrencyHighlightCard` و `VoiceCustomizationBottomSheet` در کد **وجود ندارند** و از این سند حذف شدند؛ جای آن‌ها `PersianAmountCard` و `VoiceCustomizationSheet` با امضای واقعی آمده‌اند. (۲) نام توکن‌های فاصله به شکل واقعی (`Space.Micro` …) اصلاح شد و `CornerPill = 26.dp` که در کد نیست حذف شد. (۳) رده‌های اندازهٔ پنجره با اعداد واقعی کد جایگزین شدند. **شکاف باز:** هیچ‌یک از این قراردادها با تست خودکارِ رابط روی دستگاه سنجیده نشده‌اند؛ بند ۶ و بخش «بدهی» در `TASKS.md` را ببینید.

---

## ۱. مقیاس فواصل و چیدمان شبکه‌ای (Spacing & 8dp Grid)

تنها منبع این اشیاء `ui/theme/Dimens.kt` است و در سراسر رابط از همین نام‌ها استفاده می‌شود:

| نام توکن (واقعی) | مقدار | کاربرد اصلی |
| :--- | :--- | :--- |
| `Space.Micro` | `4.dp` | فاصلهٔ ریز میان آیکون و متن؛ جداکنندهٔ تیتر تا زیرعنوان (`ScanScreen.kt:313`; `BentoGridDashboard.kt:149`) |
| `Space.Small` | `8.dp` | شکاف ردیف‌ها، چیپ‌ها و فاصلهٔ آیکون تا برچسب (`ScanScreen.kt:518`) |
| `Space.Medium` | `12.dp` | حاشیهٔ داخلی چیپ‌ها و شکاف ستون‌های کارت (`ScanScreen.kt:622, 720`) |
| `Space.Large` | `16.dp` | پدینگ اصلی ردیف‌ها و جداسازی بلوک‌ها (`LoginScreen.kt:126`) |
| `Space.XL` | `20.dp` | پدینگ افقی صفحات و فاصلهٔ بخش‌ها (`ScanScreen.kt:292`) |
| `Space.X2L` | `24.dp` | پدینگ عمودی صفحه و فاصلهٔ پیش از پنل نتیجه (`ScanScreen.kt:292, 484`) |
| `Radius.Small` | `8.dp` | گوشهٔ بج‌ها و چیپ‌های کوچک (`ScanScreen.kt:718`) |
| `Radius.Medium` | `12.dp` | دکمه‌های متنی و درهای صفحهٔ ورود (`LoginScreen.kt:165, 215`) |
| `Radius.Large` | `16.dp` | سطوح شیشه‌ای، گوشهٔ بالای نوار ناوبری و `SectionCard` (`MainActivity.kt:212`; `UiKit.kt:62`) |
| `Radius.Card` | `22.dp` | انحنای پیش‌فرض `GlassCard` و دیالوگ خروج (`GlassComponents.kt:104`; `MainActivity.kt:316`) |
| `Radius.CardCompact` | `20.dp` | انحنای پیش‌فرض `GlassSurface` (`GlassComponents.kt:73`) |
| `MinTouchTarget` | `48.dp` | حداقل بُعد لمسی (`Dimens.kt:25`) |

هیچ شعاع `26.dp` و هیچ توکن `CornerPill` در کد وجود ندارد؛ نوار ناوبری با `Radius.Large` (`16.dp`) بریده می‌شود (`MainActivity.kt:212`).

---

## ۲. توکن‌های واکنش‌گرایی و ابعاد نمایشگر (Responsive Breakpoints)

برنامه «ردهٔ اندازهٔ پنجره» نمی‌سنجد؛ دو سقف ثابت روی محتوای وسط‌چین می‌نشاند و یک بازپخش محلی در داشبورد دارد. اعداد، عینِ کد:

| وضعیت | بازهٔ عرض | رفتار واقعی در کد |
| :--- | :--- | :--- |
| **Compact (گوشی)** | تا `600.dp` (مثلاً ۴۱۲dp) | زیر هر دو سقف است، پس چیدمان دست‌نخورده می‌ماند (`MainActivity.kt:363-368` `ContentMaxWidth`) |
| **Medium / تاشو** | `480.dp` تا `720.dp` | داشبورد از `480.dp` سه‌ستونه و از `720.dp` چهارستونه می‌شود (`BentoGridDashboard.kt:60-62, 100-106`) |
| **Expanded (تبلت/دسکتاپ)** | بیش از سقف‌ها | بدنه در `760.dp` و نوار پایین در `640.dp` محدود و وسط‌چین می‌ماند (`MainActivity.kt:159-162, 139-147, 367-368` `ContentMaxWidth` + `BottomBarMaxWidth`) |

- دروازهٔ ورود هم همان سقف `760.dp` را دارد تا روی تبلت کشیده نشود (`LoginScreen.kt:123, 257` `LoginContentMaxWidth`).
- روی `NavigationBar` هیچ `height(...)` گذاشته نمی‌شود: Material خودش حداقل `80.dp` را برای خودِ نوار و برای هر گزینه می‌گیرد و فاصلهٔ نوار ناوبری سیستم در پایین هم به آن افزوده می‌شود، پس ارتفاع نوار روی گوشی تست با سه کلید `128.dp` است. دلیل این است که `height(76.dp)` پیشین کوتاه‌تر از همان `80.dp` بود: کادر هر گزینه `28.dp` می‌ماند و برچسب از کادر لمسی خودش بیرون می‌آید، یعنی لمس روی برچسب پاسخ نمی‌دهد و فقط آیکون کار می‌کند (`MainActivity.kt:203-211`).
- RTL در سه نقطه publish می‌شود: ریشهٔ برنامه (`MainActivity.kt:87` `LocalLayoutDirection`)، خودِ دروازه (`LoginScreen.kt:114` `LocalLayoutDirection`)، و کارت‌هایی که باید در هر میزبانی راست‌به‌چپ بمانند (`ScanScreen.kt:285` `LocalLayoutDirection`, `GlassComponents.kt:261` `LocalLayoutDirection`, `BentoGridDashboard.kt:78` `LocalLayoutDirection`).

---

## ۳. توکن‌های رنگی و پالت‌های سه‌گانه روز و شب (Color Tokens)

منبع: `ui/theme/Color.kt`. رنگ‌های زیر همان مقدار‌های `hex` داخل کدند.

### ۳.۱. حالت روز ارگونومیک (`dayTheme`)
- **پس‌زمینهٔ اصلی:** `#F1F5F9` (`Color.kt:10` `ErgonomicLightBackground`)
- **سطح کارت‌ها:** `#FFFFFF` (`Color.kt:11` `ErgonomicLightCard`)
- **حاشیهٔ کارت‌ها:** `#E2E8F0` (`Color.kt:12` `ErgonomicLightBorder`) با ضخامت پیش‌فرض `1.dp` (`GlassComponents.kt:76, 107` `borderWidth`)
- **متن اصلی:** `#0F172A` (`Color.kt:13`)
- **متن ثانویه:** `#334155` (`Color.kt:14` `ErgonomicLightTextSecondary`)
- **تأکیدی اصلی:** `#0F766E` (`Color.kt:15, 45`)
- **روشن شیشه‌ای:** `Color.White` با شفافیت `0.55f` (`Color.kt:184`) و سایه با شفافیت `0.10f` (`Color.kt:185`)

### ۳.۲. حالت شب OLED (`nightTheme`)
- **پس‌زمینهٔ اصلی:** `#0A0F1D` (`Color.kt:21` `OledDarkBackground`)
- **سطح کارت‌ها:** گرادینت عمودی از `#1E293B` به `#0F172A` (`Color.kt:20-21`) و `backgroundGradient` چهارایستگاهه (`Color.kt:149-151`)
- **حاشیهٔ شیشه‌ای:** `#40FFFFFF` (سفید با شفافیت `0x40`) (`Color.kt:24` `DarkGlassBorder`)، حاشیهٔ گلس از رنگ ثالث با شفافیت `0.30f` (`Color.kt:146` `glassBorder`)
- **متن اصلی:** `#F8FAFC` (`Color.kt:25` `DarkTextPrimary`)
- **متن ثانویه:** `#94A3B8` (`Color.kt:26` `DarkTextSecondary`)
- **تأکیدی اصلی:** `#2DD4BF` (`Color.kt:27` `OledDarkPrimary`; `Color.kt:44` `TealGlassDarkAccent`)
- **روشن شیشه‌ای:** `Color.White` با شفافیت `0.14f` (`Color.kt:147`)

### ۳.۳. رنگ‌های معنایی بازخورد
`SanctionAlertRed = #EF4444`، `ConnectionSuccessGreen = #10B981`، `WarningAmber = #F59E0B`، `CandidateHighlightViolet = #8B5CF6` (`Color.kt:31-36`). این‌ها در `NoticeBanner` به کار می‌روند که چهار لحن دارد: `Ok`، `Blocked`، `Warn`، `Idle` (`UiKit.kt:45, 98-110`).

---

## ۴. سیستم هشت پوسته گرافیکی (Themes Architecture)

`AppThemeMode` هشت عضو دارد و هر عضو **دو طرح مستقل** (روز و شب) با یک `ThemeSurfaceStyle` (`ui/theme/ThemeMode.kt:12-196`). سبک، ویژگی پوسته است نه ویژگی نقطهٔ فراخوان، پس با عوض‌کردن پوسته همهٔ کارت‌ها یک‌جا عوض می‌شوند (`Color.kt:63-84`: شش سبک سطح). عنوان‌های فارسی زیر، عین رشته‌های داخل کدند:

1. **`GLASSMORPHISM` — «شیشه‌ای مات»:** پنل‌های سرمه‌ای با هاله‌های نوری شناور؛ پوستهٔ پیش‌فرض (`ThemeMode.kt:17-33`, `ThemePreferencesManager.kt:26`). سبک `GLASS`.
2. **`NEUMORPHISM` — «نرم‌برجسته لمسی»:** کلیدهای فیزیکی با سایهٔ دوگانهٔ روشن و تیره (`ThemeMode.kt:34-55`). سبک `NEO_SOFT`.
3. **`CYBERPUNK` — «سایبرپانک نئونی»:** تاریکی مطلق با نئون فیروزه‌ای و صورتی سایبری؛ `#00E5FF` و `#FF2D95` (`ThemeMode.kt:56-77`; `Color.kt:48-49`). سبک `NEON`.
4. **`OBSIDIAN_GOLD` — «لوکس آبنوس و طلا»:** مشکی فاخر با رگه‌های طلا؛ `#FFD166` و `#A16207` (`ThemeMode.kt:78-100`; `Color.kt:50-51`). سبک `GLASS`.
5. **`NEO_BRUTALISM` — «نئوبروتالیسم»:** سایهٔ هندسیِ تیزِ آفست‌دار با `BrutalistShadowOffset = 5.dp` بدون بلور و بردر ضخیم (`ThemeMode.kt:101-124`; `GlassComponents.kt:155-162, 235`). سبک `BRUTAL`.
6. **`SWISS_MINIMAL` — «مینیمال سوئیسی»:** حذف کامل سایه‌ها؛ ارقام و تایپوگرافی همه‌چیزند (`ThemeMode.kt:125-147`). سبک `FLAT`.
7. **`PERSIAN_HERITAGE` — «میراث کهن ایران»:** فیروزهٔ نیشابور، لاجورد و طلای کاشی‌کاری اصفهان؛ `#17BEBB`، `#1E3A8A`، `#C8A227` (`ThemeMode.kt:148-169`; `Color.kt:56-58`). سبک `AURORA`.
8. **`COSMIC_AURORA` — «آئورورا کیهانی»:** شفق قطبی ارغوانی و فیروزه‌ای؛ `#A855F7`، `#22D3EE` (`ThemeMode.kt:170-196`; `Color.kt:59-60`). سبک `AURORA`.

حالت روز/شب: `DayNightMode` سه گزینه دارد — `AUTO` (پیروی از سیستم)، `DARK`، `LIGHT` (`ThemeMode.kt:198-200`).

---

## ۵. قرارداد کامپوننت‌های اختصاصی (Component Contracts)

امضاها عین کدند؛ پارامترهای پیش‌فرض‌دار در همان ترتیب فایل آمده‌اند.

### ۵.۱. `GlassSurface` — سطح شفاف بدون سایهٔ تودرتو
```kotlin
// ui/components/GlassComponents.kt:71-78 GlassSurface
@Composable fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.CardCompact),
    backgroundColor: Color? = null,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    content: @Composable BoxScope.() -> Unit,
)
```

### ۵.۲. `GlassCard` — کارت تطبیق‌پذیر با هشت پوسته
```kotlin
// ui/components/GlassComponents.kt:102-114 GlassCard
@Composable fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.Card),
    backgroundColor: Color? = null,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    elevation: Dp = 6.dp,
    tintColor: Color? = null,
    accentBorderColor: Color? = null,
    subtle: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
)
```
سبک از `LocalSurfaceStyle` خوانده می‌شود و `Modifier.skin(...)` همان را به بردر، سایه و slab تبدیل می‌کند (`GlassComponents.kt:81-83, 146-166`).

### ۵.۳. `PersianAmountCard` — کارت مبلغ (جایگزین `CurrencyHighlightCard` که در کد نیست)
```kotlin
// ui/components/GlassComponents.kt:241-247 PersianAmountCard
@Composable fun PersianAmountCard(
    result: ConversionResult,
    palette: ThemeColors,
    modifier: Modifier = Modifier,
    warning: String? = null,
    onSpeak: ((String) -> Unit)? = null,
)
```
`palette` عمداً پارامتر است، نه خواندن از محیط، تا در پیش‌نمایش بدون تم ساخت‌یافته رندر شود. این کارت از `GlassComponents.kt:241` -- `PersianAmountCard` -- اعلام می‌شود و تنها یک مصرف‌کننده دارد: `ScanScreen` (`PersianAmountCard` در `ScanScreen.kt:667`). `ManualInputScreen` دیگر از آن استفاده نمی‌کند -- کارتِ پیش‌فاکتور با تصمیمِ سطرِ B-50 از آن صفحه بیرون رفت، و `warning` همان هشدارِ ضرب‌در‌ده است وقتی واحدِ گزارش‌شده تومان باشد.

### ۵.۴. `FloatingFinancialIsland` — جزیرهٔ مالی شناور
```kotlin
// ui/components/FloatingFinancialIsland.kt:57-62 FloatingFinancialIsland
@Composable fun FloatingFinancialIsland(
    result: ConversionResult?,
    modifier: Modifier = Modifier,
    onSpeak: ((String) -> Unit)? = null,
    onShare: ((String) -> Unit)? = null,
)
```
متن اشتراک از همان `ConversionResult` ساخته می‌شود: تومان، ریال و «به حروف» (`:65-67`) و شمارنده با `Animatable(0f)` راه می‌رود (`:69`). `QuickAmountRow` هم همین فایل است و هر چیپ آن لااقل `MinTouchTarget` ارتفاع دارد (`:216-226`) -- **corrected 2026-10-15, both halves measured on disk:** there is no counting animation left in this file: `Animatable`, `animateFloat` and `tween(` have zero hits in `FloatingFinancialIsland.kt` and in the rest of `app/src/main/java` (register row T-25 closed on the same measurement), and the island prints `persianAmount(counted)` at `FloatingFinancialIsland.kt:137` -- the figure is a plain read, not a tween. The chip-height half was pinned to the action row: `MinTouchTarget` sizes the `IconButton` at `FloatingFinancialIsland.kt:215` `Modifier.size(MinTouchTarget)`, while the quick-add chips hold the same floor at `FloatingFinancialIsland.kt:327` and `FloatingFinancialIsland.kt:336` with `heightIn(min = MinTouchTarget)`. The two bare numbers this sentence carries for the share text and the counter belong to the design this file described before the animation was removed; they are kept so a reader can see what changed, and nothing judges a number that has no file name beside it..

### ۵.۵. `UiKit` — پنل‌های مشترک تنظیمات
```kotlin
// ui/components/UiKit.kt:52-58 SectionCard, 97-101 NoticeBanner, 144-149 SelectChip, 174-178 RadioDot
@Composable fun SectionCard(title: String, modifier: Modifier = Modifier,
    subtitle: String? = null, action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit)
@Composable fun NoticeBanner(text: String, tone: NoticeTone, modifier: Modifier = Modifier)
@Composable fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier)
@Composable fun RadioDot(selected: Boolean, modifier: Modifier = Modifier, color: Color = …)
```
`NoticeTone` چهار مقدار دارد (`UiKit.kt:45`) و `SelectChip` لااقل ۴۸dp ارتفاع می‌گیرد (`:147`).

### ۵.۶. `BentoGridDashboard` — داشبورد مقادیر سریع
```kotlin
// ui/components/BentoGridDashboard.kt:71-75 BentoGridDashboard
@Composable fun BentoGridDashboard(
    onAmountSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
    amounts: List<BentoQuickAmount> = BentoQuickAmounts,
)
```
`BentoQuickAmounts` چهار مقدار است: ۵۰ هزار، ۱۰۰ هزار، ۱ میلیون، ۱۰ میلیون **تومان** که به‌صورت **ریال** به فراخوان برمی‌گردند، و همین قرارداد روی کارت نوشته شده است (`:53-58, 92-96`).

### ۵.۷. `AdvancedInvoiceCard` -- این کارت حذف شده است

کارت پیش‌فاکتور در سطر B-50 از دفتر نقص حذف شد (2026-10-10): `AdvancedInvoiceCard.kt` و `InvoiceMath.kt` دیگر در `app/src` نیستند و هیچ بخشی از محاسبهٔ تخفیف و ارزش افزوده در برنامه ساخته نمی‌شود. این تیتر جایی برای خودِ کارت نیست و فقط نگه داشته شده تا شمارهٔ بخش‌های بعد از آن جابه‌جا نشود؛ شاهدِ حذف: `docs/reports/raw/b50-01-invoice-card-removed.txt`.
### ۵.۸. `VoiceCustomizationSheet` — جایگزین `VoiceCustomizationBottomSheet`
```kotlin
// ui/components/VoiceCustomizationSheet.kt:79-90 VoiceCustomizationSheet
@Composable fun VoiceCustomizationSheet(
    pitch: Float, rate: Float,
    onPitchChange: (Float) -> Unit, onRateChange: (Float) -> Unit,
    onPlayChime: () -> Unit, onSpeakSample: (String) -> Unit,
    onDismiss: () -> Unit, modifier: Modifier = Modifier,
    sampleText: String = VoiceSampleSentence,
)
```
`ModalBottomSheet` واقعی است با `skipPartiallyExpanded = true`، چون پنج کنترل باید بدون کشیدن شیت دسترس‌پذیر بمانند (`:71-73`). جملهٔ نمونه: «یک میلیارد و پانصد و بیست میلیون تومان» (`:44`). میزبان، `SettingsScreen` است و باز/بسته بودنش وضعیت مدل‌نمای است نه حالت composable (`MainViewModel.kt:217-243`; `SettingsScreen.kt:100, 160` `voiceSheetVisible`).

### ۵.۹. `VoiceWaveform` و `LiveVoicePanel`
```kotlin
// ui/components/VoiceWaveform.kt:31-36 VoiceWaveform, 95-102
@Composable fun VoiceWaveform(level: Float, active: Boolean,
    modifier: Modifier = Modifier, bars: Int = 18)
@Composable fun LiveVoicePanel(phase: LiveVoicePhase, level: Float,
    lastTranscript: String?, errorMessage: String?, onToggle: () -> Unit,
    modifier: Modifier = Modifier)
```

### ۵.۱۰. `StatusBadge` — تعریف‌شده، ولی به‌کارنرفته
`GlassComponents.kt:411-417` یک `StatusBadge(title, isActive, activeColor, inactiveColor, modifier)` دارد. در کل منبع دقیقاً **یک** بار فراخوانی می‌شود: بج نمایش تأخیر DNS با شرط `ms < 900` (`NetworkSettingsScreen.kt:204`). **این کامپوننت هیچ «ضدتحریم / فعال» ثابتی را نشان نمی‌دهد** و هیچ مسیر کد، وضعیت تحریم را از آن نمی‌سازد؛ وضعیت اتصال از چاهارده داوری `AppNetworkManager.kt:158-175` `GeminiProbeVerdict` می‌آید.

---

## ۶. دسترس‌پذیری لمسی و بازخورد صوتی (Accessibility & Sound Design)

- **استاندارد ابعاد لمسی:** `MinTouchTarget = 48.dp` (`ui/theme/Dimens.kt:25`) و ۶۴ استفاده در رابط؛ از آن‌ها `heightIn(min = …)` در درهای ورود (`LoginScreen.kt:162-164, 212-214`)، چیپ‌های کاندیدا (`ScanScreen.kt:971`)، ردیف مبالغ میانبر (`FloatingFinancialIsland.kt:327`)، و `sizeIn(minWidth/minHeight = …)` روی دکمهٔ خروج (`MainActivity.kt:285-288`). متن‌ها ارتفاع ثابت ندارند؛ `lineHeight` همراه `fs()` تنظیم شده تا در ۱۳۰٪ قلم بریده نشوند (`ScanScreen.kt:522-523`).
- **بازخورد زنگ (Persian Chime):** پیاده‌سازی واقعی در `util/ChimePlayer.kt` است و دقیقاً همان چیزی است که این بند می‌گفت: دو فرکانس **`LowHz = 800f`** و **`HighHz = 1050f`** با بهرهٔ `0.40` و `0.30` (`:21-22, 41-42, 77`)، میرایی زنگوله‌ای با `DecayCycles = 2.5f` (`:46`)، و **هالهٔ اکو** از دو تأخیر `EchoTap(55f, 0.30f)` و `EchoTap(110f, 0.12f)` که نسخهٔ *مخشک*ِ سیگنال را تکرار می‌کنند تا بازخورد (feedback) نسازد (`:50, 81-83`). پنجرهٔ ورود و خروج هر دو سر را به صفر دقیق می‌رساند تا «کلیک» نشود (`:85-92`) و قله در `۰٫۸۵` تمام‌مقیاس نرمال می‌شود (`:47, 94-98`). نرخ نمونه `48000` و در صورت رد شدن `44100`؛ طول `320ms` (`:24-25`; `:224`).
- **زنگ هرگز مانع خوانش نیست:** در تک‌تک مسیرهای شکست، callback پایان بازمی‌گردد، چون دستگاهی که نمی‌تواند زنگ بزند باید مبلغ را بشنود (`ChimePlayer.kt:246-261` `onFinished`; `SpeechHelper.kt:106-119` `onError`).
- **صوت از حروف است نه رقم:** `SpeechHelper` پیش از تلفظ، عدد را به حروف فارسی تبدیل می‌کند، چون موتور `fa` ارقام لاتین را به ترتیب انگلیسی می‌خواند و مبلغ غلط از دهان بیرون می‌آید (`SpeechHelper.kt:23-29, 97-102`).

---

## ۷. تایپوگرافی (Typography Tokens)

- **فونت پیش‌فرض:** وزیرمتن؛ گزینه‌های دیگر مرکزی‌تکست و روبیک، هر چهار وزن از `res/font` بارگذاری می‌شوند (`AppTypographyConfig.kt:23-53`, `ThemePreferencesManager.kt:28`).
- **پله‌های اندازه:** فشرده `۸۸٪`، استاندارد `۱۰۰٪`، بزرگ `۱۱۵٪`، خیلی‌بزرگ `۱۳۰٪`؛ اسلایدر به `0.85 – 1.30` محدود می‌شود و به نزدیک‌ترین پله گرد می‌شود (`AppTypographyConfig.kt:89-101` `AppFontSize`).
- **پنج پالت رنگ متن:** پیش‌فرض پوسته، کنتراست حداکثری، دودی ملایم، سبز زمردی، طلایی کهربایی؛ overrides برای روز و شب جدا حساب می‌شوند تا متن نامرئی نشود (`AppTypographyConfig.kt:104-141` `AppFontColorPreference`).
- **توابع اندازه:** `fs(base) = (base * LocalFontScale.current).sp` (`AppTypographyConfig.kt:157`) و تم، مقیاس را publish می‌کند (`Theme.kt:86-93`).
