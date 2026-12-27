from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]

class QwenVisionIntegrationContractTests(unittest.TestCase):
    def read(self, relative):
        return (ROOT / relative).read_text(encoding="utf-8")

    def test_screen_capture_is_one_shot_and_non_exported(self):
        manifest = self.read("app/src/main/AndroidManifest.xml")
        self.assertIn('android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION', manifest)
        self.assertIn('android:name="com.deadshot.ai.core.device.OneShotScreenCaptureService"', manifest)
        self.assertIn('android:exported="false"', manifest)
        self.assertIn('android:foregroundServiceType="mediaProjection"', manifest)

    def test_image_and_video_are_prepared_as_bounded_jpeg_contact_sheet(self):
        models = self.read("app/src/main/java/com/deadshot/ai/core/brain/BrainModels.kt")
        chat = self.read("app/src/main/java/com/deadshot/ai/AiScreens.kt")
        self.assertIn('require(mimeType == "image/jpeg")', models)
        self.assertIn("const val MAX_BYTES: Int = 2 * 1024 * 1024", models)
        self.assertIn("MediaMetadataRetriever", chat)
        self.assertIn("METADATA_KEY_DURATION", chat)
        self.assertIn("Video understanding uses four sampled frames", chat)

    def test_one_shot_screen_capture_uses_the_same_consent_gated_bridge(self):
        card = self.read("app/src/main/java/com/deadshot/ai/OneShotScreenVisionCard.kt")
        self.assertIn("approveCloudAnalysis", card)
        self.assertIn("ProviderMode.CLOUD_ONLY", card)
        self.assertIn("ProviderMode.LOCAL_ONLY", card)
        self.assertIn("frameUploaded", card)
        self.assertIn("ModelImage(\"image/jpeg\", bytes)", card)

    def test_vision_requires_explicit_consent_and_returns_to_local_qwen(self):
        chat = self.read("app/src/main/java/com/deadshot/ai/AiScreens.kt")
        provider = self.read("app/src/main/java/com/deadshot/ai/core/providers/GeminiInteractionsProvider.kt")
        router = self.read("app/src/main/java/com/deadshot/ai/core/brain/ModelRouter.kt")
        local = self.read("app/src/main/java/com/deadshot/ai/core/providers/LocalLlamaProvider.kt")
        self.assertIn("allowMediaCloudAnalysis", chat)
        self.assertIn("ProviderMode.CLOUD_ONLY", chat)
        self.assertIn("ProviderMode.LOCAL_ONLY", chat)
        self.assertIn("supportsImages: Boolean = true", provider)
        self.assertIn('"type", "image"', provider)
        self.assertIn("request.image == null || provider.isLocal", router)
        self.assertIn("supportsImages: Boolean", local)
        self.assertIn("Qwen 3 1.7B is text-only", local)

    def test_agent_tasks_are_persisted_and_serialized_by_workmanager(self):
        coordinator = self.read("app/src/main/java/com/deadshot/ai/core/agent/MasterAgentCoordinator.kt")
        worker = self.read("app/src/main/java/com/deadshot/ai/core/agent/AgentTaskWorker.kt")
        gradle = self.read("app/build.gradle.kts")
        self.assertIn("deadshot-agent-task-queue", coordinator)
        self.assertIn("ExistingWorkPolicy.APPEND_OR_REPLACE", coordinator)
        self.assertIn('"VERIFYING"', coordinator)
        self.assertIn("executeBackgroundTask", coordinator)
        self.assertIn("CoroutineWorker", worker)
        self.assertIn("loadSelectedModel()", worker)
        self.assertIn("work-runtime-ktx:2.10.1", gradle)

    def test_model_manifest_keeps_qwen_3_1_7b_text_only_without_projector(self):
        bundler = self.read("tools/ci/bundle_model_assets.py")
        verifier = self.read("tools/ci/verify_apk.py")
        self.assertIn('"qwen3_1_7b"', bundler)
        self.assertIn('"master_brain_text_only"', bundler)
        self.assertIn('"vision_adapter"', bundler)
        self.assertNotIn("mmproj-Qwen3.5", verifier)
        self.assertIn('BUNDLED_GGUF_ALLOWLIST: set[str] = set()', verifier)
        self.assertIn('"lib/arm64-v8a/libai-chat.so"', verifier)

if __name__ == "__main__":
    unittest.main()
