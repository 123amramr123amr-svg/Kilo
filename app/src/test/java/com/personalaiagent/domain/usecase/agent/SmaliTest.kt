package com.personalaiagent.domain.usecase.agent

import com.personalaiagent.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Disassembly is checked against a fixture whose methods carry real bytecode:
 * `const-string` + `return-void` in `MainActivity.onCreate`.
 */
class SmaliTest {

    private fun fixture(): ByteArray =
        javaClass.getResourceAsStream("/fixtures/mini.apk")?.use { it.readBytes() }
            ?: error("fixtures/mini.apk is missing")

    private fun smali(query: String): String {
        val result = SmaliDisassembler.apkClassSmali(fixture(), query)
        assertTrue("disassembly: $result", result is Outcome.Success)
        return (result as Outcome.Success).value
    }

    @Test
    fun `a class is printed the way baksmali prints it`() {
        val text = smali("com.example.mini.MainActivity")
        assertTrue(text, text.startsWith(".class public Lcom/example/mini/MainActivity;"))
        assertTrue(text, text.contains(".super Landroid/app/Activity;"))
        assertTrue(text, text.contains(".field private counter:I"))
        assertTrue(text, text.contains(".method public onCreate(Landroid/os/Bundle;)V"))
        assertTrue(text, text.contains(".registers 3"))
        assertTrue(text, text.contains(".end method"))
    }

    @Test
    fun `instructions are decoded with their operands`() {
        val text = smali("MainActivity")
        assertTrue(
            "the const-string must keep its literal:\n$text",
            text.contains("const-string v0, \"https://api.example.com/v1/notes\""),
        )
        assertTrue(text, text.contains("    return-void"))
    }

    @Test
    fun `every method of a class is disassembled`() {
        val text = smali("com.example.mini.data.ApiClient")
        assertTrue(text, text.contains(".method public fetchNotes()Ljava/util/List;"))
        assertTrue(text, text.contains("const/4 v0, #0"))
        assertTrue(text, text.contains("return-object v0"))
    }

    @Test
    fun `a class that is not in the apk is reported`() {
        val result = SmaliDisassembler.apkClassSmali(fixture(), "does.not.Exist")
        assertTrue(result is Outcome.Failure)
        assertEquals(
            "InvalidInput",
            ((result as Outcome.Failure).error::class.simpleName),
        )
    }

    @Test
    fun `the opcode table covers the whole bytecode set`() {
        assertEquals("nop", Dalvik.lookup(0x00)?.name)
        assertEquals("const-string", Dalvik.lookup(0x1a)?.name)
        assertEquals("invoke-virtual", Dalvik.lookup(0x6e)?.name)
        assertEquals("add-int/lit8", Dalvik.lookup(0xd8)?.name)
        assertEquals("invoke-custom", Dalvik.lookup(0xfc)?.name)
        assertEquals("4rcc", Dalvik.lookup(0xfb)?.format)
        assertEquals(256, Dalvik.opcodes.size)
    }
}
