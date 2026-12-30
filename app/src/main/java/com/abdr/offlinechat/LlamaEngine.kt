package com.abdr.offlinechat

// محرك llama.cpp عبر JNI: يخدم على armeabi-v7a وarm64-v8a
object LlamaEngine {
    init { System.loadLibrary("llama_jni") }

    interface TokenCallback { fun onToken(bytes: ByteArray): Boolean }

    external fun nativeLoad(path: String): Boolean
    external fun nativeGenerate(
        prompt: String, maxTokens: Int, temperature: Float, callback: TokenCallback
    ): Int
    external fun nativeFree()
}
