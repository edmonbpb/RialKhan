## 2026-10-03T17:38:38Z
You are teamwork_preview_explorer (M2 Offline OCR Explorer).
Your working directory is: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m2_2
Original Request: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
Scope Document: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\PROJECT.md
Test Plan: c:\Users\edmon\Desktop\rial kahn repo\TEST_PLAN.md

Investigate and produce the precise implementation blueprint for:
1. ReceiptOcrProcessor.kt in com.rialkhan.app.domain.ocr:
   - Google ML Kit Text Recognition integration (TextRecognition.getClient(...)).
   - Sensitive data filters:
     - 16-digit card numbers: \b(?:\d{4}[-\s]?){4}\b (e.g., 6037-9918-1234-5678).
     - Dates: 1[34]\d{2}[/-]\d{1,2}[/-]\d{1,2} (e.g., 1403/07/12).
     - IBANs: IR\d{24}.
     - Tracking codes and terminal IDs.
   - Multi-candidate amount detection and confidence scoring:
     - +40 points for proximity to amount keywords ("مبلغ", "مبلغ کل", "مبلغ قابل پرداخت", "خرید").
     - +30 points for proximity to currency units ("ریال", "تومان", "Rial").
     - +20 points for bounding box area / font size exceeding median.
   - Primary candidate selection and sorted alternatives list.
   - OcrCandidate and OcrResult data classes.
2. OCR unit test scenarios matching TEST_PLAN.md §2.

Write your findings to:
c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m2_2\analysis.md
And write handoff.md in your working directory.
Send message to parent when completed.
