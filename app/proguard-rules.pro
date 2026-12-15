# R8 rules for release builds.
#
# Release ships shrunk (`app/build.gradle.kts`, release build type), and this app has two reflective
# edges: Gson, for the Gemini JSON shapes and for the Drive backup document, and Room, for the local
# tables. Every rule below is tied to one of those edges. Library consumer rules are not copied here:
# Gson, Room, OkHttp, Firebase Auth, Credential Manager, Camera and Biometric each ship theirs inside
# their AAR/jar, so no blanket `-keep class com.google.**` belongs in this file.

# Reflective readers rebuild generic types and annotation values from the class file, so these
# attributes must survive shrinking: Gson resolves List<T> element types from Signature and the wire
# names from annotations, while InnerClasses/EnclosingMethod keep nested model types readable.
-keepattributes Signature,*Annotation*,EnclosingMethod,InnerClasses

# ---- Gson: the Gemini request/response models ----
# `data.network.**` holds every shape this app writes to or reads from Google's JSON. Gson walks the
# fields reflectively and takes collection element types from their signatures; a renamed or dropped
# member turns a 200 answer into "no text" at runtime instead of a parsed result.
-keep class com.rialkhan.app.data.network.** { *; }
-keepclassmembers class com.rialkhan.app.data.network.** { <fields>; }

# The receipt parser's answer body, built reflectively in ReceiptVisionScanner.parseModelJson.
-keep class com.rialkhan.app.domain.vision.GeminiReceiptPayload { *; }

# The second witness's answer body, built reflectively in ReceiptVisionScanner.parseSecondWitnessAmount.
# It is a private nested type inside the companion, so R8 would otherwise strip or rename it; Gson
# instantiates it and reads its annotated `amount` field, and losing either turns a real second
# reading into "no witness" instead of a parsed amount.
-keep class com.rialkhan.app.domain.vision.ReceiptVisionScanner$Companion$SecondWitnessPayload { *; }
-keepclassmembers class com.rialkhan.app.domain.vision.ReceiptVisionScanner$Companion$SecondWitnessPayload { <fields>; }

# ---- Gson: the Drive backup document and the rows inside it ----
# BackupPayload is what a push writes and a restore reads; its generic lists only survive through
# the Signature attribute kept above.
-keep class com.rialkhan.app.auth.BackupPayload { *; }

# These entities are members of that document, and unlike the network models their fields carry no
# @SerializedName: the field names ARE the JSON keys of every backup already in a user's Drive.
# Losing a name makes old documents unreadable and new ones foreign to an older build.
-keep class com.rialkhan.app.data.local.entity.** { *; }
-keepclassmembers class com.rialkhan.app.data.local.entity.** { <fields>; }

# ---- Room ----
# Room loads the generated `AppDatabase_Impl` from a class name built at runtime, and the generated
# DAO implementations sit beside the interfaces in these packages. The database class lives here as
# well, with the hand-written migration it registers, so the package keep covers both lookups.
-keep class com.rialkhan.app.data.local.** { *; }

# ---- LiteRT-LM JNI ----
# litertlm-android 0.20.1 ships no consumer rules, yet liblitertlm_jni.so looks up these classes by
# exact name with FindClass and exports Java_com_google_ai_edge_litertlm_LiteRtLmJni_* symbols.
# Keep only the JNI boundary types (and InputData's nested payloads), not the whole package: native
# engine-init failures (e.g. GPU) must still throw LiteRtLmJniException so LocalGemmaClient can
# fall back to CPU instead of hitting NoClassDefFoundError.
-keep class com.google.ai.edge.litertlm.LiteRtLmJni { *; }
-keep class com.google.ai.edge.litertlm.LiteRtLmJniException { *; }
-keep class com.google.ai.edge.litertlm.NativeLibraryLoader { *; }
-keep class com.google.ai.edge.litertlm.InputData { *; }
-keep class com.google.ai.edge.litertlm.InputData$* { *; }
-keep class com.google.ai.edge.litertlm.BenchmarkInfo { *; }
-keep class com.google.ai.edge.litertlm.EmbeddingResponse { *; }
