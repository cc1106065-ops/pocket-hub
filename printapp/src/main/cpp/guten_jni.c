#include <jni.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "GutenBridge", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "GutenBridge", __VA_ARGS__)

typedef enum {
    STP_IMAGE_STATUS_OK = 0,
    STP_IMAGE_STATUS_ABORT = 1
} stp_image_status_t;

typedef struct stp_image {
    void (*init)(struct stp_image *image);
    void (*reset)(struct stp_image *image);
    int (*width)(struct stp_image *image);
    int (*height)(struct stp_image *image);
    const char *(*get_appname)(struct stp_image *image);
    void (*conclude)(struct stp_image *image);
    stp_image_status_t (*get_row)(struct stp_image *image, unsigned char *data, size_t byte_limit, int row);
    void *rep;
} stp_image_t;

typedef void (*stp_outfunc_t)(void *data, const char *buffer, size_t bytes);

/* Gutenprint 5.2.8 C API (int page/dimension args on ARM64!) */
typedef void (*fn_stp_init)(void);
typedef int (*fn_stp_get_printer_count)(void);
typedef const void *(*fn_stp_get_printer_by_driver)(const char *driver);
typedef void *(*fn_stp_vars_create)(void);
typedef void (*fn_stp_vars_destroy)(void *v);
typedef void (*fn_stp_set_printer_defaults)(void *v, const void *printer, const char *ppd_file);
typedef void (*fn_stp_set_driver)(void *v, const char *driver);
typedef void (*fn_stp_set_string_parameter)(void *v, const char *parameter, const char *value);
typedef void (*fn_stp_clear_string_parameter)(void *v, const char *parameter);
typedef const char *(*fn_stp_get_string_parameter)(const void *v, const char *parameter);
typedef void (*fn_stp_set_page_width)(void *v, int value);
typedef void (*fn_stp_set_page_height)(void *v, int value);
typedef void (*fn_stp_set_left)(void *v, int value);
typedef void (*fn_stp_set_top)(void *v, int value);
typedef void (*fn_stp_set_width)(void *v, int value);
typedef void (*fn_stp_set_height)(void *v, int value);
typedef void (*fn_stp_get_media_size)(const void *v, int *width, int *height);
typedef void (*fn_stp_get_imageable_area)(const void *v, int *left, int *right, int *bottom, int *top);
typedef void (*fn_stp_set_outfunc)(void *v, stp_outfunc_t outfunc);
typedef void (*fn_stp_set_outdata)(void *v, void *outdata);
typedef void (*fn_stp_set_errfunc)(void *v, stp_outfunc_t errfunc);
typedef void (*fn_stp_set_errdata)(void *v, void *errdata);
typedef int (*fn_stp_verify)(void *v);
typedef int (*fn_stp_start_job)(const void *v, stp_image_t *image);
typedef int (*fn_stp_print)(const void *v, stp_image_t *image);
typedef int (*fn_stp_end_job)(const void *v, stp_image_t *image);

static void *g_lib = NULL;
static int g_inited = 0;
static char g_last_err[512] = "";

static fn_stp_init p_stp_init = NULL;
static fn_stp_get_printer_count p_stp_get_printer_count = NULL;
static fn_stp_get_printer_by_driver p_stp_get_printer_by_driver = NULL;
static fn_stp_vars_create p_stp_vars_create = NULL;
static fn_stp_vars_destroy p_stp_vars_destroy = NULL;
static fn_stp_set_printer_defaults p_stp_set_printer_defaults = NULL;
static fn_stp_set_driver p_stp_set_driver = NULL;
static fn_stp_set_string_parameter p_stp_set_string_parameter = NULL;
static fn_stp_clear_string_parameter p_stp_clear_string_parameter = NULL;
static fn_stp_get_string_parameter p_stp_get_string_parameter = NULL;
static fn_stp_set_page_width p_stp_set_page_width = NULL;
static fn_stp_set_page_height p_stp_set_page_height = NULL;
static fn_stp_set_left p_stp_set_left = NULL;
static fn_stp_set_top p_stp_set_top = NULL;
static fn_stp_set_width p_stp_set_width = NULL;
static fn_stp_set_height p_stp_set_height = NULL;
static fn_stp_get_media_size p_stp_get_media_size = NULL;
static fn_stp_get_imageable_area p_stp_get_imageable_area = NULL;
static fn_stp_set_outfunc p_stp_set_outfunc = NULL;
static fn_stp_set_outdata p_stp_set_outdata = NULL;
static fn_stp_set_errfunc p_stp_set_errfunc = NULL;
static fn_stp_set_errdata p_stp_set_errdata = NULL;
static fn_stp_verify p_stp_verify = NULL;
static fn_stp_start_job p_stp_start_job = NULL;
static fn_stp_print p_stp_print = NULL;
static fn_stp_end_job p_stp_end_job = NULL;

static int ensure_loaded(const char *so_path, const char *data_path) {
    if (g_inited) return 1;
    if (data_path && data_path[0]) {
        setenv("STP_DATA_PATH", data_path, 1);
        setenv("STP_MODULE_PATH", data_path, 1);
    }
    if (!g_lib && so_path && so_path[0]) {
        g_lib = dlopen(so_path, RTLD_NOW);
    }
    if (!g_lib) {
        g_lib = dlopen("libgutenprint.so", RTLD_NOW);
    }
    if (!g_lib) {
        snprintf(g_last_err, sizeof(g_last_err), "dlopen failed: %s", dlerror());
        return 0;
    }

    p_stp_init = (fn_stp_init)dlsym(g_lib, "stp_init");
    p_stp_get_printer_count = (fn_stp_get_printer_count)dlsym(g_lib, "stp_printer_model_count");
    if (!p_stp_get_printer_count) {
        p_stp_get_printer_count = (fn_stp_get_printer_count)dlsym(g_lib, "stp_get_printer_count");
    }
    p_stp_get_printer_by_driver = (fn_stp_get_printer_by_driver)dlsym(g_lib, "stp_get_printer_by_driver");
    p_stp_vars_create = (fn_stp_vars_create)dlsym(g_lib, "stp_vars_create");
    p_stp_vars_destroy = (fn_stp_vars_destroy)dlsym(g_lib, "stp_vars_destroy");
    p_stp_set_printer_defaults = (fn_stp_set_printer_defaults)dlsym(g_lib, "stp_set_printer_defaults");
    p_stp_set_driver = (fn_stp_set_driver)dlsym(g_lib, "stp_set_driver");
    p_stp_set_string_parameter = (fn_stp_set_string_parameter)dlsym(g_lib, "stp_set_string_parameter");
    p_stp_clear_string_parameter = (fn_stp_clear_string_parameter)dlsym(g_lib, "stp_clear_string_parameter");
    p_stp_get_string_parameter = (fn_stp_get_string_parameter)dlsym(g_lib, "stp_get_string_parameter");
    p_stp_set_page_width = (fn_stp_set_page_width)dlsym(g_lib, "stp_set_page_width");
    p_stp_set_page_height = (fn_stp_set_page_height)dlsym(g_lib, "stp_set_page_height");
    p_stp_set_left = (fn_stp_set_left)dlsym(g_lib, "stp_set_left");
    p_stp_set_top = (fn_stp_set_top)dlsym(g_lib, "stp_set_top");
    p_stp_set_width = (fn_stp_set_width)dlsym(g_lib, "stp_set_width");
    p_stp_set_height = (fn_stp_set_height)dlsym(g_lib, "stp_set_height");
    p_stp_get_media_size = (fn_stp_get_media_size)dlsym(g_lib, "stp_get_media_size");
    p_stp_get_imageable_area = (fn_stp_get_imageable_area)dlsym(g_lib, "stp_get_imageable_area");
    p_stp_set_outfunc = (fn_stp_set_outfunc)dlsym(g_lib, "stp_set_outfunc");
    p_stp_set_outdata = (fn_stp_set_outdata)dlsym(g_lib, "stp_set_outdata");
    p_stp_set_errfunc = (fn_stp_set_errfunc)dlsym(g_lib, "stp_set_errfunc");
    p_stp_set_errdata = (fn_stp_set_errdata)dlsym(g_lib, "stp_set_errdata");
    p_stp_verify = (fn_stp_verify)dlsym(g_lib, "stp_verify");
    p_stp_start_job = (fn_stp_start_job)dlsym(g_lib, "stp_start_job");
    p_stp_print = (fn_stp_print)dlsym(g_lib, "stp_print");
    p_stp_end_job = (fn_stp_end_job)dlsym(g_lib, "stp_end_job");

    if (!p_stp_init || !p_stp_vars_create || !p_stp_print || !p_stp_set_outfunc) {
        snprintf(g_last_err, sizeof(g_last_err), "Missing core stp_* symbols");
        return 0;
    }
    p_stp_init();
    g_inited = 1;
    return 1;
}

typedef struct {
    const unsigned char *rgb;
    int width;
    int height;
} rgb_rep_t;

static void img_noop(stp_image_t *img) { (void)img; }
static int img_width(stp_image_t *img) { return ((rgb_rep_t *)img->rep)->width; }
static int img_height(stp_image_t *img) { return ((rgb_rep_t *)img->rep)->height; }
static const char *img_appname(stp_image_t *img) { (void)img; return "DirectPrint"; }
static stp_image_status_t img_get_row(stp_image_t *img, unsigned char *data, size_t byte_limit, int row) {
    rgb_rep_t *r = (rgb_rep_t *)img->rep;
    if (row < 0 || row >= r->height) return STP_IMAGE_STATUS_ABORT;
    size_t row_bytes = (size_t)r->width * 3;
    size_t to_copy = row_bytes < byte_limit ? row_bytes : byte_limit;
    memcpy(data, r->rgb + (size_t)row * row_bytes, to_copy);
    return STP_IMAGE_STATUS_OK;
}

typedef struct {
    FILE *fp;
    long total_bytes;
} file_out_t;

static void file_outfunc(void *data, const char *buffer, size_t bytes) {
    file_out_t *fo = (file_out_t *)data;
    if (fo && fo->fp && bytes > 0) {
        fwrite(buffer, 1, bytes, fo->fp);
        fo->total_bytes += (long)bytes;
    }
}

typedef struct {
    char buf[512];
    size_t len;
} err_out_t;

static void err_outfunc(void *data, const char *buffer, size_t bytes) {
    err_out_t *eo = (err_out_t *)data;
    if (!eo || !buffer || bytes == 0) return;
    size_t avail = sizeof(eo->buf) - 1 - eo->len;
    size_t n = bytes < avail ? bytes : avail;
    if (n > 0) {
        memcpy(eo->buf + eo->len, buffer, n);
        eo->len += n;
        eo->buf[eo->len] = '\0';
    }
}

/* Fill a parameter only if currently unset */
static void set_if_unset(void *v, const char *key, const char *val) {
    if (!p_stp_set_string_parameter || !val || !val[0]) return;
    const char *cur = p_stp_get_string_parameter ? p_stp_get_string_parameter(v, key) : NULL;
    if (!cur || !cur[0]) {
        p_stp_set_string_parameter(v, key, val);
    }
}

/* Try overriding an optional parameter ONLY when v is already valid; revert if stp_verify rejects it */
static void try_override_param(void *v, const char *key, const char *val) {
    if (!p_stp_set_string_parameter || !val || !val[0]) return;
    char prev[128] = "";
    int had_prev = 0;
    if (p_stp_get_string_parameter) {
        const char *old = p_stp_get_string_parameter(v, key);
        if (old && old[0]) {
            snprintf(prev, sizeof(prev), "%s", old);
            had_prev = 1;
        }
    }
    p_stp_set_string_parameter(v, key, val);
    if (p_stp_verify && !p_stp_verify(v)) {
        if (had_prev) {
            p_stp_set_string_parameter(v, key, prev);
        } else if (p_stp_clear_string_parameter) {
            p_stp_clear_string_parameter(v, key);
        }
    }
}

JNIEXPORT jstring JNICALL
Java_com_pockethub_print_GutenBridge_nativeProbe(JNIEnv *env, jclass clazz, jstring soPath, jstring dataPath) {
    (void)clazz;
    const char *path = soPath ? (*env)->GetStringUTFChars(env, soPath, NULL) : NULL;
    const char *dpath = dataPath ? (*env)->GetStringUTFChars(env, dataPath, NULL) : NULL;
    int ok = ensure_loaded(path, dpath);
    if (path) (*env)->ReleaseStringUTFChars(env, soPath, path);
    if (dpath) (*env)->ReleaseStringUTFChars(env, dataPath, dpath);
    if (!ok) {
        return (*env)->NewStringUTF(env, "ERR: libgutenprint.so 加载失败");
    }
    int count = p_stp_get_printer_count ? p_stp_get_printer_count() : -1;
    const void *ip2700 = p_stp_get_printer_by_driver ? p_stp_get_printer_by_driver("bjc-PIXUS-iP2700") : NULL;
    char buf[256];
    snprintf(buf, sizeof(buf), "OK|printers=%d|ip2700=%s", count, ip2700 ? "FOUND" : "NONE");
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jstring JNICALL
Java_com_pockethub_print_GutenBridge_nativeGetLastError(JNIEnv *env, jclass clazz) {
    (void)clazz;
    return (*env)->NewStringUTF(env, g_last_err);
}

JNIEXPORT jlong JNICALL
Java_com_pockethub_print_GutenBridge_nativeRenderRgbToFile(
    JNIEnv *env,
    jclass clazz,
    jstring soPath,
    jstring dataPath,
    jstring driverName,
    jbyteArray rgbData,
    jint width,
    jint height,
    jstring pageSize,
    jdouble pagePtW,
    jdouble pagePtH,
    jstring printingMode,
    jstring quality,
    jstring inputSlot,
    jstring mediaType,
    jstring outFilePath
) {
    (void)clazz;
    g_last_err[0] = '\0';
    const char *so_p = soPath ? (*env)->GetStringUTFChars(env, soPath, NULL) : NULL;
    const char *data_p = dataPath ? (*env)->GetStringUTFChars(env, dataPath, NULL) : NULL;
    int ok = ensure_loaded(so_p, data_p);
    if (so_p) (*env)->ReleaseStringUTFChars(env, soPath, so_p);
    if (data_p) (*env)->ReleaseStringUTFChars(env, dataPath, data_p);
    if (!ok) return -1L;

    const char *drv = (*env)->GetStringUTFChars(env, driverName, NULL);
    const char *ps = (*env)->GetStringUTFChars(env, pageSize, NULL);
    const char *pm = (*env)->GetStringUTFChars(env, printingMode, NULL);
    const char *qual = (*env)->GetStringUTFChars(env, quality, NULL);
    const char *slot = (*env)->GetStringUTFChars(env, inputSlot, NULL);
    const char *mtype = (*env)->GetStringUTFChars(env, mediaType, NULL);
    const char *out_p = (*env)->GetStringUTFChars(env, outFilePath, NULL);
    jbyte *rgb = (*env)->GetByteArrayElements(env, rgbData, NULL);

    long result = -2L;
    FILE *fp = fopen(out_p, "wb");
    if (fp && rgb) {
        const void *printer = p_stp_get_printer_by_driver ? p_stp_get_printer_by_driver(drv) : NULL;
        void *v = p_stp_vars_create();

        /* Always call stp_set_printer_defaults so ALL mandatory Canon parameters are populated! */
        if (printer && p_stp_set_printer_defaults) {
            p_stp_set_printer_defaults(v, printer, NULL);
        } else if (p_stp_set_driver) {
            p_stp_set_driver(v, drv);
        }

        err_out_t eo;
        memset(&eo, 0, sizeof(eo));
        if (p_stp_set_errfunc) p_stp_set_errfunc(v, err_outfunc);
        if (p_stp_set_errdata) p_stp_set_errdata(v, &eo);

        /* Core image input format */
        if (p_stp_set_string_parameter) {
            p_stp_set_string_parameter(v, "ChannelBitDepth", "8");
            p_stp_set_string_parameter(v, "InputImageType", "RGB");
            p_stp_set_string_parameter(v, "PageSize", ps && ps[0] ? ps : "A4");
        }

        /* Belt-and-suspenders: ensure the 6 mandatory Canon params are never empty */
        set_if_unset(v, "MediaType", "Plain");
        set_if_unset(v, "InputSlot", "Auto");
        set_if_unset(v, "Resolution", "600x600dpi");
        set_if_unset(v, "InkType", "CMYK");
        set_if_unset(v, "ColorCorrection", "Default");
        set_if_unset(v, "DitherAlgorithm", "Adaptive");
        set_if_unset(v, "PrintingMode", "Color");

        /* Query exact media size & imageable area (int points in Gutenprint 5.2.8) */
        int pw = (int)(pagePtW > 50.0 ? pagePtW : 595.0);
        int ph = (int)(pagePtH > 50.0 ? pagePtH : 842.0);
        if (p_stp_get_media_size) {
            int mw = 0, mh = 0;
            p_stp_get_media_size(v, &mw, &mh);
            if (mw > 50 && mh > 50) {
                pw = mw;
                ph = mh;
            }
        }
        int left = 10, right = pw - 10, bottom = ph - 10, top = 10;
        if (p_stp_get_imageable_area) {
            int il = 0, ir = 0, ib = 0, it = 0;
            p_stp_get_imageable_area(v, &il, &ir, &ib, &it);
            if (ir > il && ib > it) {
                left = il;
                right = ir;
                bottom = ib;
                top = it;
            }
        }
        if (p_stp_set_page_width) p_stp_set_page_width(v, pw);
        if (p_stp_set_page_height) p_stp_set_page_height(v, ph);
        if (p_stp_set_left) p_stp_set_left(v, left);
        if (p_stp_set_top) p_stp_set_top(v, top);
        if (p_stp_set_width) p_stp_set_width(v, right - left);
        if (p_stp_set_height) p_stp_set_height(v, bottom - top);

        /* Verify baseline first; only override optional user modes if baseline passes */
        int base_ok = p_stp_verify ? p_stp_verify(v) : 1;
        if (!base_ok) {
            /* Fallback InputSlot/Resolution candidates for Canon iP2700 */
            eo.len = 0; eo.buf[0] = '\0';
            if (p_stp_set_string_parameter) {
                p_stp_set_string_parameter(v, "InputSlot", "Switch");
                p_stp_set_string_parameter(v, "Resolution", "600x600dpi_draft");
                p_stp_set_string_parameter(v, "InkType", "CMYK");
            }
            base_ok = p_stp_verify ? p_stp_verify(v) : 1;
        }
        if (base_ok) {
            eo.len = 0; eo.buf[0] = '\0';
            try_override_param(v, "PrintingMode", pm);
            try_override_param(v, "MediaType", mtype);
            try_override_param(v, "Quality", qual);
        }
        (void)slot;

        eo.len = 0; eo.buf[0] = '\0';
        int verified = p_stp_verify ? p_stp_verify(v) : 1;

        file_out_t fo = { fp, 0L };
        p_stp_set_outfunc(v, file_outfunc);
        p_stp_set_outdata(v, &fo);

        rgb_rep_t rep = { (const unsigned char *)rgb, width, height };
        stp_image_t img;
        memset(&img, 0, sizeof(img));
        img.init = img_noop;
        img.reset = img_noop;
        img.width = img_width;
        img.height = img_height;
        img.get_appname = img_appname;
        img.conclude = img_noop;
        img.get_row = img_get_row;
        img.rep = &rep;

        int st1 = p_stp_start_job ? p_stp_start_job(v, &img) : 1;
        int st2 = p_stp_print(v, &img);
        int st3 = p_stp_end_job ? p_stp_end_job(v, &img) : 1;
        LOGI("Gutenprint job: verify=%d start=%d print=%d end=%d pw=%d ph=%d bytes=%ld err=%s",
             verified, st1, st2, st3, pw, ph, fo.total_bytes, eo.buf);

        if (fo.total_bytes <= 0) {
            snprintf(g_last_err, sizeof(g_last_err),
                     "v=%d s=%d p=%d e=%d %dx%d %s",
                     verified, st1, st2, st3, pw, ph, eo.buf);
        }

        result = fo.total_bytes;
        if (p_stp_vars_destroy) p_stp_vars_destroy(v);
    }

    if (fp) fclose(fp);
    if (rgb) (*env)->ReleaseByteArrayElements(env, rgbData, rgb, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, driverName, drv);
    (*env)->ReleaseStringUTFChars(env, pageSize, ps);
    (*env)->ReleaseStringUTFChars(env, printingMode, pm);
    (*env)->ReleaseStringUTFChars(env, quality, qual);
    (*env)->ReleaseStringUTFChars(env, inputSlot, slot);
    (*env)->ReleaseStringUTFChars(env, mediaType, mtype);
    (*env)->ReleaseStringUTFChars(env, outFilePath, out_p);
    return result;
}
