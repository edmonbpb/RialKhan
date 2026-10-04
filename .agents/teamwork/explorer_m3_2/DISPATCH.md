## 2026-10-04T07:31:37Z
You are Explorer 2 for Milestone 3 (Gemini 2.5 Flash Financial Assistant Service) in the native Android app RialKhan (com.rialkhan.app).
Your working directory is: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m3_2\

Mandatory inputs to read:
- ORIGINAL_REQUEST.md: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
- PROJECT.md: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\PROJECT.md
- SPEC.md and PRD.md in repo root.

Your task:
Investigate and design the exact technical specification, classes, and algorithms for:
1. `GeminiChatService`:
   - Direct OkHttp / Kotlinx.serialization or Moshi/Gson JSON client targeting Google Gemini API (`gemini-2.5-flash`).
   - Endpoint: `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key={API_KEY}`.
   - Request and response data classes (Contents, Parts, text, inlineData for Base64 images).
2. Persian Financial Prompt Engineering:
   - System instruction specifically engineered for Iranian financial context:
     - Clear distinction between Rial (ریال) and Toman (تومان) - 10:1 ratio.
     - Interpreting receipt photos, detecting line items, totals, vat/tax, discounts, terminal numbers.
     - Detecting price traps, anomaly detection, currency conversion explanation in natural, polite Persian.
3. Receipt Image Analysis:
   - Compressing Bitmap/Uri to JPEG Base64 and packaging into Gemini multi-modal `inlineData`.
   - Parsing structured response from Gemini into extracted amount, merchant, date, items, and verification notes.
4. Integration with Room `ChatRepository`:
   - Storing user and assistant messages in `ChatMessageEntity`.
   - Streaming or coroutine suspend function returning `Result<String>` with granular error handling (HTTP 403 sanction detection with suggestion to enable Shecan/Electro DNS, 400 invalid key, 429 rate limit).
5. JVM Unit test strategy with mock web responses for chat and receipt analysis.

Deliver your findings in `c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m3_2\handoff.md` and send a completion message back.
