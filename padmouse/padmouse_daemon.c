#define _GNU_SOURCE
#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <unistd.h>

#define TCP_PORT 8109
#define UDP_PORT 18929
#define AUTH_TOKEN "POCKETHUB_PAD_SECRET_2026"
#define FLAG_PATH "/data/adb/modules/pockethub_padmouse/enabled"

static volatile int g_running = 1;
static int g_uinput_fd = -1;
static pthread_mutex_t g_uinput_lock = PTHREAD_MUTEX_INITIALIZER;

static void handle_sig(int sig) {
    (void)sig;
    g_running = 0;
}

static int is_switch_enabled(void) {
    FILE *f = fopen(FLAG_PATH, "r");
    if (!f) return 1; // default ON if flag file not created
    int c = fgetc(f);
    fclose(f);
    return (c != '0');
}

static int uinput_init(void) {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) fd = open("/dev/input/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) {
        perror("open uinput");
        return -1;
    }

    ioctl(fd, UI_SET_EVBIT, EV_KEY);
    ioctl(fd, UI_SET_KEYBIT, BTN_LEFT);
    ioctl(fd, UI_SET_KEYBIT, BTN_RIGHT);
    ioctl(fd, UI_SET_KEYBIT, BTN_MIDDLE);

    ioctl(fd, UI_SET_EVBIT, EV_REL);
    ioctl(fd, UI_SET_RELBIT, REL_X);
    ioctl(fd, UI_SET_RELBIT, REL_Y);
    ioctl(fd, UI_SET_RELBIT, REL_WHEEL);

    ioctl(fd, UI_SET_EVBIT, EV_SYN);

    struct uinput_user_dev uidev;
    memset(&uidev, 0, sizeof(uidev));
    snprintf(uidev.name, UINPUT_MAX_NAME_SIZE, "PocketHub Virtual Mouse");
    uidev.id.bustype = BUS_USB;
    uidev.id.vendor  = 0x18D1;
    uidev.id.product = 0x4EE8;
    uidev.id.version = 1;

    if (write(fd, &uidev, sizeof(uidev)) < 0) {
        perror("write uidev");
        close(fd);
        return -1;
    }
    if (ioctl(fd, UI_DEV_CREATE) < 0) {
        perror("UI_DEV_CREATE");
        close(fd);
        return -1;
    }
    return fd;
}

static void uinput_close(void) {
    if (g_uinput_fd >= 0) {
        ioctl(g_uinput_fd, UI_DEV_DESTROY);
        close(g_uinput_fd);
        g_uinput_fd = -1;
    }
}

static void emit_event(uint16_t type, uint16_t code, int32_t value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    ssize_t r = write(g_uinput_fd, &ev, sizeof(ev));
    (void)r;
}

static void emit_syn(void) {
    emit_event(EV_SYN, SYN_REPORT, 0);
}

static void mouse_move(int dx, int dy) {
    if (g_uinput_fd < 0 || !is_switch_enabled()) return;
    pthread_mutex_lock(&g_uinput_lock);
    if (dx != 0) emit_event(EV_REL, REL_X, dx);
    if (dy != 0) emit_event(EV_REL, REL_Y, dy);
    emit_syn();
    pthread_mutex_unlock(&g_uinput_lock);
}

static void mouse_wheel(int delta) {
    if (g_uinput_fd < 0 || delta == 0 || !is_switch_enabled()) return;
    pthread_mutex_lock(&g_uinput_lock);
    emit_event(EV_REL, REL_WHEEL, delta);
    emit_syn();
    pthread_mutex_unlock(&g_uinput_lock);
}

static void mouse_btn(uint16_t btn, int pressed) {
    if (g_uinput_fd < 0 || !is_switch_enabled()) return;
    pthread_mutex_lock(&g_uinput_lock);
    emit_event(EV_KEY, btn, pressed ? 1 : 0);
    emit_syn();
    pthread_mutex_unlock(&g_uinput_lock);
}

static void mouse_click(uint16_t btn) {
    mouse_btn(btn, 1);
    usleep(18000);
    mouse_btn(btn, 0);
}

static void *udp_discovery_thread(void *arg) {
    (void)arg;
    int s = socket(AF_INET, SOCK_DGRAM, 0);
    if (s < 0) return NULL;
    int reuse = 1;
    setsockopt(s, SOL_SOCKET, SO_REUSEADDR, &reuse, sizeof(reuse));
    int bcast = 1;
    setsockopt(s, SOL_SOCKET, SO_BROADCAST, &bcast, sizeof(bcast));

    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(UDP_PORT);
    addr.sin_addr.s_addr = INADDR_ANY;

    if (bind(s, (struct sockaddr *)&addr, sizeof(addr)) < 0) {
        close(s);
        return NULL;
    }

    struct timeval tv;
    tv.tv_sec = 2;
    tv.tv_usec = 0;
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));

    char buf[256];
    while (g_running) {
        struct sockaddr_in peer;
        socklen_t plen = sizeof(peer);
        ssize_t n = recvfrom(s, buf, sizeof(buf) - 1, 0, (struct sockaddr *)&peer, &plen);
        if (n > 0) {
            buf[n] = '\0';
            if (is_switch_enabled() && strstr(buf, "POCKETHUB_PAD_DISCOVER") != NULL) {
                char resp[128];
                snprintf(resp, sizeof(resp), "POCKETHUB_PAD_HOST|%d", TCP_PORT);
                sendto(s, resp, strlen(resp), 0, (struct sockaddr *)&peer, plen);
            }
        }
    }
    close(s);
    return NULL;
}

static void *client_thread(void *arg) {
    int cfd = *(int *)arg;
    free(arg);

    int nodelay = 1;
    setsockopt(cfd, IPPROTO_TCP, TCP_NODELAY, &nodelay, sizeof(nodelay));
    struct timeval tv;
    tv.tv_sec = 20;
    tv.tv_usec = 0;
    setsockopt(cfd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));

    FILE *fp = fdopen(cfd, "r+");
    if (!fp) {
        close(cfd);
        return NULL;
    }

    char line[256];
    int authed = 0;
    while (g_running && fgets(line, sizeof(line), fp) != NULL) {
        size_t len = strlen(line);
        while (len > 0 && (line[len - 1] == '\n' || line[len - 1] == '\r')) {
            line[--len] = '\0';
        }
        if (len == 0) continue;

        if (!authed) {
            if (strncmp(line, "AUTH ", 5) == 0 && strcmp(line + 5, AUTH_TOKEN) == 0) {
                authed = 1;
                fprintf(fp, "OK\n");
                fflush(fp);
                // Nudge cursor 1px/-1px so Android immediately shows the pointer
                mouse_move(1, 0);
                mouse_move(-1, 0);
            } else {
                fprintf(fp, "DENIED\n");
                fflush(fp);
                break;
            }
            continue;
        }

        if (line[0] == 'M' && line[1] == ' ') {
            int dx = 0, dy = 0;
            if (sscanf(line + 2, "%d %d", &dx, &dy) == 2) {
                mouse_move(dx, dy);
            }
        } else if (line[0] == 'W' && line[1] == ' ') {
            int w = 0;
            if (sscanf(line + 2, "%d", &w) == 1) {
                mouse_wheel(w);
            }
        } else if (strcmp(line, "C L") == 0) {
            mouse_click(BTN_LEFT);
        } else if (strcmp(line, "C R") == 0) {
            mouse_click(BTN_RIGHT);
        } else if (strcmp(line, "C D") == 0) {
            mouse_click(BTN_LEFT);
            usleep(45000);
            mouse_click(BTN_LEFT);
        } else if (strcmp(line, "B L 1") == 0) {
            mouse_btn(BTN_LEFT, 1);
        } else if (strcmp(line, "B L 0") == 0) {
            mouse_btn(BTN_LEFT, 0);
        } else if (strcmp(line, "PING") == 0) {
            fprintf(fp, "PONG\n");
            fflush(fp);
        }
    }

    // Ensure left button is released if client disconnects mid-drag
    if (authed) {
        mouse_btn(BTN_LEFT, 0);
    }
    fclose(fp);
    return NULL;
}

int main(void) {
    signal(SIGPIPE, SIG_IGN);
    signal(SIGTERM, handle_sig);
    signal(SIGINT, handle_sig);

    g_uinput_fd = uinput_init();
    if (g_uinput_fd < 0) {
        return 1;
    }

    pthread_t udp_tid;
    pthread_create(&udp_tid, NULL, udp_discovery_thread, NULL);
    pthread_detach(udp_tid);

    int sfd = socket(AF_INET, SOCK_STREAM, 0);
    if (sfd < 0) {
        uinput_close();
        return 2;
    }
    int reuse = 1;
    setsockopt(sfd, SOL_SOCKET, SO_REUSEADDR, &reuse, sizeof(reuse));

    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(TCP_PORT);
    addr.sin_addr.s_addr = INADDR_ANY;

    if (bind(sfd, (struct sockaddr *)&addr, sizeof(addr)) < 0) {
        perror("bind");
        close(sfd);
        uinput_close();
        return 3;
    }
    if (listen(sfd, 8) < 0) {
        perror("listen");
        close(sfd);
        uinput_close();
        return 4;
    }

    while (g_running) {
        struct sockaddr_in peer;
        socklen_t plen = sizeof(peer);
        int cfd = accept(sfd, (struct sockaddr *)&peer, &plen);
        if (cfd < 0) {
            if (errno == EINTR) continue;
            usleep(100000);
            continue;
        }
        int *pfd = (int *)malloc(sizeof(int));
        if (!pfd) {
            close(cfd);
            continue;
        }
        *pfd = cfd;
        pthread_t tid;
        if (pthread_create(&tid, NULL, client_thread, pfd) == 0) {
            pthread_detach(tid);
        } else {
            free(pfd);
            close(cfd);
        }
    }

    close(sfd);
    uinput_close();
    return 0;
}
