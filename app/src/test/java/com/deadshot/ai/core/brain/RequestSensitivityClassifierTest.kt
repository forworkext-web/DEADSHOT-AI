package com.deadshot.ai.core.brain

import org.junit.Assert.assertEquals
import org.junit.Test

class RequestSensitivityClassifierTest {
    @Test fun explicitPublicResearchWithoutPersonalContextIsPublic() {
        assertEquals(
            DataSensitivity.PUBLIC,
            RequestSensitivityClassifier.classify(
                "Research the public history of black holes using public sources."
            )
        )
    }

    @Test fun ownerSelectedCreatorStudioTopicUsesPublicOnlyResearchWithoutPrivateContext() {
        assertEquals(
            DataSensitivity.PUBLIC,
            RequestSensitivityClassifier.classify(
                "START AUTONOMOUS CONTENT WORKFLOW\\nOwner-selected topic: The history of Mars"
            )
        )
    }

    @Test fun personalContextKeepsResearchOutOfPublicConnectors() {
        assertEquals(
            DataSensitivity.PERSONAL,
            RequestSensitivityClassifier.classify("Research my account activity and find public sources.")
        )
    }

    @Test fun credentialAndLocalOnlyRequestsAreConfidential() {
        assertEquals(
            DataSensitivity.CONFIDENTIAL,
            RequestSensitivityClassifier.classify("Research this API key and password from my account.")
        )
        assertEquals(
            DataSensitivity.CONFIDENTIAL,
            RequestSensitivityClassifier.classify("Research public facts but keep this on this device only.")
        )
    }

    @Test fun screenOcrPromptIsClassifiedAsConfidentialAndDeviceOnly() {
        val prompt = "LOCAL ONLY — DO NOT UPLOAD OR SEND TO CLOUD. Keep this owner-approved screen OCR on this device only."
        assertEquals(DataSensitivity.CONFIDENTIAL, RequestSensitivityClassifier.classify(prompt))
    }

    @Test fun embeddedEmailPhoneAndStreetAddressNeverBecomePublicResearch() {
        assertEquals(
            DataSensitivity.CONFIDENTIAL,
            RequestSensitivityClassifier.classify(
                "Research public sources about contact alice@example.com and address 17 King Street."
            )
        )
        assertEquals(
            DataSensitivity.CONFIDENTIAL,
            RequestSensitivityClassifier.classify(
                "Research the public report and contact number 01712345678."
            )
        )
    }

    @Test fun ordinaryChatDefaultsToPersonal() {
        assertEquals(
            DataSensitivity.PERSONAL,
            RequestSensitivityClassifier.classify("Explain how black holes work.")
        )
    }
}