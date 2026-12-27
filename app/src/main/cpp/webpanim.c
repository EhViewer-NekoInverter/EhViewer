/*
 * Copyright 2026 Moedog
 *
 * This file is part of EhViewer
 *
 * EhViewer is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * EhViewer is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with EhViewer.
 * If not, see <https://www.gnu.org/licenses/>.
 */

// Animated WebP for Android versions before 9, whose platform decoder only reads the first frame.

#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include <android/bitmap.h>
#include <android/log.h>
#include <webp/demux.h>

#define LOG_TAG "webpAnim"

#include "ehviewer.h"

typedef struct {
    WebPAnimDecoder *decoder;
    uint8_t *data;
    int width;
    int height;
} WebpAnim;

// Returns a handle or 0, size receives the width and the height of the canvas
JNIEXPORT jlong JNICALL
Java_com_hippo_ehviewer_jni_WebpAnimKt_webpAnimCreate(JNIEnv *env, jclass clazz, jobject buffer, jintArray size) {
    const uint8_t *addr = (*env)->GetDirectBufferAddress(env, buffer);
    jlong length = (*env)->GetDirectBufferCapacity(env, buffer);
    if (addr == NULL || length <= 0) return 0;
    WebpAnim *anim = calloc(1, sizeof(WebpAnim));
    if (anim == NULL) return 0;
    // The decoder reads the data on every frame, so it can't depend on the lifetime of the buffer
    anim->data = malloc((size_t) length);
    if (anim->data == NULL) {
        free(anim);
        return 0;
    }
    memcpy(anim->data, addr, (size_t) length);
    WebPData webp_data = {anim->data, (size_t) length};
    WebPAnimDecoderOptions options;
    if (!WebPAnimDecoderOptionsInit(&options)) goto fail;
    // Bitmaps are premultiplied
    options.color_mode = MODE_rgbA;
    options.use_threads = 1;
    anim->decoder = WebPAnimDecoderNew(&webp_data, &options);
    if (anim->decoder == NULL) goto fail;
    WebPAnimInfo info;
    if (!WebPAnimDecoderGetInfo(anim->decoder, &info)) goto fail;
    anim->width = (int) info.canvas_width;
    anim->height = (int) info.canvas_height;
    jint out[2] = {anim->width, anim->height};
    (*env)->SetIntArrayRegion(env, size, 0, 2, out);
    return (jlong) (intptr_t) anim;
    fail:
    if (anim->decoder != NULL) WebPAnimDecoderDelete(anim->decoder);
    free(anim->data);
    free(anim);
    return 0;
}

// Decodes the next frame into the bitmap, which has to be as large as the canvas, and returns the time in
// milliseconds at which the frame ends, or -1 on failure. Wraps around after the last frame.
JNIEXPORT jint JNICALL
Java_com_hippo_ehviewer_jni_WebpAnimKt_webpAnimNext(JNIEnv *env, jclass clazz, jlong handle, jobject bitmap) {
    WebpAnim *anim = (WebpAnim *) (intptr_t) handle;
    if (anim == NULL) return -1;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) < 0 || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        (int) info.width != anim->width || (int) info.height != anim->height)
        return -1;
    if (!WebPAnimDecoderHasMoreFrames(anim->decoder)) WebPAnimDecoderReset(anim->decoder);
    uint8_t *frame = NULL;
    int timestamp = 0;
    if (!WebPAnimDecoderGetNext(anim->decoder, &frame, &timestamp) || frame == NULL) return -1;
    void *pixels = NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) < 0 || pixels == NULL) return -1;
    size_t row = (size_t) anim->width * 4;
    for (int y = 0; y < anim->height; y++) {
        memcpy((uint8_t *) pixels + (size_t) y * info.stride, frame + (size_t) y * row, row);
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    return timestamp;
}

JNIEXPORT void JNICALL
Java_com_hippo_ehviewer_jni_WebpAnimKt_webpAnimDestroy(JNIEnv *env, jclass clazz, jlong handle) {
    WebpAnim *anim = (WebpAnim *) (intptr_t) handle;
    if (anim == NULL) return;
    WebPAnimDecoderDelete(anim->decoder);
    free(anim->data);
    free(anim);
}
