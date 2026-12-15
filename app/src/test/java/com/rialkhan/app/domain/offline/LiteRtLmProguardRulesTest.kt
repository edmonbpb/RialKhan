package com.rialkhan.app.domain.offline

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release guards for the LiteRT-LM JNI boundary. The native library resolves these classes by exact
 * name with FindClass and exported symbols, while litertlm-android ships no consumer ProGuard rules.
 */
class LiteRtLmProguardRulesTest {

    @Test
    fun everyLitertLmJniBoundaryTypeIsExplicitlyKeptWithAllMembers() {
        val rules = uncommentedProguardRules()
        val keptClasses = listOf(
            "com.google.ai.edge.litertlm.LiteRtLmJni",
            "com.google.ai.edge.litertlm.LiteRtLmJniException",
            "com.google.ai.edge.litertlm.NativeLibraryLoader",
            "com.google.ai.edge.litertlm.InputData",
            "com.google.ai.edge.litertlm.InputData\$*",
            "com.google.ai.edge.litertlm.BenchmarkInfo",
            "com.google.ai.edge.litertlm.EmbeddingResponse",
        )

        keptClasses.forEach { className ->
            val keepsClassAndMembers = Regex(
                """-keep\s+class\s+${Regex.escape(className)}\s*\{\s*\*;\s*}""",
            )
            assertTrue(
                "proguard-rules.pro must explicitly keep $className for litertlm JNI",
                keepsClassAndMembers.containsMatchIn(rules),
            )
        }
    }

    @Test
    fun rulesDoNotBlanketKeepTheWholeLitertlmPackage() {
        val rules = uncommentedProguardRules()
        assertTrue(
            "proguard-rules.pro must keep only the JNI boundary types, not the whole litertlm package",
            !Regex("""-keep[^\n]*com\.google\.ai\.edge\.litertlm\.\*\*""").containsMatchIn(rules),
        )
    }

    @Test
    fun existingR8KeepRulesAndAttributesRemainInPlace() {
        val rules = uncommentedProguardRules()
        val payloadClass =
            "com.rialkhan.app.domain.vision.ReceiptVisionScanner\$Companion\$SecondWitnessPayload"
        val keepsPayload = Regex(
            """-keep\s+class\s+${Regex.escape(payloadClass)}\s*\{\s*\*;\s*}""",
        )

        assertTrue(
            "proguard-rules.pro must still keep $payloadClass for Gson",
            keepsPayload.containsMatchIn(rules),
        )
        assertTrue(
            "proguard-rules.pro must still keep com.rialkhan.app.data.local.** for Room",
            rules.contains("-keep class com.rialkhan.app.data.local.** { *; }"),
        )
        assertTrue(
            "proguard-rules.pro must still keep the Signature attribute",
            Regex("""(?m)^-keepattributes[^\n]*\bSignature\b""").containsMatchIn(rules),
        )
    }

    private fun uncommentedProguardRules(): String {
        val fromModule = File("proguard-rules.pro")
        val fromRoot = File("app/proguard-rules.pro")
        val file = when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no proguard-rules.pro under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
        return file.readText().lineSequence()
            .map { it.trim() }
            .filterNot { it.isEmpty() || it.startsWith("#") }
            .joinToString("\n")
    }
}
