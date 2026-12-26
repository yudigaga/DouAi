#include <jni.h>
#include <string.h>

JNIEXPORT jobject JNICALL
Java_com_douai_module_feature_NativeCommentAudioModel_create413(
        JNIEnv *env, jclass owner, jclass type, jobject file, jobject wave, jobject duration) {
    (void)owner;
    jfieldID local_file = (*env)->GetFieldID(env, type, "localFile", "Ljava/io/File;");
    if (local_file == NULL) return NULL;
    jfieldID wave_list = (*env)->GetFieldID(env, type, "waveList", "Ljava/util/List;");
    if (wave_list == NULL) return NULL;
    jfieldID length = (*env)->GetFieldID(env, type, "duration", "Ljava/lang/Long;");
    if (length == NULL) return NULL;
    jfieldID video_id = (*env)->GetFieldID(env, type, "vid", "Ljava/lang/String;");
    if (video_id == NULL) return NULL;

    /* The verified class has no constructor and the host's inlined initialization only sets these fields. */
    jobject audio = (*env)->AllocObject(env, type);
    if (audio == NULL) return NULL;
    (*env)->SetObjectField(env, audio, local_file, file);
    (*env)->SetObjectField(env, audio, wave_list, wave);
    (*env)->SetObjectField(env, audio, length, duration);
    (*env)->SetObjectField(env, audio, video_id, NULL);
    return audio;
}

JNIEXPORT jobject JNICALL
Java_com_douai_module_feature_NativeCommentThreadBuilder_allocate413(
        JNIEnv *env, jclass owner, jclass type) {
    (void)owner;
    if (type == NULL) return NULL;
    jclass class_type = (*env)->GetObjectClass(env, type);
    if (class_type == NULL) return NULL;
    jmethodID get_name = (*env)->GetMethodID(env, class_type, "getName", "()Ljava/lang/String;");
    if (get_name == NULL) return NULL;
    jstring name = (jstring)(*env)->CallObjectMethod(env, type, get_name);
    if (name == NULL || (*env)->ExceptionCheck(env)) return NULL;
    const char *chars = (*env)->GetStringUTFChars(env, name, NULL);
    if (chars == NULL) return NULL;
    int matching_type = strcmp(chars, "X.0fVv") == 0 || strcmp(chars, "X.0cU0") == 0;
    (*env)->ReleaseStringUTFChars(env, name, chars);
    return matching_type ? (*env)->AllocObject(env, type) : NULL;
}
