// Minimal JNI bridge to DjVuLibre's ddjvuapi: open, page count, render into an Android bitmap, outline.
#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <cstring>
#include "ddjvuapi.h"
#include "miniexp.h"

#define TAG "inkdjvu"

namespace {

struct Doc {
    ddjvu_context_t *ctx = nullptr;
    ddjvu_document_t *doc = nullptr;
    std::string error;
};

// Drain the message queue, remembering the last error; optionally block for the next message.
void pump(Doc *d, bool wait) {
    if (wait) ddjvu_message_wait(d->ctx);
    const ddjvu_message_t *msg;
    while ((msg = ddjvu_message_peek(d->ctx))) {
        if (msg->m_any.tag == DDJVU_ERROR && msg->m_error.message) d->error = msg->m_error.message;
        ddjvu_message_pop(d->ctx);
    }
}

void throwIO(JNIEnv *env, const std::string &m) {
    jclass c = env->FindClass("java/io/IOException");
    env->ThrowNew(c, m.empty() ? "DjVu error" : m.c_str());
}

void destroy(Doc *d) {
    if (d->doc) ddjvu_document_release(d->doc);
    if (d->ctx) ddjvu_context_release(d->ctx);
    delete d;
}

int pageFromUrl(const char *url) {
    if (!url || url[0] != '#') return -1;
    const char *p = url + 1;
    if (!*p) return -1;
    for (const char *q = p; *q; q++) if (*q < '0' || *q > '9') return -1;
    return atoi(p) - 1;
}

// Outline: (bookmarks ("title" "#page" children...) ...) flattened to "level\tpage\ttitle".
void walk(miniexp_t list, int level, std::vector<std::string> &out) {
    for (; miniexp_consp(list); list = miniexp_cdr(list)) {
        miniexp_t item = miniexp_car(list);
        if (!miniexp_consp(item)) continue;
        miniexp_t t = miniexp_car(item);
        miniexp_t rest = miniexp_cdr(item);
        miniexp_t u = miniexp_consp(rest) ? miniexp_car(rest) : miniexp_nil;
        const char *title = miniexp_stringp(t) ? miniexp_to_str(t) : "";
        const char *url = miniexp_stringp(u) ? miniexp_to_str(u) : nullptr;
        out.push_back(std::to_string(level) + "\t" + std::to_string(pageFromUrl(url)) + "\t" + title);
        if (miniexp_consp(rest)) walk(miniexp_cdr(rest), level + 1, out);
    }
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_inkreader_engine_DjvuDocument_nativeOpen(JNIEnv *env, jclass, jstring jpath) {
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    auto *d = new Doc();
    d->ctx = ddjvu_context_create("inkreader");
    if (d->ctx) d->doc = ddjvu_document_create_by_filename_utf8(d->ctx, path, TRUE);
    env->ReleaseStringUTFChars(jpath, path);
    if (!d->ctx || !d->doc) { destroy(d); throwIO(env, "Не удалось открыть DjVu"); return 0; }
    while (!ddjvu_document_decoding_done(d->doc)) pump(d, true);
    if (ddjvu_document_decoding_error(d->doc)) {
        std::string e = d->error; destroy(d); throwIO(env, e); return 0;
    }
    return reinterpret_cast<jlong>(d);
}

JNIEXPORT jint JNICALL
Java_com_inkreader_engine_DjvuDocument_nativePageCount(JNIEnv *, jclass, jlong h) {
    return ddjvu_document_get_pagenum(reinterpret_cast<Doc *>(h)->doc);
}

/** Page size in pixels at its native resolution, packed as (width << 32) | height. */
JNIEXPORT jlong JNICALL
Java_com_inkreader_engine_DjvuDocument_nativePageSize(JNIEnv *env, jclass, jlong h, jint index) {
    auto *d = reinterpret_cast<Doc *>(h);
    ddjvu_pageinfo_t info;
    ddjvu_status_t r;
    while ((r = ddjvu_document_get_pageinfo(d->doc, index, &info)) < DDJVU_JOB_OK) pump(d, true);
    if (r >= DDJVU_JOB_FAILED) { throwIO(env, d->error); return 0; }
    return (static_cast<jlong>(info.width) << 32) | static_cast<jlong>(info.height & 0xffffffff);
}

JNIEXPORT void JNICALL
Java_com_inkreader_engine_DjvuDocument_nativeRender(JNIEnv *env, jclass, jlong h, jint index, jobject bitmap) {
    auto *d = reinterpret_cast<Doc *>(h);
    AndroidBitmapInfo bi;
    if (AndroidBitmap_getInfo(env, bitmap, &bi) != ANDROID_BITMAP_RESULT_SUCCESS ||
        bi.format != ANDROID_BITMAP_FORMAT_RGBA_8888) { throwIO(env, "bad bitmap"); return; }

    ddjvu_page_t *page = ddjvu_page_create_by_pageno(d->doc, index);
    if (!page) { throwIO(env, "no page"); return; }
    while (!ddjvu_page_decoding_done(page)) pump(d, true);
    if (ddjvu_page_decoding_error(page)) { ddjvu_page_release(page); throwIO(env, d->error); return; }

    // Page rectangle = the whole bitmap (the caller sized it to the page's aspect ratio).
    ddjvu_rect_t rect = {0, 0, bi.width, bi.height};
    // Android RGBA_8888 in memory is R,G,B,A bytes: as a little-endian uint32 that is 0xAABBGGRR.
    unsigned int masks[4] = {0x000000ff, 0x0000ff00, 0x00ff0000, 0xff000000};
    ddjvu_format_t *fmt = ddjvu_format_create(DDJVU_FORMAT_RGBMASK32, 4, masks);
    ddjvu_format_set_row_order(fmt, 1);
    ddjvu_format_set_y_direction(fmt, 1);

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        ddjvu_format_release(fmt); ddjvu_page_release(page); throwIO(env, "lock failed"); return;
    }
    // Background is white where DjVu leaves pixels untouched (e.g. render failure for a layer).
    memset(pixels, 0xff, static_cast<size_t>(bi.stride) * bi.height);
    int ok = ddjvu_page_render(page, DDJVU_RENDER_COLOR, &rect, &rect, fmt, bi.stride, static_cast<char *>(pixels));
    // Our masks never set alpha; make the bitmap opaque.
    if (ok) {
        for (uint32_t y = 0; y < bi.height; y++) {
            auto *row = reinterpret_cast<uint32_t *>(static_cast<char *>(pixels) + y * bi.stride);
            for (uint32_t x = 0; x < bi.width; x++) row[x] |= 0xff000000;
        }
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    ddjvu_format_release(fmt);
    ddjvu_page_release(page);
    if (!ok) __android_log_print(ANDROID_LOG_WARN, TAG, "render failed for page %d", index);
}

JNIEXPORT jobjectArray JNICALL
Java_com_inkreader_engine_DjvuDocument_nativeOutline(JNIEnv *env, jclass, jlong h) {
    auto *d = reinterpret_cast<Doc *>(h);
    miniexp_t outline;
    while ((outline = ddjvu_document_get_outline(d->doc)) == miniexp_dummy) pump(d, true);
    std::vector<std::string> items;
    if (miniexp_consp(outline) && miniexp_car(outline) == miniexp_symbol("bookmarks"))
        walk(miniexp_cdr(outline), 0, items);
    if (outline != miniexp_nil) ddjvu_miniexp_release(d->doc, outline);
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(items.size()), env->FindClass("java/lang/String"), nullptr);
    for (size_t i = 0; i < items.size(); i++) {
        jstring s = env->NewStringUTF(items[i].c_str());
        env->SetObjectArrayElement(arr, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return arr;
}

JNIEXPORT void JNICALL
Java_com_inkreader_engine_DjvuDocument_nativeClose(JNIEnv *, jclass, jlong h) {
    destroy(reinterpret_cast<Doc *>(h));
}

} // extern "C"
