package com.deadshot.ai.core.audio

/**
 * Immutable Libra INT8 ONNX asset catalog.
 *
 * All URLs are pinned to the reviewed Hugging Face repository commit; every file
 * is checked against the publisher's SHA-256 and exact byte length before use.
 * Assets are stored flat in the app-private Libra directory because Android
 * DownloadManager's destination API is managed by LibraTtsDownloadManager.
 */
object LibraTtsModelCatalog {
    const val MODEL_ID = "Hansda/Libra-TTS-INT8-ONNX"
    const val MODEL_REVISION = "c067e27d673c3cb59c0d47772bffb3a71f990fb5"
    const val RUNTIME_REPOSITORY = "https://github.com/ekambrar100/Libra-TTS"
    const val RUNTIME_REVISION = "1d390a8e0412b4879010c9432121821107363f60"
    const val LICENSE = "Apache-2.0"

    private const val BASE_URL =
        "https://huggingface.co/Hansda/Libra-TTS-INT8-ONNX/resolve/$MODEL_REVISION/"

    val assets: List<LibraTtsAsset> = listOf(
        LibraTtsAsset(
            "LICENSE", BASE_URL + "LICENSE", 11_357L,
            "c71d239df91726fc519c6eb72d318ec65820627232b2f796219e87dcf35d0ab4"
        ),
        LibraTtsAsset(
            "config.json", BASE_URL + "config.json", 5_117L,
            "d303cca62a64645eab90a33701efeb4a8651bcc1f0cb8a9f1938a8d072a27bab"
        ),
        LibraTtsAsset(
            "tokenizer.json", BASE_URL + "tokenizer.json", 11_424_108L,
            "21cbba93fc2b3723c68db44ba5a8ff1a22a3f7bed34a5adbd5a165e17fff551c"
        ),
        LibraTtsAsset(
            "talker.onnx", BASE_URL + "onnx/talker.onnx", 427_610_659L,
            "da37b73f3edf30284b62e7c03590d0d72edcc163793af3fff7d43b4a8cbf8c63"
        ),
        LibraTtsAsset(
            "predictor.onnx", BASE_URL + "onnx/predictor.onnx", 104_548_272L,
            "e2d270b8180ac8df434b2b9181108671de945de7b25d72f0d5587fdcb40a0f21"
        ),
        LibraTtsAsset(
            "decoder.onnx", BASE_URL + "onnx/decoder.onnx", 227_371_791L,
            "00c46a866d781ce2e3f865909994d8da8ba3154e2f849f5bcca8185e42ff7ce8"
        ),
        LibraTtsAsset(
            "en_acronyms.txt", BASE_URL + "frontend/en_acronyms.txt", 10_494L,
            "7c2c2340b237d12e6afe6dafbb389936900879468817cc155ff01b35ece6b78a"
        ),
        LibraTtsAsset(
            "en_lexicon.tsv", BASE_URL + "frontend/en_lexicon.tsv", 10_847L,
            "38bef48d028c75d0a2ac140d5411d90ce4efc58ac9f79a9ccb0506e060f749f3"
        ),
        LibraTtsAsset(
            "zh_rare_tokens.json", BASE_URL + "frontend/zh_rare_tokens.json", 118_848L,
            "87edf2f08cdb9db1b3632b5004fcb7dd449d364b7c9766967f790985a9cf2cd3"
        )
    )

    val totalDownloadBytes: Long
        get() = assets.sumOf { it.sizeBytes }

    val totalModelGraphBytes: Long
        get() = assets.filter { it.fileName.endsWith(".onnx") }.sumOf { it.sizeBytes }
}
