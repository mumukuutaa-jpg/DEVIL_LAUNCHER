#ifndef TEST_JNI_H
#define TEST_JNI_H
#include <stdint.h>
#define JNIEXPORT
#define JNICALL
#define JNI_TRUE 1
#define JNI_FALSE 0
typedef unsigned char jboolean;
typedef int64_t jlong;
typedef void *jclass;
typedef void *jstring;
typedef struct JNINativeInterface_ {
    const char *(*GetStringUTFChars)(struct JNINativeInterface_ **, jstring, jboolean *);
    void (*ReleaseStringUTFChars)(struct JNINativeInterface_ **, jstring, const char *);
} *JNIEnv;
#endif
