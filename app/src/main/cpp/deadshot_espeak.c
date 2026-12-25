#include <android/log.h>
#include <espeak-ng/speak_lib.h>
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define TAG "DeadshotEspeak"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define MAX_TEXT_BYTES 16384
#define MAX_PHONEME_BYTES 65536

static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static int g_sample_rate = 0;

JNIEXPORT jint JNICALL
Java_com_deadshot_ai_core_audio_EspeakNative_nativeInitialize(
    JNIEnv *env, jobject self, jstring data_path) {
  (void)self;
  if (data_path == NULL) return -1;
  const char *path = (*env)->GetStringUTFChars(env, data_path, NULL);
  if (path == NULL) return -1;

  pthread_mutex_lock(&g_lock);
  if (g_sample_rate <= 0) {
    g_sample_rate = espeak_Initialize(
        AUDIO_OUTPUT_SYNCHRONOUS, 0, path, espeakINITIALIZE_DONT_EXIT);
    if (g_sample_rate <= 0) {
      LOGE("eSpeak NG failed to initialize from %s (result=%d)", path, g_sample_rate);
      g_sample_rate = 0;
    }
  }
  int result = g_sample_rate;
  pthread_mutex_unlock(&g_lock);
  (*env)->ReleaseStringUTFChars(env, data_path, path);
  return result;
}

JNIEXPORT jint JNICALL
Java_com_deadshot_ai_core_audio_EspeakNative_nativeTerminate(
    JNIEnv *env, jobject self) {
  (void)env;
  (void)self;
  pthread_mutex_lock(&g_lock);
  int result = EE_OK;
  if (g_sample_rate > 0) {
    result = espeak_Terminate();
    g_sample_rate = 0;
  }
  pthread_mutex_unlock(&g_lock);
  return (jint)result;
}

JNIEXPORT jstring JNICALL
Java_com_deadshot_ai_core_audio_EspeakNative_nativePhonemize(
    JNIEnv *env, jobject self, jstring input, jstring language, jboolean tie) {
  (void)self;
  if (input == NULL || language == NULL) return (*env)->NewStringUTF(env, "");

  const char *text = (*env)->GetStringUTFChars(env, input, NULL);
  if (text == NULL) return (*env)->NewStringUTF(env, "");
  const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
  if (lang == NULL) {
    (*env)->ReleaseStringUTFChars(env, input, text);
    return (*env)->NewStringUTF(env, "");
  }

  size_t text_len = strlen(text);
  if (text_len == 0 || text_len > MAX_TEXT_BYTES) {
    (*env)->ReleaseStringUTFChars(env, input, text);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    return (*env)->NewStringUTF(env, "");
  }

  char *output = (char *)calloc(MAX_PHONEME_BYTES, 1);
  if (output == NULL) {
    (*env)->ReleaseStringUTFChars(env, input, text);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    return (*env)->NewStringUTF(env, "");
  }

  pthread_mutex_lock(&g_lock);
  if (g_sample_rate <= 0) {
    pthread_mutex_unlock(&g_lock);
    free(output);
    (*env)->ReleaseStringUTFChars(env, input, text);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    return (*env)->NewStringUTF(env, "");
  }

  espeak_ERROR voice_result = espeak_SetVoiceByName(lang);
  if (voice_result != EE_OK) {
    espeak_VOICE criteria;
    memset(&criteria, 0, sizeof(criteria));
    criteria.languages = lang;
    const espeak_VOICE **matches = espeak_ListVoices(&criteria);
    if (matches != NULL && matches[0] != NULL)
      voice_result = espeak_SetVoiceByProperties(&criteria);
  }

  if (voice_result == EE_OK) {
    const void *cursor = text;
    size_t used = 0;
    size_t iterations = 0;
    const size_t max_iterations = text_len * 4 + 32;
    while (cursor != NULL && iterations++ < max_iterations) {
      int mode = espeakPHONEMES_IPA;
      if (tie == JNI_TRUE) mode |= espeakPHONEMES_TIE | ('^' << 8);
      const char *chunk = espeak_TextToPhonemes(&cursor, espeakCHARS_UTF8, mode);
      if (chunk == NULL || chunk[0] == '\0') {
        if (cursor == NULL) break;
        continue;
      }
      size_t chunk_len = strnlen(chunk, MAX_PHONEME_BYTES);
      size_t separator = used == 0 ? 0 : 1;
      if (chunk_len >= MAX_PHONEME_BYTES ||
          used + separator + chunk_len >= MAX_PHONEME_BYTES) {
        LOGE("Phoneme output exceeded the configured safety bound");
        used = 0;
        output[0] = '\0';
        break;
      }
      if (separator) output[used++] = ' ';
      memcpy(output + used, chunk, chunk_len);
      used += chunk_len;
      output[used] = '\0';
    }
    if (cursor != NULL && iterations >= max_iterations) {
      LOGE("eSpeak NG phonemizer exceeded its progress bound");
      output[0] = '\\0';
    }
  } else {
    LOGE("Could not select eSpeak voice '%s' (status=%d)", lang, voice_result);
  }
  pthread_mutex_unlock(&g_lock);

  jstring result = (*env)->NewStringUTF(env, output);
  free(output);
  (*env)->ReleaseStringUTFChars(env, input, text);
  (*env)->ReleaseStringUTFChars(env, language, lang);
  return result != NULL ? result : (*env)->NewStringUTF(env, "");
}
