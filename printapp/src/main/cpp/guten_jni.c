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

typedef void (*fn_stp_init)(void);
typedef int (*fn_stp_get_printer_count)(void);
typedef const void *(*fn_stp_get_printer_by_driver)(const char *driver);
typedef const void *(*fn_stp_get_printer_by_index)(int idx);
typedef const char *(*fn_stp_printer_get_driver)(const void *printer);
typedef void *(*fn_stp_vars_create)(void);
typedef void (*fn_stp_vars_destroy)(void *v);
typedef void (*fn_stp_set_printer_defaults)(void *v, const void *printer, const char *ppd_file);
typedef void (*fn_stp_set_driver)(void *v, const char *driver);
typedef void (*fn_stp_set_string_parameter)(void *v, const char *parameter, const char *value);
typedef void (*fn_stp_set_page_width)(void *v, double value);
typedef void (*fn_stp_set_page_height)(void *v, double value);
typedef void (*fn_stp_set_left)(void *v, double value);
typedef void (*fn_stp_set_top)(void *v, double value);
typedef void (*fn_stp_set_width)(void *v, double value);
typedef void (*fn_stp_set_height)(void *v, double value);
typedef void (*fn_stp_set_outfunc)(void *v, stp_outfunc_t outfunc);
typedef void (*fn_stp_set_outdata)(void *v, void *outdata);
typedef int (*fn_stp_start_job)(const void *v, stp_image_t *image);
typedef int (*fn_stp_print)(const void *v, stp_image_t *image);
typedef int (*fn_stp_end_job)(const void *v, stp_image_t *image);

static void *g_lib = NULL;
static int g_inited = 0;

static fn_stp_init p_stp_init = NULL;
static fn_stp_get_printer_count p_stp_get_printer_count = NULL;
static fn_stp_get_printer_by_driver p_stp_get_printer_by_driver = NULL;
static fn_stp_get_printer_by_index p_stp_get_printer_by_index = NULL;
static fn_stp_printer_get_driver p_stp_printer_get_driver = NULL;
static fn_stp_vars_create p_stp_vars_create = NULL;
static fn_stp_vars_destroy p_stp_vars_destroy = NULL;
static fn_stp_set_printer_defaults p_stp_set_printer_defaults = NULL;
static fn_stp_set_driver p_stp_set_driver = NULL;
static fn_stp_set_string_parameter p_stp_set_string_parameter = NULL;
static fn_stp_set_page_width p_stp_set_page_width = NULL;
static fn_stp_set_page_height p_stp_set_page_height = NULL;
static fn_stp_set_left p_stp_set_left = NULL;
static fn_stp_set_top p_stp_set_top = NULL;
static fn_stp_set_width p_stp_set_width = NULL;
static fn_stp_set_height p_stp_set_height = NULL;
static fn_stp_set_outfunc p_stp_set_outfunc = NULL;
static fn_stp_set_outdata p_stp_set_outdata = NULL;
static fn_stp_start_job p_stp_start_job = NULL;
static fn_stp_print p_stp_print = NULL;
static fn_stp_end_job p_stp_end_job = NULL;

static int ensure_loaded(const char *so_path, const char *data_path) {
    if (g_inited) return 1;
    if (data_path && data_path[0]) {
        setenv("STP_DATA_PATH", data_path, 1);
        setenv("STP_MODULE_PATH", data_path, 1);
        LOGI("Set STP_DATA_PATH=%s", data_path);
    }
    if (!g_lib && so_path && so_path[0]) {
        g_lib = dlopen(so_path, RTLD_NOW);
    }
    if (!g_lib) {
        g_lib = dlopen("libgutenprint.so", RTLD_NOW);
    }
    if (!g_lib) {
        LOGE("dlopen failed: %s", dlerror());
        return 0;
    }

    p_stp_init = (fn_stp_init)dlsym(g_lib, "stp_init");
    p_stp_get_printer_count = (fn_stp_get_printer_count)dlsym(g_lib, "stp_printer_model_count");
    if (!p_stp_get_printer_count) {
        p_stp_get_printer_count = (fn_stp_get_printer_count)dlsym(g_lib, "stp_get_printer_count");
    }
    p_stp_get_printer_by_driver = (fn_stp_get_printer_by_driver)dlsym(g_lib, "stp_get_printer_by_driver");
    p_stp_get_printer_by_index = (fn_stp_get_printer_by_index)dlsym(g_lib, "stp_get_printer_by_index");
    p_stp_printer_get_driver = (fn_stp_printer_get_driver)dlsym(g_lib, "stp_printer_get_driver");
    p_stp_vars_create = (fn_stp_vars_create)dlsym(g_lib, "stp_vars_create");
    p_stp_vars_destroy = (fn_stp_vars_destroy)dlsym(g_lib, "stp_vars_destroy");
    p_stp_set_printer_defaults = (fn_stp_set_printer_defaults)dlsym(g_lib, "stp_set_printer_defaults");
    p_stp_set_driver = (fn_stp_set_driver)dlsym(g_lib, "stp_set_driver");
    p_stp_set_string_parameter = (fn_stp_set_string_parameter)dlsym(g_lib, "stp_set_string_parameter");
    p_stp_set_page_width = (fn_stp_set_page_width)dlsym(g_lib, "stp_set_page_width");
    p_stp_set_page_height = (fn_stp_set_page_height)dlsym(g_lib, "stp_set_page_height");
    p_stp_set_left = (fn_stp_set_left)dlsym(g_lib, "stp_set_left");
    p_stp_set_top = (fn_stp_set_top)dlsym(g_lib, "stp_set_top");
    p_stp_set_width = (fn_stp_set_width)dlsym(g_lib, "stp_set_width");
    p_stp_set_height = (fn_stp_set_height)dlsym(g_lib, "stp_set_height");
    p_stp_set_outfunc = (fn_stp_set_outfunc)dlsym(g_lib, "stp_set_outfunc");
    p_stp_set_outdata = (fn_stp_set_outdata)dlsym(g_lib, "stp_set_outdata");
    p_stp_start_job = (fn_stp_start_job)dlsym(g_lib, "stp_start_job");
    p_stp_print = (fn_stp_print)dlsym(g_lib, "stp_print");
    p_stp_end_job = (fn_stp_end_job)dlsym(g_lib, "stp_end_job");

    if (!p_stp_init || !p_stp_vars_create || !p_stp_print || !p_stp_set_outfunc) {
        LOGE("Missing core stp_* symbols");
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
        void *v = p_stp_vars_create();
        const void *printer = p_stp_get_printer_by_driver ? p_stp_get_printer_by_driver(drv) : NULL;
        if (printer && p_stp_set_printer_defaults) {
            p_stp_set_printer_defaults(v, printer, NULL);
        } else if (p_stp_set_driver) {
            p_stp_set_driver(v, drv);
        }

        if (p_stp_set_string_parameter) {
            p_stp_set_string_parameter(v, "PageSize", ps && ps[0] ? ps : "A4");
            p_stp_set_string_parameter(v, "InputSlot", slot && slot[0] ? slot : "Standard");
            p_stp_set_string_parameter(v, "MediaType", mtype && mtype[0] ? mtype : "Plain");
            p_stp_set_string_parameter(v, "Quality", qual && qual[0] ? qual : "Standard");
            p_stp_set_string_parameter(v, "ColorCorrection", "Default");
            p_stp_set_string_parameter(v, "ChannelBitDepth", "8");
            p_stp_set_string_parameter(v, "InputImageType", "RGB");
            p_stp_set_string_parameter(v, "PrintingMode", pm && pm[0] ? pm : "BW");
        }
        double pw = pagePtW > 50.0 ? pagePtW : 595.0;
        double ph = pagePtH > 50.0 ? pagePtH : 842.0;
        if (p_stp_set_page_width) p_stp_set_page_width(v, pw);
        if (p_stp_set_page_height) p_stp_set_page_height(v, ph);
        if (p_stp_set_left) p_stp_set_left(v, 10.0);
        if (p_stp_set_top) p_stp_set_top(v, 10.0);
        if (p_stp_set_width) p_stp_set_width(v, pw - 20.0);
        if (p_stp_set_height) p_stp_set_height(v, ph - 20.0);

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
        LOGI("Gutenprint job: start=%d print=%d end=%d bytes=%ld", st1, st2, st3, fo.total_bytes);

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
