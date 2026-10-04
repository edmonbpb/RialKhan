# Task Assignment: Milestone 1 Explorer 2 (Room Database & DAOs Architecture)

Working Directory: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m1_2
Original Request: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\ORIGINAL_REQUEST.md
Scope Document: c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\orchestrator_1\PROJECT.md

Investigate and produce the precise implementation blueprint for:
1. `HistoryItemEntity`:
   - `@Entity(tableName = "history_items")`
   - Fields: id (primary key autoGenerate), rawAmount: String, rialAmount: Long, tomanAmount: Long, tomanWords: String, timestamp: Long, type: String ("SCAN", "MANUAL"), receiptType: String? ("RECEIPT", "INVOICE", "CARD_TO_CARD"), notes: String?
2. `ChatMessageEntity`:
   - `@Entity(tableName = "chat_messages")`
   - Fields: id (primary key autoGenerate), role: String ("USER", "ASSISTANT"), messageText: String, timestamp: Long, isVoice: Boolean, referencedAmount: Long?
3. `HistoryDao` and `ChatDao`:
   - Queries returning `Flow<List<HistoryItemEntity>>`, `Flow<List<ChatMessageEntity>>`, suspend insert, delete, clear
4. `AppDatabase`:
   - `@Database(entities = [HistoryItemEntity::class, ChatMessageEntity::class], version = 1, exportSchema = false)`
   - Abstract DAOs getters, Singleton provider pattern (`getDatabase(context)`)

Write your findings to `c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m1_2\analysis.md` and `handoff.md`.
