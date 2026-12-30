package com.deadshot.ai.core.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubCloneCommandParserTest {
    @Test fun parsesHttpsCloneCommand() {
        assertEquals(GitHubCloneTarget("octocat", "hello-world"), GitHubCloneCommandParser.parse("git clone https://github.com/octocat/hello-world.git"))
    }

    @Test fun parsesHttpsWithoutGitSuffix() {
        assertEquals(GitHubCloneTarget("owner", "repo"), GitHubCloneCommandParser.parse("git clone https://github.com/owner/repo"))
    }

    @Test fun parsesGithubSshCloneCommand() {
        assertEquals(GitHubCloneTarget("owner", "repo"), GitHubCloneCommandParser.parse("git clone git@github.com:owner/repo.git"))
    }

    @Test fun rejectsOtherHostsCredentialsShellTextAndUnsafePaths() {
        listOf(
            "git clone https://example.com/owner/repo.git",
            "git clone https://user:token@github.com/owner/repo.git",
            "git clone https://github.com/owner/repo.git && rm -rf /",
            "git clone --depth 1 https://github.com/owner/repo.git",
            "git clone https://github.com/owner/../repo.git",
            "git clone https://github.com/owner/repo.git?token=secret"
        ).forEach { command -> assertTrue(command, runCatching { GitHubCloneCommandParser.parse(command) }.isFailure) }
    }
}
