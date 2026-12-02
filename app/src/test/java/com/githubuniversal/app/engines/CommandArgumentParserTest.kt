package com.githubuniversal.app.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CommandArgumentParserTest {
    @Test
    fun parsesQuotedArgumentsWithoutCombiningThemIntoAShellCommand() {
        assertEquals(
            listOf("--config", "my config.json", "--label=two words", "--count=3"),
            CommandArgumentParser.parse("--config \"my config.json\" --label='two words' --count=3")
        )
    }

    @Test
    fun preservesWindowsStyleBackslashesAndEmptyQuotedValues() {
        assertEquals(
            listOf("C:\\tools\\runner.exe", ""),
            CommandArgumentParser.parse("C:\\tools\\runner.exe \"\"")
        )
    }

    @Test
    fun rejectsUnclosedQuotesAndExcessiveArgumentCounts() {
        assertThrows(IllegalArgumentException::class.java) {
            CommandArgumentParser.parse("--name \"unfinished")
        }
        assertThrows(IllegalArgumentException::class.java) {
            CommandArgumentParser.parse((1..21).joinToString(" ") { "arg$it" })
        }
    }
}
