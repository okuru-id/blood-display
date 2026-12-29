/* Descriptors in and out of a D-Bus socket, and signals as a descriptor.
 *
 * Why C: passing a descriptor needs struct msghdr and the CMSG_* macros, which
 * exist in headers only.
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/signalfd.h>
#include <sys/socket.h>
#include <unistd.h>

/* Reads what is there without waiting. A descriptor that came along lands in
 * *fd_out, else -1; more than one per read is closed, no call here gets two. */
int64_t ic_recv(int32_t sock, uint8_t *buf, uint64_t len, int32_t *fd_out)
{
    union { struct cmsghdr h; char room[CMSG_SPACE(8 * sizeof(int))]; } ctl;
    struct iovec io = { buf, len };
    struct msghdr m = { .msg_iov = &io, .msg_iovlen = 1, .msg_control = &ctl, .msg_controllen = sizeof ctl };
    *fd_out = -1;
    ssize_t n = recvmsg(sock, &m, MSG_DONTWAIT | MSG_CMSG_CLOEXEC);
    if (n < 0) return -1;
    for (struct cmsghdr *c = CMSG_FIRSTHDR(&m); c; c = CMSG_NXTHDR(&m, c)) {
        if (c->cmsg_level != SOL_SOCKET || c->cmsg_type != SCM_RIGHTS) continue;
        size_t k = (c->cmsg_len - CMSG_LEN(0)) / sizeof(int);
        for (size_t i = 0; i < k; i++) {
            int fd;
            memcpy(&fd, CMSG_DATA(c) + i * sizeof fd, sizeof fd);
            if (*fd_out < 0) *fd_out = fd; else close(fd);
        }
    }
    return n;
}

/* Sends one whole message with a descriptor attached. */
int64_t ic_send_fd(int32_t sock, const uint8_t *buf, uint64_t len, int32_t fd)
{
    union { struct cmsghdr h; char room[CMSG_SPACE(sizeof(int))]; } ctl;
    memset(&ctl, 0, sizeof ctl);
    struct iovec io = { (void *)buf, len };
    struct msghdr m = { .msg_iov = &io, .msg_iovlen = 1, .msg_control = &ctl, .msg_controllen = sizeof ctl };
    struct cmsghdr *c = CMSG_FIRSTHDR(&m);
    c->cmsg_level = SOL_SOCKET;
    c->cmsg_type = SCM_RIGHTS;
    c->cmsg_len = CMSG_LEN(sizeof(int));
    memcpy(CMSG_DATA(c), &fd, sizeof fd);
    return sendmsg(sock, &m, MSG_NOSIGNAL);
}

/* A packet socket pair: *mine for this program (reads and writes never wait),
 * *theirs to hand to BlueZ. */
int32_t ic_pair(int32_t *mine, int32_t *theirs)
{
    int p[2];
    if (socketpair(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC | SOCK_NONBLOCK, 0, p) < 0) return -1;
    *mine = p[0];
    *theirs = p[1];
    return 0;
}

/* Ctrl+C, a closed terminal and `kill` become readable on this descriptor, so
 * the iPad's keys can be let go before the program ends. */
int32_t ic_stop_signals(void)
{
    sigset_t s;
    sigemptyset(&s);
    sigaddset(&s, SIGINT);
    sigaddset(&s, SIGTERM);
    sigaddset(&s, SIGHUP);
    if (sigprocmask(SIG_BLOCK, &s, 0) < 0) return -1;
    /* Started with `&`: reading the terminal fails instead of stopping the program. */
    signal(SIGTTIN, SIG_IGN);
    return signalfd(-1, &s, SFD_CLOEXEC | SFD_NONBLOCK);
}

/* A second process that kills this one when it stops answering while it holds
 * the laptop's input. GNOME takes input back when the program is gone; its own
 * Super+Shift+Esc fails after a key was held long enough to repeat (Mutter 50.1
 * counts every repeat as a press but only one release).
 *
 * Returns the descriptor to report to: 'c' = input is held and all is well,
 * 'r' = input is with the laptop. Silence for `ms` after a 'c' is the end. */
int32_t ic_guard(int32_t ms)
{
    int p[2];
    if (pipe2(p, O_CLOEXEC) < 0) return -1;
    pid_t me = getpid(), child = fork();
    if (child < 0) return -1;
    if (child > 0) {
        close(p[0]);
        fcntl(p[1], F_SETFL, O_NONBLOCK);
        return p[1];
    }
    /* Keep nothing else open: a bus connection held here would outlive the program. */
    dup2(p[0], 0);
    close_range(1, ~0U, 0);
    prctl(PR_SET_NAME, "ipad-guard");
    signal(SIGINT, SIG_IGN);
    signal(SIGHUP, SIG_IGN);
    int holding = 0;
    for (;;) {
        struct pollfd f = { 0, POLLIN, 0 };
        int n = poll(&f, 1, holding ? ms : -1);
        if (n == 0) { kill(me, SIGKILL); _exit(0); }
        if (n < 0) continue;
        char b[256];
        ssize_t got = read(0, b, sizeof b);
        if (got <= 0) _exit(0); /* the program ended */
        holding = b[got - 1] == 'c';
    }
}

/* ei_seat_bind_capabilities is variadic and ends at a null pointer. */
struct ei_seat;
void ei_seat_bind_capabilities(struct ei_seat *seat, ...);
void ic_bind(uint64_t seat)
{
    /* pointer, button, scroll, keyboard */
    ei_seat_bind_capabilities((struct ei_seat *)(uintptr_t)seat, 1, 32, 16, 4, NULL);
}
