#include <jni.h>
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "PrintAppJNI", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "PrintAppJNI", __VA_ARGS__)

typedef enum {
    STP_IMAGE_STATUS_OK = 0,
    STP_IMAGE_STATUS_ABORT = 1
} stp_image_status_t;

/* Exact Gutenprint 5.2.x stp_image_t layout: get_row MUST be slot 4 */
typedef struct stp_image {
    void (*init)(struct stp_image *image);
    void (*reset)(struct stp_image *image);
    int (*width)(struct stp_image *image);
    int (*height)(struct stp_image *image);
    stp_image_status_t (*get_row)(struct stp_image *image, unsigned char *data, size_t byte_limit, int row);
    const char *(*get_appname)(struct stp_image *image);
    void (*conclude)(struct stp_image *image);
    void *rep;
} stp_image_t;

typedef void (*stp_outfunc_t)(void *data, const char *buffer, size_t bytes);

typedef void (*fn_stp_init)(void);
typedef int (*fn_stp_get_printer_count)(void);
typedef const void *(*fn_stp_get_printer_by_driver)(const char *driver);
typedef void *(*fn_stp_vars_create)(void);
typedef void (*fn_stp_vars_destroy)(void *v);
typedef const void *(*fn_stp_default_settings)(void);
typedef void (*fn_stp_vars_copy)(void *vd, const void *vs);
typedef void (*fn_stp_set_printer_defaults)(void *v, const void *printer);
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
static char g_last_info[512] = "";

static fn_stp_init p_stp_init = NULL;
static fn_stp_get_printer_count p_stp_get_printer_count = NULL;
static fn_stp_get_printer_by_driver p_stp_get_printer_by_driver = NULL;
static fn_stp_vars_create p_stp_vars_create = NULL;
static fn_stp_vars_destroy p_stp_vars_destroy = NULL;
static fn_stp_default_settings p_stp_default_settings = NULL;
static fn_stp_vars_copy p_stp_vars_copy = NULL;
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
    if (!g_lib && so_path && so_path[0]) g_lib = dlopen(so_path, RTLD_NOW);
    if (!g_lib) g_lib = dlopen("libgutenprint.so", RTLD_NOW);
    if (!g_lib) {
        snprintf(g_last_info, sizeof(g_last_info), "dlopen failed: %s", dlerror());
        return 0;
    }

    p_stp_init = (fn_stp_init)dlsym(g_lib, "stp_init");
    p_stp_get_printer_count = (fn_stp_get_printer_count)dlsym(g_lib, "stp_printer_model_count");
    if (!p_stp_get_printer_count) p_stp_get_printer_count = (fn_stp_get_printer_count)dlsym(g_lib, "stp_get_printer_count");
    p_stp_get_printer_by_driver = (fn_stp_get_printer_by_driver)dlsym(g_lib, "stp_get_printer_by_driver");
    p_stp_vars_create = (fn_stp_vars_create)dlsym(g_lib, "stp_vars_create");
    p_stp_vars_destroy = (fn_stp_vars_destroy)dlsym(g_lib, "stp_vars_destroy");
    p_stp_default_settings = (fn_stp_default_settings)dlsym(g_lib, "stp_default_settings");
    p_stp_vars_copy = (fn_stp_vars_copy)dlsym(g_lib, "stp_vars_copy");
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
        snprintf(g_last_info, sizeof(g_last_info), "Missing stp_* symbols");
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
    int rows_read;
} rgb_rep_t;

static void img_noop(stp_image_t *img) { (void)img; }
static int img_width(stp_image_t *img) { return ((rgb_rep_t *)img->rep)->width; }
static int img_height(stp_image_t *img) { return ((rgb_rep_t *)img->rep)->height; }
static const char *img_appname(stp_image_t *img) { (void)img; return "PrintApp"; }
static stp_image_status_t img_get_row(stp_image_t *img, unsigned char *data, size_t byte_limit, int row) {
    rgb_rep_t *r = (rgb_rep_t *)img->rep;
    if (row < 0 || row >= r->height) return STP_IMAGE_STATUS_ABORT;
    size_t row_bytes = (size_t)r->width * 3;
    size_t to_copy = row_bytes < byte_limit ? row_bytes : byte_limit;
    memcpy(data, r->rgb + (size_t)row * row_bytes, to_copy);
    r->rows_read++;
    return STP_IMAGE_STATUS_OK;
}

typedef struct {
    FILE *fp;
    long total_bytes;
    unsigned char head[16];
    size_t head_len;
} file_out_t;

static void file_outfunc(void *data, const char *buffer, size_t bytes) {
    file_out_t *fo = (file_out_t *)data;
    if (fo && fo->fp && bytes > 0) {
        if (fo->head_len < sizeof(fo->head)) {
            size_t need = sizeof(fo->head) - fo->head_len;
            size_t copy = bytes < need ? bytes : need;
            memcpy(fo->head + fo->head_len, buffer, copy);
            fo->head_len += copy;
        }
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

static void set_if_unset(void *v, const char *key, const char *val) {
    if (!p_stp_set_string_parameter || !val || !val[0]) return;
    const char *cur = p_stp_get_string_parameter ? p_stp_get_string_parameter(v, key) : NULL;
    if (!cur || !cur[0]) p_stp_set_string_parameter(v, key, val);
}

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
        if (had_prev) p_stp_set_string_parameter(v, key, prev);
        else if (p_stp_clear_string_parameter) p_stp_clear_string_parameter(v, key);
    }
}

/* Mode 1: strip leading/trailing <?xml ... </cmd> blocks to send pure Canon BJL */
static long strip_xml_to_bjl(const char *path) {
    FILE *in = fopen(path, "rb");
    if (!in) return -1L;
    fseek(in, 0, SEEK_END);
    long sz = ftell(in);
    fseek(in, 0, SEEK_SET);
    if (sz <= 0 || sz > 32L * 1024L * 1024L) { fclose(in); return -1L; }
    unsigned char *buf = (unsigned char *)malloc((size_t)sz);
    if (!buf) { fclose(in); return -1L; }
    size_t got = fread(buf, 1, (size_t)sz, in);
    fclose(in);

    /* Find first 0x1B (ESC) */
    size_t start = 0;
    while (start < got && buf[start] != 0x1B) start++;
    /* Strip trailing <?xml ... </cmd> if present */
    size_t end = got;
    if (end > start + 10) {
        for (size_t i = end - 5; i > start; i--) {
            if (memcmp(buf + i, "<?xml", 5) == 0) {
                end = i;
                break;
            }
        }
    }
    if (end <= start + 64) {
        free(buf);
        return (long)got;
    }
    FILE *out = fopen(path, "wb");
    if (!out) { free(buf); return -1L; }
    size_t written = fwrite(buf + start, 1, end - start, out);
    fclose(out);
    free(buf);
    return (long)written;
}

JNIEXPORT jstring JNICALL
Java_com_pockethub_print_GutenBridge_nativeProbe(JNIEnv *env, jclass clazz, jstring soPath, jstring dataPath) {
    (void)clazz;
    const char *path = soPath ? (*env)->GetStringUTFChars(env, soPath, NULL) : NULL;
    const char *dpath = dataPath ? (*env)->GetStringUTFChars(env, dataPath, NULL) : NULL;
    int ok = ensure_loaded(path, dpath);
    if (path) (*env)->ReleaseStringUTFChars(env, soPath, path);
    if (dpath) (*env)->ReleaseStringUTFChars(env, dataPath, dpath);
    if (!ok) return (*env)->NewStringUTF(env, "ERR: libgutenprint.so 加载失败");
    int count = p_stp_get_printer_count ? p_stp_get_printer_count() : -1;
    const void *ip2700 = p_stp_get_printer_by_driver ? p_stp_get_printer_by_driver("bjc-PIXUS-iP2700") : NULL;
    const void *ip2600 = p_stp_get_printer_by_driver ? p_stp_get_printer_by_driver("bjc-PIXMA-iP2600") : NULL;
    char buf[256];
    snprintf(buf, sizeof(buf), "OK|printers=%d|iP2700=%s|iP2600=%s",
             count, ip2700 ? "Y" : "N", ip2600 ? "Y" : "N");
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jstring JNICALL
Java_com_pockethub_print_GutenBridge_nativeGetLastInfo(JNIEnv *env, jclass clazz) {
    (void)clazz;
    return (*env)->NewStringUTF(env, g_last_info);
}

/*
 * mode:
 *   0 = iP2700 标准 Color + 原生 IVEC (最接近官方默认)
 *   1 = iP2700 纯 BJL (剥离 XML 头尾，直发 ESC [K)
 *   2 = 兼容模式 (优先 bjc-PIXMA-iP2600 / 300dpi 稳健 BJL)
 */
JNIEXPORT jlong JNICALL
Java_com_pockethub_print_GutenBridge_nativeRenderPage(
    JNIEnv *env,
    jclass clazz,
    jstring soPath,
    jstring dataPath,
    jbyteArray rgbData,
    jint width,
    jint height,
    jint mode,
    jstring outFilePath
) {
    (void)clazz;
    g_last_info[0] = '\0';
    const char *so_p = soPath ? (*env)->GetStringUTFChars(env, soPath, NULL) : NULL;
    const char *data_p = dataPath ? (*env)->GetStringUTFChars(env, dataPath, NULL) : NULL;
    int ok = ensure_loaded(so_p, data_p);
    if (so_p) (*env)->ReleaseStringUTFChars(env, soPath, so_p);
    if (data_p) (*env)->ReleaseStringUTFChars(env, dataPath, data_p);
    if (!ok) return -1L;

    const char *out_p = (*env)->GetStringUTFChars(env, outFilePath, NULL);
    jbyte *rgb = (*env)->GetByteArrayElements(env, rgbData, NULL);

    long result = -2L;
    long raw_bytes = 0L;
    int verified = 0, st1 = 0, st2 = 0, st3 = 0, rows_read_out = 0;
    char hdr_hex[24] = "";
    const char *used_drv = "bjc-PIXUS-iP2700";

    FILE *fp = fopen(out_p, "wb");
    if (fp && rgb) {
        const void *printer = NULL;
        if (mode == 2 && p_stp_get_printer_by_driver) {
            printer = p_stp_get_printer_by_driver("bjc-PIXMA-iP2600");
            if (printer) used_drv = "bjc-PIXMA-iP2600";
        }
        if (!printer && p_stp_get_printer_by_driver) {
            printer = p_stp_get_printer_by_driver("bjc-PIXUS-iP2700");
            used_drv = "bjc-PIXUS-iP2700";
        }

        void *v = p_stp_vars_create();
        if (p_stp_default_settings && p_stp_vars_copy) {
            const void *defs = p_stp_default_settings();
            if (defs) p_stp_vars_copy(v, defs);
        }
        if (printer && p_stp_set_printer_defaults) {
            p_stp_set_printer_defaults(v, printer);
        } else if (p_stp_set_driver) {
            p_stp_set_driver(v, used_drv);
        }

        err_out_t eo;
        memset(&eo, 0, sizeof(eo));
        if (p_stp_set_errfunc) p_stp_set_errfunc(v, err_outfunc);
        if (p_stp_set_errdata) p_stp_set_errdata(v, &eo);

        if (p_stp_set_string_parameter) {
            p_stp_set_string_parameter(v, "ChannelBitDepth", "8");
            p_stp_set_string_parameter(v, "InputImageType", "RGB");
            p_stp_set_string_parameter(v, "PageSize", "A4");
        }

        /* 使用驱动最稳的 Color + CMYK + Plain 默认路径（黑白内容同样打黑墨） */
        set_if_unset(v, "MediaType", "Plain");
        set_if_unset(v, "InputSlot", "Auto");
        set_if_unset(v, "Resolution", mode == 2 ? "300x300dpi" : "600x600dpi");
        set_if_unset(v, "InkType", "CMYK");
        set_if_unset(v, "ColorCorrection", "Default");
        set_if_unset(v, "DitherAlgorithm", "Adaptive");
        set_if_unset(v, "PrintingMode", "Color");

        int pw = 595, ph = 842;
        if (p_stp_get_media_size) {
            int mw = 0, mh = 0;
            p_stp_get_media_size(v, &mw, &mh);
            if (mw > 50 && mh > 50) { pw = mw; ph = mh; }
        }
        int left = 10, right = pw - 10, bottom = ph - 10, top = 10;
        if (p_stp_get_imageable_area) {
            int il = 0, ir = 0, ib = 0, it = 0;
            p_stp_get_imageable_area(v, &il, &ir, &ib, &it);
            if (ir > il && ib > it) { left = il; right = ir; bottom = ib; top = it; }
        }
        if (p_stp_set_page_width) p_stp_set_page_width(v, pw);
        if (p_stp_set_page_height) p_stp_set_page_height(v, ph);
        if (p_stp_set_left) p_stp_set_left(v, left);
        if (p_stp_set_top) p_stp_set_top(v, top);
        if (p_stp_set_width) p_stp_set_width(v, right - left);
        if (p_stp_set_height) p_stp_set_height(v, bottom - top);

        int base_ok = p_stp_verify ? p_stp_verify(v) : 1;
        if (!base_ok && p_stp_set_string_parameter) {
            eo.len = 0; eo.buf[0] = '\0';
            p_stp_set_string_parameter(v, "InputSlot", "Switch");
            p_stp_set_string_parameter(v, "Resolution", "600x600dpi_draft");
            p_stp_set_string_parameter(v, "InkType", "CMYK");
            base_ok = p_stp_verify ? p_stp_verify(v) : 1;
        }
        if (base_ok) {
            try_override_param(v, "JobMode", "Job");
            try_override_param(v, "PrintingMode", "Color");
            if (mode == 2) try_override_param(v, "Resolution", "300x300dpi");
        }

        eo.len = 0; eo.buf[0] = '\0';
        verified = p_stp_verify ? p_stp_verify(v) : 1;

        file_out_t fo;
        memset(&fo, 0, sizeof(fo));
        fo.fp = fp;
        p_stp_set_outfunc(v, file_outfunc);
        p_stp_set_outdata(v, &fo);

        rgb_rep_t rep = { (const unsigned char *)rgb, width, height, 0 };
        stp_image_t img;
        memset(&img, 0, sizeof(img));
        img.init = img_noop;
        img.reset = img_noop;
        img.width = img_width;
        img.height = img_height;
        img.get_row = img_get_row;
        img.get_appname = img_appname;
        img.conclude = img_noop;
        img.rep = &rep;

        st1 = p_stp_start_job ? p_stp_start_job(v, &img) : 1;
        st2 = p_stp_print(v, &img);
        st3 = p_stp_end_job ? p_stp_end_job(v, &img) : 1;
        LOGI("PrintApp job: drv=%s v=%d s=%d p=%d e=%d rows=%d raw=%ld", used_drv, verified, st1, st2, st3, rep.rows_read, fo.total_bytes);
        raw_bytes = fo.total_bytes;
        rows_read_out = rep.rows_read;

        for (size_t i = 0; i < fo.head_len && i < 6; i++) {
            snprintf(hdr_hex + i * 2, sizeof(hdr_hex) - i * 2, "%02X", fo.head[i]);
        }

        if (st2 == 0 || rep.rows_read <= 0 || raw_bytes < 1024L) {
            snprintf(g_last_info, sizeof(g_last_info),
                     "FAIL drv=%s v=%d p=%d rows=%d raw=%ld %s",
                     used_drv, verified, st2, rep.rows_read, raw_bytes, eo.buf);
            result = -3L;
        } else {
            result = raw_bytes;
        }
        if (p_stp_vars_destroy) p_stp_vars_destroy(v);
    }

    if (fp) fclose(fp);

    if (result > 0L) {
        if (mode == 1) {
            long stripped = strip_xml_to_bjl(out_p);
            if (stripped > 0L) result = stripped;
            snprintf(g_last_info, sizeof(g_last_info),
                     "drv=%s m=BJL rows=%d out=%ldKB hdr=%s",
                     used_drv, rows_read_out, result / 1024L, hdr_hex);
        } else {
            snprintf(g_last_info, sizeof(g_last_info),
                     "drv=%s m=%d rows=%d out=%ldKB hdr=%s",
                     used_drv, mode, rows_read_out, result / 1024L, hdr_hex);
        }
    }

    if (rgb) (*env)->ReleaseByteArrayElements(env, rgbData, rgb, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, outFilePath, out_p);
    return result;
}
