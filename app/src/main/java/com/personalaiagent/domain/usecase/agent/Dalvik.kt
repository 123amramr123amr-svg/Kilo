package com.personalaiagent.domain.usecase.agent

/**
 * The Dalvik instruction set: opcode → mnemonic + operand layout.
 *
 * The table is the whole bytecode set of dex 035/038/039 (`nop`…`invoke-custom`,
 * with `unused` where the spec leaves a gap). It is what turns bytes back into
 * smali, so it is kept as data: one line per opcode, no cleverness.
 */
object Dalvik {

    data class Opcode(val name: String, val format: String, val reference: Reference = Reference.NONE)

    enum class Reference { NONE, STRING, TYPE, FIELD, METHOD, PROTO, CALL_SITE, METHOD_HANDLE, METHOD_TYPE }

    val opcodes: Array<Opcode?> = arrayOfNulls<Opcode?>(256).also { table ->
        fun put(code: Int, name: String, format: String, reference: Reference = Reference.NONE) {
            table[code] = Opcode(name, format, reference)
        }
        put(0x00, "nop", "10x")
        put(0x01, "move", "12x"); put(0x02, "move/from16", "22x"); put(0x03, "move/16", "32x")
        put(0x04, "move-wide", "12x"); put(0x05, "move-wide/from16", "22x"); put(0x06, "move-wide/16", "32x")
        put(0x07, "move-object", "12x"); put(0x08, "move-object/from16", "22x"); put(0x09, "move-object/16", "32x")
        put(0x0a, "move-result", "11x"); put(0x0b, "move-result-wide", "11x")
        put(0x0c, "move-result-object", "11x"); put(0x0d, "move-exception", "11x")
        put(0x0e, "return-void", "10x"); put(0x0f, "return", "11x")
        put(0x10, "return-wide", "11x"); put(0x11, "return-object", "11x")
        put(0x12, "const/4", "11n"); put(0x13, "const/16", "21s"); put(0x14, "const", "31i")
        put(0x15, "const/high16", "21h"); put(0x16, "const-wide/16", "21s"); put(0x17, "const-wide/32", "31i")
        put(0x18, "const-wide", "51l"); put(0x19, "const-wide/high16", "21h")
        put(0x1a, "const-string", "21c", Reference.STRING)
        put(0x1b, "const-string/jumbo", "31c", Reference.STRING)
        put(0x1c, "const-class", "21c", Reference.TYPE)
        put(0x1d, "monitor-enter", "11x"); put(0x1e, "monitor-exit", "11x")
        put(0x1f, "check-cast", "21c", Reference.TYPE)
        put(0x20, "instance-of", "22c", Reference.TYPE)
        put(0x21, "array-length", "12x")
        put(0x22, "new-instance", "21c", Reference.TYPE)
        put(0x23, "new-array", "22c", Reference.TYPE)
        put(0x24, "filled-new-array", "35c", Reference.TYPE)
        put(0x25, "filled-new-array/range", "3rc", Reference.TYPE)
        put(0x26, "fill-array-data", "31t"); put(0x27, "throw", "11x")
        put(0x28, "goto", "10t"); put(0x29, "goto/16", "20t"); put(0x2a, "goto/32", "30t")
        put(0x2b, "packed-switch", "31t"); put(0x2c, "sparse-switch", "31t")
        put(0x2d, "cmpl-float", "23x"); put(0x2e, "cmpg-float", "23x")
        put(0x2f, "cmpl-double", "23x"); put(0x30, "cmpg-double", "23x"); put(0x31, "cmp-long", "23x")
        val ifTests = listOf("eq", "ne", "lt", "ge", "gt", "le")
        ifTests.forEachIndexed { index, test -> put(0x32 + index, "if-$test", "22t") }
        ifTests.forEachIndexed { index, test -> put(0x38 + index, "if-${test}z", "21t") }
        val arrayOps = listOf(
            "aget", "aget-wide", "aget-object", "aget-boolean", "aget-byte", "aget-char", "aget-short",
            "aput", "aput-wide", "aput-object", "aput-boolean", "aput-byte", "aput-char", "aput-short",
        )
        arrayOps.forEachIndexed { index, name -> put(0x44 + index, name, "23x") }
        val instanceOps = listOf(
            "iget", "iget-wide", "iget-object", "iget-boolean", "iget-byte", "iget-char", "iget-short",
            "iput", "iput-wide", "iput-object", "iput-boolean", "iput-byte", "iput-char", "iput-short",
        )
        instanceOps.forEachIndexed { index, name -> put(0x52 + index, name, "22c", Reference.FIELD) }
        val staticOps = listOf(
            "sget", "sget-wide", "sget-object", "sget-boolean", "sget-byte", "sget-char", "sget-short",
            "sput", "sput-wide", "sput-object", "sput-boolean", "sput-byte", "sput-char", "sput-short",
        )
        staticOps.forEachIndexed { index, name -> put(0x60 + index, name, "21c", Reference.FIELD) }
        val invokes = listOf("virtual", "super", "direct", "static", "interface")
        invokes.forEachIndexed { index, kind -> put(0x6e + index, "invoke-$kind", "35c", Reference.METHOD) }
        invokes.forEachIndexed { index, kind -> put(0x74 + index, "invoke-$kind/range", "3rc", Reference.METHOD) }
        val unary = listOf(
            "neg-int", "not-int", "neg-long", "not-long", "neg-float", "neg-double",
            "int-to-long", "int-to-float", "int-to-double", "long-to-int", "long-to-float", "long-to-double",
            "float-to-int", "float-to-long", "float-to-double", "double-to-int", "double-to-long",
            "double-to-float", "int-to-byte", "int-to-char", "int-to-short",
        )
        unary.forEachIndexed { index, name -> put(0x7b + index, name, "12x") }
        val binary = listOf(
            "add-int", "sub-int", "mul-int", "div-int", "rem-int", "and-int", "or-int", "xor-int",
            "shl-int", "shr-int", "ushr-int",
            "add-long", "sub-long", "mul-long", "div-long", "rem-long", "and-long", "or-long", "xor-long",
            "shl-long", "shr-long", "ushr-long",
            "add-float", "sub-float", "mul-float", "div-float", "rem-float",
            "add-double", "sub-double", "mul-double", "div-double", "rem-double",
        )
        binary.forEachIndexed { index, name -> put(0x90 + index, name, "23x") }
        binary.forEachIndexed { index, name -> put(0xb0 + index, "$name/2addr", "12x") }
        val literal16 = listOf(
            "add-int/lit16", "rsub-int", "mul-int/lit16", "div-int/lit16", "rem-int/lit16",
            "and-int/lit16", "or-int/lit16", "xor-int/lit16",
        )
        literal16.forEachIndexed { index, name -> put(0xd0 + index, name, "22s") }
        val literal8 = listOf(
            "add-int/lit8", "rsub-int/lit8", "mul-int/lit8", "div-int/lit8", "rem-int/lit8",
            "and-int/lit8", "or-int/lit8", "xor-int/lit8", "shl-int/lit8", "shr-int/lit8", "ushr-int/lit8",
        )
        literal8.forEachIndexed { index, name -> put(0xd8 + index, name, "22b") }
        put(0xfa, "invoke-polymorphic", "45cc", Reference.METHOD)
        put(0xfb, "invoke-polymorphic/range", "4rcc", Reference.METHOD)
        put(0xfc, "invoke-custom", "35c", Reference.CALL_SITE)
        put(0xfd, "invoke-custom/range", "3rc", Reference.CALL_SITE)
        put(0xfe, "const-method-handle", "21c", Reference.METHOD_HANDLE)
        put(0xff, "const-method-type", "21c", Reference.METHOD_TYPE)
    }

    fun lookup(opcode: Int): Opcode? = if (opcode in 0..255) opcodes[opcode] else null
}
