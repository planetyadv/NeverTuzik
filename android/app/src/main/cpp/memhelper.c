#define _GNU_SOURCE
#include <arpa/inet.h>
#include <dirent.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#define MAX_RESULTS 300000
#define SCAN_BUDGET (768ull * 1024 * 1024)

static int readn(int fd, void *b, size_t n) {
    size_t o = 0;
    char *p = (char *)b;
    while (o < n) {
        ssize_t r = read(fd, p + o, n - o);
        if (r <= 0) return -1;
        o += (size_t)r;
    }
    return 0;
}

static int writen(int fd, const void *b, size_t n) {
    size_t o = 0;
    const char *p = (const char *)b;
    while (o < n) {
        ssize_t r = write(fd, p + o, n - o);
        if (r <= 0) return -1;
        o += (size_t)r;
    }
    return 0;
}

static int find_pid(const char *pkg) {
    DIR *d = opendir("/proc");
    if (!d) return -1;
    struct dirent *e;
    char path[64];
    char buf[4096];
    while ((e = readdir(d))) {
        int pid = atoi(e->d_name);
        if (pid <= 0) continue;
        snprintf(path, sizeof path, "/proc/%d/cmdline", pid);
        int fd = open(path, O_RDONLY);
        if (fd < 0) continue;
        ssize_t n = read(fd, buf, sizeof buf - 1);
        close(fd);
        if (n <= 0) continue;
        buf[n] = 0;
        if (strstr(buf, pkg)) {
            closedir(d);
            return pid;
        }
    }
    closedir(d);
    return -1;
}

static int match4(const unsigned char *p, int type, uint64_t val) {
    if (type == 1) {
        float f;
        float w;
        uint32_t u = (uint32_t)val;
        memcpy(&f, p, 4);
        memcpy(&w, &u, 4);
        return f == w;
    }
    int32_t v;
    memcpy(&v, p, 4);
    return v == (int32_t)(uint32_t)val;
}

static uint64_t *scan_proc(int memfd, int pid, int type, uint64_t val, uint32_t *out) {
    char path[64];
    snprintf(path, sizeof path, "/proc/%d/maps", pid);
    FILE *f = fopen(path, "r");
    if (!f) {
        *out = 0;
        return NULL;
    }
    uint64_t *res = malloc(sizeof(uint64_t) * MAX_RESULTS);
    uint32_t n = 0;
    uint64_t budget = SCAN_BUDGET;
    unsigned char *buf = malloc(1 << 20);
    char line[512];

    while (fgets(line, sizeof line, f) && n < MAX_RESULTS && budget > 0) {
        uint64_t a, b;
        char perms[8];
        if (sscanf(line, "%lx-%lx %7s", &a, &b, perms) != 3) continue;
        if (perms[0] != 'r' || perms[1] != 'w') continue;
        uint64_t sz = b - a;
        if (sz > budget) sz = budget;
        uint64_t off = 0;
        while (off < sz && n < MAX_RESULTS) {
            size_t chunk = (sz - off > (1u << 20)) ? (1u << 20) : (size_t)(sz - off);
            ssize_t r = pread(memfd, buf, chunk, (off_t)(a + off));
            if (r <= 0) {
                off += 4096;
                budget = budget > 4096 ? budget - 4096 : 0;
                continue;
            }
            for (ssize_t i = 0; i + 4 <= r; i += 4) {
                if (match4(buf + i, type, val)) {
                    res[n++] = a + off + (uint64_t)i;
                    if (n >= MAX_RESULTS) break;
                }
            }
            off += (uint64_t)r;
            budget = budget > (uint64_t)r ? budget - (uint64_t)r : 0;
        }
    }
    free(buf);
    fclose(f);
    *out = n;
    return res;
}

static uint64_t *filter_proc(int memfd, int type, uint64_t val, const uint64_t *in,
                             uint32_t count, uint32_t *out) {
    uint64_t *res = malloc(sizeof(uint64_t) * (count ? count : 1));
    uint32_t n = 0;
    unsigned char b[4];
    for (uint32_t i = 0; i < count; i++) {
        if (pread(memfd, b, 4, (off_t)in[i]) == 4 && match4(b, type, val)) {
            res[n++] = in[i];
        }
    }
    *out = n;
    return res;
}

static void serve(int c, int memfd, int pid) {
    for (;;) {
        uint8_t op;
        if (readn(c, &op, 1) < 0) return;

        if (op == 0x01) {
            uint64_t addr;
            uint32_t len;
            if (readn(c, &addr, 8) < 0 || readn(c, &len, 4) < 0) return;
            unsigned char *b = malloc(len ? len : 1);
            ssize_t r = pread(memfd, b, len, (off_t)addr);
            if (r < 0) r = 0;
            uint8_t h = 0x81;
            uint32_t rl = (uint32_t)r;
            writen(c, &h, 1);
            writen(c, &rl, 4);
            writen(c, b, rl);
            free(b);
        } else if (op == 0x02) {
            uint64_t addr;
            uint32_t len;
            if (readn(c, &addr, 8) < 0 || readn(c, &len, 4) < 0) return;
            unsigned char *b = malloc(len ? len : 1);
            if (readn(c, b, len) < 0) {
                free(b);
                return;
            }
            ssize_t r = pwrite(memfd, b, len, (off_t)addr);
            uint8_t h[2] = {0x82, (r == (ssize_t)len) ? 1 : 0};
            writen(c, h, 2);
            free(b);
        } else if (op == 0x03) {
            uint8_t h = 0x83;
            uint32_t zero = 0;
            writen(c, &h, 1);
            writen(c, &zero, 4);
        } else if (op == 0x04) {
            uint8_t h = 0x84;
            writen(c, &h, 1);
            writen(c, &pid, 4);
        } else if (op == 0x10) {
            uint8_t type;
            uint64_t val;
            if (readn(c, &type, 1) < 0 || readn(c, &val, 8) < 0) return;
            uint32_t n = 0;
            uint64_t *res = scan_proc(memfd, pid, type, val, &n);
            uint8_t h = 0x90;
            writen(c, &h, 1);
            writen(c, &n, 4);
            if (n) writen(c, res, (size_t)n * 8);
            free(res);
        } else if (op == 0x11) {
            uint8_t type;
            uint64_t val;
            uint32_t cnt;
            if (readn(c, &type, 1) < 0 || readn(c, &val, 8) < 0 || readn(c, &cnt, 4) < 0) return;
            uint64_t *in = malloc((size_t)(cnt ? cnt : 1) * 8);
            if (readn(c, in, (size_t)cnt * 8) < 0) {
                free(in);
                return;
            }
            uint32_t n = 0;
            uint64_t *res = filter_proc(memfd, type, val, in, cnt, &n);
            free(in);
            uint8_t h = 0x91;
            writen(c, &h, 1);
            writen(c, &n, 4);
            if (n) writen(c, res, (size_t)n * 8);
            free(res);
        } else if (op == 0x05) {
            return;
        } else {
            return;
        }
    }
}

int main(int argc, char **argv) {
    if (argc < 3) {
        fprintf(stderr, "usage: %s <port> <package>\n", argv[0]);
        return 1;
    }
    int port = atoi(argv[1]);
    const char *pkg = argv[2];

    int pid = find_pid(pkg);
    if (pid < 0) {
        fprintf(stderr, "pid not found for %s\n", pkg);
        return 2;
    }

    char mp[64];
    snprintf(mp, sizeof mp, "/proc/%d/mem", pid);
    int memfd = open(mp, O_RDWR);
    if (memfd < 0) {
        perror("open mem");
        return 3;
    }

    int srv = socket(AF_INET, SOCK_STREAM, 0);
    if (srv < 0) {
        perror("socket");
        return 4;
    }
    int one = 1;
    setsockopt(srv, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one);

    struct sockaddr_in sa;
    memset(&sa, 0, sizeof sa);
    sa.sin_family = AF_INET;
    sa.sin_port = htons((uint16_t)port);
    sa.sin_addr.s_addr = htonl(INADDR_LOOPBACK);

    if (bind(srv, (struct sockaddr *)&sa, sizeof sa) < 0) {
        perror("bind");
        return 5;
    }
    if (listen(srv, 2) < 0) {
        perror("listen");
        return 6;
    }

    for (;;) {
        int c = accept(srv, NULL, NULL);
        if (c < 0) continue;
        serve(c, memfd, pid);
        close(c);
    }
}
