#include <jni.h>
#include <string>
#include <vector>
#include "hunspell.hxx"

// A szövegek UTF-8 bájttömbként jönnek-mennek, mert a JNI saját UTF-8 változata nem szabványos.
static std::string toStr(JNIEnv *env, jbyteArray a) {
    jsize n = env->GetArrayLength(a);
    std::string s(static_cast<size_t>(n), '\0');
    if (n > 0) env->GetByteArrayRegion(a, 0, n, reinterpret_cast<jbyte *>(&s[0]));
    return s;
}

extern "C" JNIEXPORT jlong JNICALL
Java_hu_orajegyzet_ai_SpellNative_open(JNIEnv *env, jobject, jbyteArray aff, jbyteArray dic) {
    auto *h = new Hunspell(toStr(env, aff).c_str(), toStr(env, dic).c_str());
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_hu_orajegyzet_ai_SpellNative_check(JNIEnv *env, jobject, jlong p, jbyteArray word) {
    return reinterpret_cast<Hunspell *>(p)->spell(toStr(env, word)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_hu_orajegyzet_ai_SpellNative_stem(JNIEnv *env, jobject, jlong p, jbyteArray word) {
    std::string out;
    for (const auto &s : reinterpret_cast<Hunspell *>(p)->stem(toStr(env, word))) {
        if (!out.empty()) out += '\n';
        out += s;
    }
    jbyteArray a = env->NewByteArray(static_cast<jsize>(out.size()));
    env->SetByteArrayRegion(a, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return a;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_hu_orajegyzet_ai_SpellNative_suggest(JNIEnv *env, jobject, jlong p, jbyteArray word) {
    std::string out;
    for (const auto &s : reinterpret_cast<Hunspell *>(p)->suggest(toStr(env, word))) {
        if (!out.empty()) out += '\n';
        out += s;
    }
    jbyteArray a = env->NewByteArray(static_cast<jsize>(out.size()));
    env->SetByteArrayRegion(a, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return a;
}
