package com.deadshot.ai.core.github

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DescribedDeadshotSkill
import kotlinx.coroutines.CancellationException

/** Safe command skill for a plain GitHub clone request from text or voice. */
class GitHubRepositoryCloneCommandSkill(
    private val service: GitHubRepositoryCloneService
) : DescribedDeadshotSkill {
    override val id: String = "github_repository_clone"
    override val displayName: String = "GitHub Repository Clone"
    override val actionKind: ActionKind = ActionKind.READ_CONNECTED_ACCOUNT
    override val description: String = "Stage a public GitHub repository from one exact command: git clone https://github.com/owner/repository.git. Pass the complete command as the instruction. This creates a commit-pinned source snapshot in app-private storage; it does not include Git history, run a shell, execute build scripts, or install repository code."

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match GitHub Repository Clone." }
        val target = GitHubCloneCommandParser.parse(task.instruction)
        val result = service.clonePublicRepository(target.owner, target.repository)
        Result.success(buildString {
            appendLine("GITHUB REPOSITORY SOURCE SNAPSHOT STAGED")
            appendLine("Repository: ${result.fullName}")
            appendLine("Pinned commit: ${result.commitSha}")
            appendLine("Files staged: ${result.fileCount}")
            appendLine("Expanded source size: ${result.unpackedBytes / (1024L * 1024L)} MiB")
            appendLine("License: ${result.licenseSpdx.ifBlank { "manual review" }}")
            appendLine("Private workspace: ${result.workspaceDirectory.absolutePath}")
            appendLine("Existing snapshot reused: ${result.reusedExistingSnapshot}")
            appendLine("Git history included: NO")
            appendLine("Repository code executed: NO")
        })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
