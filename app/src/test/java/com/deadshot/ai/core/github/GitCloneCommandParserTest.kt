package com.deadshot.ai.core.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GitCloneCommandParserTest {
    @Test
    fun parsesPublicHttpsClone() {
        val parsed = GitCloneCommandParser.parse("git clone https://github.com/forworkext-web/DEADSHOT-AI.git")
        assertEquals("forworkext-web/DEADSHOT-AI", parsed.fullName)
        assertEquals("https://github.com/forworkext-web/DEADSHOT-AI.git", parsed.remoteUrl)
        assertEquals("forworkext-web-DEADSHOT-AI", parsed.destinationName)
        assertEquals(null, parsed.branch)
        assertEquals(null, parsed.depth)
    }

    @Test
    fun acceptsCapitalizedGitCommand() {
        val parsed = GitCloneCommandParser.parse("Git Clone https://github.com/example/project.git")
        assertEquals("example/project", parsed.fullName)
    }

    @Test
    fun trimsSentencePunctuationFromRepositoryUrl() {
        val parsed = GitCloneCommandParser.parse("git clone https://github.com/example/project.git.")
        assertEquals("example/project", parsed.fullName)
    }

    @Test
    fun parsesBranchDepthAndDestination() {
        val parsed = GitCloneCommandParser.parse(
            "git clone --depth 5 --branch main https://github.com/example/project.git worktree"
        )
        assertEquals("main", parsed.branch)
        assertEquals(5, parsed.depth)
        assertEquals("worktree", parsed.destinationName)
    }

    @Test
    fun rejectsShellOperatorsAndChaining() {
        assertThrows(IllegalArgumentException::class.java) {
            GitCloneCommandParser.parse("git clone https://github.com/example/project.git && rm -rf /")
        }
    }

    @Test
    fun rejectsEmbeddedCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            GitCloneCommandParser.parse("git clone https://token@github.com/example/project.git")
        }
    }

    @Test
    fun rejectsNonGithubHosts() {
        assertThrows(IllegalArgumentException::class.java) {
            GitCloneCommandParser.parse("git clone https://example.com/example/project.git")
        }
    }

    @Test
    fun rejectsUnsupportedCommandsAndFlags() {
        assertThrows(IllegalArgumentException::class.java) {
            GitCloneCommandParser.parse("rm -rf /")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GitCloneCommandParser.parse("git clone --upload-pack=evil https://github.com/example/project.git")
        }
    }
}
