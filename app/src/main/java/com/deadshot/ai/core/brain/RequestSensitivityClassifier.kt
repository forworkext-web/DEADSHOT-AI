package com.deadshot.ai.core.brain

/**
 * Conservative classification for host routing. Public lookup is allowed only
 * for explicit research/Creator requests without personal context, credentials,
 * direct identifiers or local-only signals. Everything else remains PERSONAL.
 */
object RequestSensitivityClassifier {
    private val credentialPattern = Regex(
        """(?i)(?:api[_ -]?key|password|passcode|one[- ]time password|\botp\b|access token|refresh token|bearer\s+[A-Za-z0-9._-]{12,}|private key|পাসওয়ার্ড|পিন|ওটিপি|গোপন\s*কী)"""
    )
    private val personalDataPattern = Regex(
        """(?i)(?:[\w.+-]+@[\w.-]+\.[A-Z]{2,}|(?<!\d)(?:\+?88[- ]?)?01[3-9][- ]?\d{8}(?!\d)|\b\d{1,6}\s+[A-Za-z0-9 .'-]{2,48}\s+(?:street|st|road|rd|avenue|ave|lane|ln|boulevard|blvd)\b|\b(?:nid|national id|passport number|bank account number|credit card number|home address|personal phone number|personal data|private information)\b|জাতীয় পরিচয়পত্র|এনআইডি|পাসপোর্ট নম্বর|ব্যাংক অ্যাকাউন্ট নম্বর|বাড়ির ঠিকানা|বাসার ঠিকানা|ফোন নম্বর)"""
    )
    private val localOnlyPattern = Regex(
        """(?i)\b(?:local only|offline only|keep this on (?:this )?device|do not upload|don't upload|on this device only|শুধু লোকাল|ডিভাইসেই রাখো)\b"""
    )
    private val personalContextPattern = Regex(
        """(?i)\b(?:my|mine|me|myself|our|ours|we|us|i|আমার|আমাকে|আমাদের|নিজের)\b"""
    )
    private val explicitPublicLookupPattern = Regex(
        """(?i)\b(?:START AUTONOMOUS CONTENT WORKFLOW|research|look up|find public information|public sources|public repository|search public|check public|verify public|find sources|research topic|গবেষণা করো|তথ্য খুঁজে বের করো|পাবলিক তথ্য|প্রকাশ্য তথ্য|পাবলিক সোর্স|search github tools|find github tools|github repository tools|গিটহাব থেকে টুল খুঁজে|গিটহাব টুল খুঁজে)\b"""
    )

    fun classify(prompt: String): DataSensitivity {
        if (credentialPattern.containsMatchIn(prompt) || personalDataPattern.containsMatchIn(prompt) || localOnlyPattern.containsMatchIn(prompt)) {
            return DataSensitivity.CONFIDENTIAL
        }
        val explicitGitHubToolLookup = Regex(
            "(?i)(search|find|discover|look up|খুঁজে).{0,50}(github|গিটহাব).{0,50}(tool|repository|repo|টুল|রিপোজিটরি)"
        ).containsMatchIn(prompt)
        val explicitGitHubToolApproval = Regex(
            "(?i)(approve|approved|go\\s+ahead|অনুমোদন করছি|অনুমোদন দিচ্ছি|অনুমতি দিচ্ছি).{0,100}[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}"
        ).containsMatchIn(prompt)
        if (explicitGitHubToolLookup || explicitGitHubToolApproval) return DataSensitivity.PUBLIC
        if (explicitPublicLookupPattern.containsMatchIn(prompt) &&
            !personalContextPattern.containsMatchIn(prompt)
        ) {
            return DataSensitivity.PUBLIC
        }
        return DataSensitivity.PERSONAL
    }
}