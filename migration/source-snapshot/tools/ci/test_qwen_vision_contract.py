from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / "app"


class NativeScreenOcrContractTests(unittest.TestCase):
    def read(self, relative):
        return (APP / relative).read_text(encoding="utf-8")

    def test_screen_capture_is_one_shot_and_owner_consented(self):
        manifest = self.read("src/main/AndroidManifest.xml")
        activity = self.read("src/main/java/com/deadshot/ai/MainActivity.kt")
        self.assertIn("FOREGROUND_SERVICE_MEDIA_PROJECTION", manifest)
        self.assertIn("OneShotScreenCaptureService", manifest)
        self.assertIn('android:exported="false"', manifest)
        self.assertIn("MediaProjectionManager", activity)
        self.assertIn("OneShotScreenCaptureSession.requests.collect", activity)

    def test_screen_frames_are_processed_with_on_device_ocr(self):
        gradle = self.read("build.gradle.kts")
        activity = self.read("src/main/java/com/deadshot/ai/MainActivity.kt")
        self.assertIn('com.google.mlkit:text-recognition:16.0.1', gradle)
        self.assertIn("TextRecognition.getClient", activity)
        self.assertIn("TextRecognizerOptions.DEFAULT_OPTIONS", activity)
        self.assertIn("inspectVisibleScreenText", activity)
        self.assertIn("ProviderMode.LOCAL_ONLY", activity)
        self.assertNotIn("ModelImage(", activity)

    def test_qwen_runtime_is_text_only_and_projector_free(self):
        runtime = self.read("src/main/java/com/deadshot/ai/core/providers/LocalLlamaRuntime.kt")
        provider = self.read("src/main/java/com/deadshot/ai/core/providers/LocalLlamaProvider.kt")
        cmake = self.read("src/main/cpp/CMakeLists.txt")
        cpp = self.read("src/main/cpp/ai_chat.cpp")
        self.assertIn("Qwen3-1.7B-Q4_K_M.gguf", runtime)
        self.assertIn("d2387ca2dbfee2ffabce7120d3770dadca0b293052bc2f0e138fdc940d9bc7b5", runtime)
        self.assertIn("supportsImages: Boolean = false", provider)
        self.assertIn("set(LLAMA_BUILD_MTMD OFF CACHE BOOL", cmake)
        self.assertNotIn('    mtmd\n', cmake)
        self.assertNotIn("tools/mtmd", cmake)
        self.assertNotIn("mtmd", cpp.lower())
        self.assertNotIn("QwenVisionNative", cpp)
        self.assertFalse((APP / "src/main/java/com/deadshot/ai/core/providers/QwenVisionNative.kt").exists())
        self.assertFalse((APP / "src/main/java/com/deadshot/ai/OneShotScreenVisionCard.kt").exists())

    def test_no_dedicated_screen_capture_button_is_exposed(self):
        main = self.read("src/main/java/com/deadshot/ai/MainActivity.kt")
        self.assertNotIn("OneShotScreenVisionCard", main)
        self.assertNotIn("CAPTURE SCREEN ONCE", main)
        self.assertIn("inspect screen", self.read("src/main/java/com/deadshot/ai/core/device/DeviceOwnerCommandParser.kt").lower())


if __name__ == "__main__":
    unittest.main()
