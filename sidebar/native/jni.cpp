#include <jni.h>
#include "geometry.h"

extern "C" JNIEXPORT jintArray JNICALL
Java_app_freeformwindow_sidebar_NativeGeometry_transform(JNIEnv* env, jclass,
        jintArray start, jintArray screen, jint dx, jint dy, jint grip,
        jint x, jint y, jint dpi, jboolean settle) {
    if (!start || !screen || env->GetArrayLength(start) != 4 || env->GetArrayLength(screen) != 4) {
        return nullptr;
    }
    jint a[4], b[4];
    env->GetIntArrayRegion(start, 0, 4, a);
    env->GetIntArrayRegion(screen, 0, 4, b);
    const auto g = freeform::transform({a[0], a[1], a[2], a[3]}, {b[0], b[1], b[2], b[3]},
                                       dx, dy, grip, x, y, dpi, settle == JNI_TRUE);
    const jint output[]{g.frame.l, g.frame.t, g.frame.r, g.frame.b, g.dpi};
    jintArray result = env->NewIntArray(5);
    if (result) env->SetIntArrayRegion(result, 0, 5, output);
    return result;
}
