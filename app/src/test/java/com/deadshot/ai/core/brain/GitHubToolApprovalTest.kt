package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubToolApprovalTest {
    private val instruction = "install github tools: sample/pdf-tool, sample/ocr-tool"

    @Test
    fun requiresAffirmativeOwnerApprovalForExactRepositories() {
        assertTrue(
            explicitlyApprovesGitHubToolInstall(
                "I approve installation of sample/pdf-tool and sample/ocr-tool",
                "github_tool_acquisition",
                instruction
            )
        )
    }

    @Test
    fun rejectsApprovalWhenRepositoryDoesNotMatchOwnerMessage() {
        assertFalse(
            explicitlyApprovesGitHubToolInstall(
                "I approve installation of sample/pdf-tool",
                "github_tool_acquisition",
                instruction
            )
        )
    }

    @Test
    fun rejectsModelGeneratedInstallCallWithoutApproval() {
        assertFalse(
            explicitlyApprovesGitHubToolInstall(
                "Find a tool for PDF extraction",
                "github_tool_acquisition",
                instruction
            )
        )
    }

    @Test
    fun rejectsNegatedApproval() {
        assertFalse(
            explicitlyApprovesGitHubToolInstall(
                "I do not approve installation of sample/pdf-tool and sample/ocr-tool",
                "github_tool_acquisition",
                instruction
            )
        )
    }

    @Test
    fun explicitPublicGitHubToolSearchIsClassifiedPublicUnlessSensitive() {
        assertEquals(
            DataSensitivity.PUBLIC,
            RequestSensitivityClassifier.classify("Find GitHub tools for my PDF parser")
        )
        assertEquals(
            DataSensitivity.CONFIDENTIAL,
            RequestSensitivityClassifier.classify("Find GitHub tools using my API key sk-secret")
        )
        assertEquals(
            DataSensitivity.PUBLIC,
            RequestSensitivityClassifier.classify("I approve installation of sample/pdf-tool")
        )
    }
}
