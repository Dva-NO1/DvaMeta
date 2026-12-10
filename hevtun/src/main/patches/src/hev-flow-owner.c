// Copyright 2026, Asterisk4Magisk contributors
// SPDX-License-Identifier: GPL-3.0

#include "hev-flow-metadata.h"
#include "hev-logger.h"
#include <hev-task-io-poll.h>
#include <lwip/udp.h>
#include <arpa/inet.h>
#include <errno.h>
#include <ifaddrs.h>
#include <linux/inet_diag.h>
#include <linux/netlink.h>
#include <linux/rtnetlink.h>
#include <linux/sock_diag.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

#define FLOW_OWNER_DESTROY_RCVBUF (1024 * 1024)
#define FLOW_OWNER_QUERY_TIMEOUT_MS 200
#define FLOW_OWNER_LOCAL_TTL_MS 1000
#define FLOW_OWNER_LOCAL_MISS_TTL_MS 100
#define FLOW_OWNER_LOCAL_CACHE_CAP 64

static int destroy_fd = -1;
static int query_fd = -1;
static HevSocks5SessionUDP *owners[256];

/* Single tunnel I/O thread: 32 KiB holds hundreds of diag messages per read. */
static uint32_t diag_buffer[8192];

static uint8_t local_v4_cache[FLOW_OWNER_LOCAL_CACHE_CAP][4];
static size_t local_v4_count = 0;
static uint8_t local_v6_cache[FLOW_OWNER_LOCAL_CACHE_CAP][16];
static size_t local_v6_count = 0;
static int local_cache_overflow = 0;
static uint64_t local_cache_ms = 0;

static uint64_t monotonic_ms(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) return 0;
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)(ts.tv_nsec / 1000000L);
}

static int open_query_fd(void) {
    int fd = socket(AF_NETLINK, SOCK_DGRAM | SOCK_CLOEXEC, NETLINK_SOCK_DIAG);
    if (fd < 0) return -1;
    struct timeval tv = {
        .tv_sec = FLOW_OWNER_QUERY_TIMEOUT_MS / 1000,
        .tv_usec = (FLOW_OWNER_QUERY_TIMEOUT_MS % 1000) * 1000,
    };
    (void)setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    return fd;
}

static int ensure_query_fd(void) {
    if (query_fd < 0) query_fd = open_query_fd();
    return query_fd;
}

static void reset_query_fd(void) {
    if (query_fd >= 0) {
        close(query_fd);
        query_fd = -1;
    }
}

void hev_flow_owner_open(void) {
    int fd = socket(AF_NETLINK, SOCK_DGRAM | SOCK_NONBLOCK | SOCK_CLOEXEC, NETLINK_SOCK_DIAG);
    struct sockaddr_nl addr = {.nl_family = AF_NETLINK, .nl_groups =
        (1U << (SKNLGRP_INET_UDP_DESTROY - 1)) | (1U << (SKNLGRP_INET6_UDP_DESTROY - 1))};
    if (fd >= 0 && bind(fd, (void *)&addr, sizeof(addr)) == 0) {
        /* Bursts of closes (DNS resolver storms / QUIC probes) queue faster than one wakeup drains. */
        int rcvbuf = FLOW_OWNER_DESTROY_RCVBUF;
        if (setsockopt(fd, SOL_SOCKET, SO_RCVBUFFORCE, &rcvbuf, sizeof(rcvbuf)) != 0) {
            (void)setsockopt(fd, SOL_SOCKET, SO_RCVBUF, &rcvbuf, sizeof(rcvbuf));
        }
        destroy_fd = fd;
        query_fd = open_query_fd();
    } else {
        if (fd >= 0) close(fd);
        LOG_W("UDP socket lifetime notifications unavailable");
    }
}

void hev_flow_owner_close(void) {
    if (destroy_fd >= 0) close(destroy_fd);
    destroy_fd = -1;
    reset_query_fd();
    local_v4_count = 0;
    local_v6_count = 0;
    local_cache_overflow = 0;
    local_cache_ms = 0;
}

struct candidate {
    uint32_t uid;
    uint64_t cookie;
    int ambiguous;
};

static void consider(struct candidate *best, const struct inet_diag_msg *msg, const uint8_t *src, int width) {
    static const uint8_t zero[16];
    static const uint8_t mapped_any[16] = {[10] = 255, [11] = 255};
    if (memcmp(msg->id.idiag_src, src, width) && memcmp(msg->id.idiag_src, zero, width) &&
        !(width == 16 && !memcmp(src, mapped_any, 12) && !memcmp(msg->id.idiag_src, mapped_any, 16))) return;
    /* A connected UDP socket can still sendto a different destination. */
    uint64_t cookie = ((uint64_t)msg->id.idiag_cookie[1] << 32) | msg->id.idiag_cookie[0];
    if (!best->cookie) {
        best->uid = msg->idiag_uid;
        best->cookie = cookie;
    } else if (cookie != best->cookie) {
        best->ambiguous = 1;
    }
}

/* UDP inet_diag exact requests miss unconnected sockets. Filter the dump in the kernel. */
static int query(int fd, int family, uint16_t local_port, const uint8_t *src, struct candidate *best) {
    struct {
        struct nlmsghdr header;
        struct inet_diag_req_v2 request;
        struct rtattr bytecode;
        struct inet_diag_bc_op ops[2];
    } q = {
        .header = {.nlmsg_len = sizeof(q), .nlmsg_type = SOCK_DIAG_BY_FAMILY, .nlmsg_flags = NLM_F_REQUEST | NLM_F_DUMP},
        .request = {.sdiag_family = family, .sdiag_protocol = IPPROTO_UDP, .idiag_states = ~0U},
        .bytecode = {.rta_type = INET_DIAG_REQ_BYTECODE, .rta_len = RTA_LENGTH(sizeof(q.ops))},
        .ops = {{.code = INET_DIAG_BC_S_EQ, .yes = sizeof(q.ops), .no = sizeof(q.ops) + 4}, {.no = local_port}},
    };
    struct sockaddr_nl kernel = {.nl_family = AF_NETLINK};
    ssize_t sent;
    do {
        sent = sendto(fd, &q, sizeof(q), 0, (void *)&kernel, sizeof(kernel));
    } while (sent < 0 && errno == EINTR);
    if (sent != (ssize_t)sizeof(q)) return -1;
    for (;;) {
        ssize_t n = recv(fd, diag_buffer, sizeof(diag_buffer), MSG_TRUNC);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0 || (size_t)n > sizeof(diag_buffer)) return -1;
        for (struct nlmsghdr *h = (void *)diag_buffer; NLMSG_OK(h, (size_t)n); h = NLMSG_NEXT(h, n)) {
            if (h->nlmsg_flags & NLM_F_DUMP_INTR) return -1;
            if (h->nlmsg_type == NLMSG_DONE) return 0;
            if (h->nlmsg_type == NLMSG_ERROR) return -1;
            if (h->nlmsg_type == SOCK_DIAG_BY_FAMILY && h->nlmsg_len >= NLMSG_LENGTH(sizeof(struct inet_diag_msg)))
                consider(best, NLMSG_DATA(h), src, family == AF_INET ? 4 : 16);
        }
    }
}

/* Returns 1 if cookie is still open on local_port, 0 if absent, -1 on error. */
static int query_cookie_alive(int fd, int family, uint16_t local_port, uint64_t target_cookie) {
    struct {
        struct nlmsghdr header;
        struct inet_diag_req_v2 request;
        struct rtattr bytecode;
        struct inet_diag_bc_op ops[2];
    } q = {
        .header = {.nlmsg_len = sizeof(q), .nlmsg_type = SOCK_DIAG_BY_FAMILY, .nlmsg_flags = NLM_F_REQUEST | NLM_F_DUMP},
        .request = {.sdiag_family = family, .sdiag_protocol = IPPROTO_UDP, .idiag_states = ~0U},
        .bytecode = {.rta_type = INET_DIAG_REQ_BYTECODE, .rta_len = RTA_LENGTH(sizeof(q.ops))},
        .ops = {{.code = INET_DIAG_BC_S_EQ, .yes = sizeof(q.ops), .no = sizeof(q.ops) + 4}, {.no = local_port}},
    };
    struct sockaddr_nl kernel = {.nl_family = AF_NETLINK};
    ssize_t sent;
    do {
        sent = sendto(fd, &q, sizeof(q), 0, (void *)&kernel, sizeof(kernel));
    } while (sent < 0 && errno == EINTR);
    if (sent != (ssize_t)sizeof(q)) return -1;
    int found = 0;
    for (;;) {
        ssize_t n = recv(fd, diag_buffer, sizeof(diag_buffer), MSG_TRUNC);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0 || (size_t)n > sizeof(diag_buffer)) return -1;
        for (struct nlmsghdr *h = (void *)diag_buffer; NLMSG_OK(h, (size_t)n); h = NLMSG_NEXT(h, n)) {
            if (h->nlmsg_flags & NLM_F_DUMP_INTR) return -1;
            if (h->nlmsg_type == NLMSG_DONE) return found;
            if (h->nlmsg_type == NLMSG_ERROR) return -1;
            if (h->nlmsg_type == SOCK_DIAG_BY_FAMILY && h->nlmsg_len >= NLMSG_LENGTH(sizeof(struct inet_diag_msg))) {
                const struct inet_diag_msg *msg = NLMSG_DATA(h);
                uint64_t cookie = ((uint64_t)msg->id.idiag_cookie[1] << 32) | msg->id.idiag_cookie[0];
                if (cookie == target_cookie) found = 1;
            }
        }
    }
}

static int refresh_local_cache(uint64_t now) {
    struct ifaddrs *interfaces;
    if (getifaddrs(&interfaces) != 0) return -1;
    local_v4_count = 0;
    local_v6_count = 0;
    local_cache_overflow = 0;
    for (struct ifaddrs *it = interfaces; it; it = it->ifa_next) {
        const struct sockaddr *a = it->ifa_addr;
        if (!a) continue;
        if (a->sa_family == AF_INET) {
            if (local_v4_count < FLOW_OWNER_LOCAL_CACHE_CAP) {
                memcpy(local_v4_cache[local_v4_count++], &((const struct sockaddr_in *)a)->sin_addr, 4);
            } else {
                local_cache_overflow = 1;
            }
        } else if (a->sa_family == AF_INET6) {
            if (local_v6_count < FLOW_OWNER_LOCAL_CACHE_CAP) {
                memcpy(local_v6_cache[local_v6_count++], &((const struct sockaddr_in6 *)a)->sin6_addr, 16);
            } else {
                local_cache_overflow = 1;
            }
        }
    }
    freeifaddrs(interfaces);
    local_cache_ms = now ? now : 1;
    return 0;
}

static int local_cache_contains(int family, const uint8_t *src) {
    if (family == AF_INET) {
        for (size_t i = 0; i < local_v4_count; ++i) {
            if (!memcmp(local_v4_cache[i], src, 4)) return 1;
        }
    } else {
        for (size_t i = 0; i < local_v6_count; ++i) {
            if (!memcmp(local_v6_cache[i], src, 16)) return 1;
        }
    }
    return 0;
}

static int local_address(int family, const uint8_t *src) {
    uint64_t now = monotonic_ms();
    if (!local_cache_ms || now < local_cache_ms || (now - local_cache_ms) >= FLOW_OWNER_LOCAL_TTL_MS) {
        if (refresh_local_cache(now) != 0) return 0;
    }
    if (local_cache_contains(family, src)) return 1;
    if (!local_cache_overflow && now >= local_cache_ms && (now - local_cache_ms) < FLOW_OWNER_LOCAL_MISS_TTL_MS) {
        return 0;
    }
    if (local_cache_overflow) {
        struct ifaddrs *interfaces;
        if (getifaddrs(&interfaces) != 0) return 0;
        int found = 0;
        for (struct ifaddrs *it = interfaces; it && !found; it = it->ifa_next) {
            const struct sockaddr *a = it->ifa_addr;
            if (!a || a->sa_family != family) continue;
            if (family == AF_INET) found = !memcmp(src, &((const struct sockaddr_in *)a)->sin_addr, 4);
            else found = !memcmp(src, &((const struct sockaddr_in6 *)a)->sin6_addr, 16);
        }
        freeifaddrs(interfaces);
        return found;
    }
    if (refresh_local_cache(now) != 0) return 0;
    return local_cache_contains(family, src);
}

void hev_flow_owner_attach(HevSocks5SessionUDP *session) {
    if (destroy_fd < 0) return;
    const ip_addr_t *local = &session->pcb->remote_ip;
    int family = IP_IS_V6(local) ? AF_INET6 : AF_INET;
    const uint8_t *src = IP_IS_V6(local) ? (void *)ip_2_ip6(local)->addr : (void *)&ip_2_ip4(local)->addr;

    /* A wildcard local socket must never attribute a forwarded hotspot client. */
    if (!local_address(family, src)) return;

    int fd = ensure_query_fd();
    if (fd < 0) return;
    struct candidate best = {0};
    int result = query(fd, family, session->pcb->remote_port, src, &best);
    if (!result && family == AF_INET) {
        uint8_t src6[16] = {[10] = 255, [11] = 255};
        memcpy(src6 + 12, src, 4);
        result = query(fd, AF_INET6, session->pcb->remote_port, src6, &best);
    }
    if (result) {
        reset_query_fd();
        return;
    }
    if (!best.cookie || best.ambiguous) return;
    unsigned bucket = session->pcb->remote_port % 256;
    session->flow_uid = best.uid;
    session->flow_cookie = best.cookie;
    session->flow_next = owners[bucket];
    owners[bucket] = session;
}

void hev_flow_owner_detach(HevSocks5SessionUDP *session) {
    if (!session->flow_cookie || session->flow_cookie == UINT64_MAX) return;
    HevSocks5SessionUDP **p = &owners[session->pcb->remote_port % 256];
    while (*p && *p != session) p = &(*p)->flow_next;
    if (*p) *p = session->flow_next;
    session->flow_cookie = 0;
}

static void retire(HevSocks5SessionUDP *session) {
    hev_flow_owner_detach(session);
    /* Stop matching new ingress immediately; its task releases the PCB on exit. */
    session->flow_cookie = UINT64_MAX;
    session->pcb->remote_port = 0;
    hev_socks5_session_terminate(HEV_SOCKS5_SESSION(session));
}

static void retire_all(void) {
    for (unsigned i = 0; i < 256; ++i)
        while (owners[i]) retire(owners[i]);
}

static int session_cookie_alive(HevSocks5SessionUDP *session) {
    int fd = ensure_query_fd();
    if (fd < 0) return -1;
    int family = IP_IS_V6(&session->pcb->remote_ip) ? AF_INET6 : AF_INET;
    int alive = query_cookie_alive(fd, family, session->pcb->remote_port, session->flow_cookie);
    if (alive == 0 && family == AF_INET) {
        alive = query_cookie_alive(fd, AF_INET6, session->pcb->remote_port, session->flow_cookie);
    }
    if (alive < 0) reset_query_fd();
    return alive;
}

/* After a netlink overflow, probe active owners and retire only genuinely closed sockets. */
static void reconcile_owners(void) {
    for (unsigned i = 0; i < 256; ++i) {
        for (HevSocks5SessionUDP *s = owners[i], *next; s; s = next) {
            next = s->flow_next;
            if (session_cookie_alive(s) == 0) retire(s);
        }
    }
}

static int drain_destroy_events(void) {
    int lost = 0;
    for (;;) {
        ssize_t n = recv(destroy_fd, diag_buffer, sizeof(diag_buffer), MSG_DONTWAIT | MSG_TRUNC);
        if (n < 0 && errno == EINTR) continue;
        if (n < 0 && errno == EAGAIN) break;
        if (n > (ssize_t)sizeof(diag_buffer) || (n < 0 && errno == ENOBUFS)) {
            lost = 1;
            continue;
        }
        if (n <= 0) return -1;
        for (struct nlmsghdr *h = (void *)diag_buffer; NLMSG_OK(h, (size_t)n); h = NLMSG_NEXT(h, n)) {
            if (h->nlmsg_type != SOCK_DIAG_BY_FAMILY || h->nlmsg_len < NLMSG_LENGTH(sizeof(struct inet_diag_msg))) continue;
            const struct inet_diag_msg *msg = NLMSG_DATA(h);
            uint64_t cookie = ((uint64_t)msg->id.idiag_cookie[1] << 32) | msg->id.idiag_cookie[0];
            unsigned bucket = ntohs(msg->id.idiag_sport) % 256;
            for (HevSocks5SessionUDP *s = owners[bucket], *next; s; s = next) {
                next = s->flow_next;
                if (s->flow_cookie == cookie) retire(s);
            }
        }
    }
    if (lost) reconcile_owners();
    return 0;
}

void hev_flow_owner_wait(int stop_fd) {
    if (destroy_fd < 0) return;
    HevTaskIOPollFD fds[] = {{stop_fd, POLLIN, 0}, {destroy_fd, POLLIN, 0}};
    while (hev_task_io_poll(fds, 2, -1) >= 0) {
        if (fds[0].revents) break;
        if (drain_destroy_events() < 0) break;
    }
    hev_task_del_fd(hev_task_self(), destroy_fd);
    hev_flow_owner_close();
    retire_all();
}
