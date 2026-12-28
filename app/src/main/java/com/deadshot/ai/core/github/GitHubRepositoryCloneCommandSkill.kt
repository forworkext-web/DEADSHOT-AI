package com.deadshot.ai.core.github

import com.deadshot.ai.core.brain.BrainTask
import com.deadshot.ai.core.domain.ActionKind
import com.deadshot.ai.core.skills.DescribedDeadshotSkill
import kotlinx.coroutines.CancellationException

/** Safe command skill for a plain GitHub clone request from text or voice. */
class GitHubRepositoryCloneCommandSkill(
    private val service: GitCommandCloneService
) : DescribedDeadshotSkill {
    override val id: String = "github_repository_clone"
    override val displayName: String = "GitHub Repository Clone"
    override val actionKind: ActionKind = ActionKind.READ_CONNECTED_ACCOUNT
    override val description: String = "Clone a public GitHub repository from a validated git clone command. Supports optional --depth and --branch flags, preserves Git history in app-private storage, and never runs a shell, hooks or repository build scripts."

    override suspend fun execute(task: BrainTask): Result<String> = try {
        require(task.skillId == id) { "Task skill ID does not match GitHub Repository Clone." }
        GitCloneCommandParser.parse(task.instruction)
        val result = service.clone(task.instruction)
        Result.success(buildString {
            appendLine("GIT REPOSITORY CLONED")
            appendLine("Repository: ${result.fullName}")
            appendLine("Branch: ${result.branch}")
            appendLine("HEAD: ${result.headSha}")
            appendLine("Source files: ${result.sourceFileCount}")
            appendLine("Shallow clone: ${result.shallow}")
            appendLine("Workspace: ${result.workspacePath}")
            appendLine("Git history included: YES")
            appendLine("Repository code executed: NO")
        })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
