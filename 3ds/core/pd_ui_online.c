// ONLINE tab for the C / SDL2 desktop companion (Windows / Linux / macOS).
// Connects to the HeartGold Reloaded Online Hub API at 150.136.49.161:80 (/api/v1/*)
// and draws LOBBY + Chat, live GTS listings, and the Leaderboard in the OPTION look.
#include <ctype.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "pd_ui_internal.h"

#if defined(_WIN32)
#include <winsock2.h>
#include <ws2tcpip.h>
#define PD_ONLINE_NET 1
typedef SOCKET pd_sock_t;
#define PD_SOCK_INVALID INVALID_SOCKET
#define pd_sock_close closesocket
#elif defined(__linux__) || defined(__APPLE__)
#include <arpa/inet.h>
#include <netdb.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <unistd.h>
#define PD_ONLINE_NET 1
typedef int pd_sock_t;
#define PD_SOCK_INVALID (-1)
#define pd_sock_close close
#else
#define PD_ONLINE_NET 0
#endif

#define HUB_HOST "150.136.49.161"
#define HUB_PORT 80
#define TITLE_ROW 22
#define SUB_ROW 19
#define MAX_ITEMS 12

enum { SUB_LOBBY = 0, SUB_GTS = 1, SUB_BOARD = 2 };

struct online_row {
    char left[64];
    char right[28];
};

static struct {
    int sub;
    int sort; // 0=badges, 1=wins, 2=dex, 3=playtime
    bool fetched;
    bool online;
    int onlineCount;
    int gtsOpen;
    int rowCount;
    struct online_row rows[MAX_ITEMS];
    char statusMsg[64];
    time_t lastFetch;
} g_online = { 0, 0, false, false, 0, 0, 0, { { "", "" } }, "", 0 };

static const char* const SORT_KEYS[4] = { "badges", "wins", "dex", "playtime" };
static const char* const SORT_LABELS[4] = { "BADGES", "WINS", "DEX", "TIME" };
static const char* const QUICK_CHAT[3] = { "LF Battle!", "LF Trade!", "GG!" };

#if PD_ONLINE_NET
static bool http_request(const char* method, const char* path, const char* body, char* out, size_t outCap) {
    out[0] = '\0';
#ifdef _WIN32
    static bool wsaReady = false;
    if (!wsaReady) {
        WSADATA wd;
        if (WSAStartup(MAKEWORD(2, 2), &wd) == 0) wsaReady = true;
    }
#endif
    pd_sock_t fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd == PD_SOCK_INVALID) return false;

#ifdef _WIN32
    DWORD tv = 2000;
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, (const char*)&tv, sizeof(tv));
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, (const char*)&tv, sizeof(tv));
#else
    struct timeval tv;
    tv.tv_sec = 2;
    tv.tv_usec = 0;
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));
#endif

    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(HUB_PORT);
    if (inet_pton(AF_INET, HUB_HOST, &addr.sin_addr) != 1) {
        pd_sock_close(fd);
        return false;
    }
    if (connect(fd, (struct sockaddr*)&addr, sizeof(addr)) != 0) {
        pd_sock_close(fd);
        return false;
    }

    char req[1024];
    int bodyLen = body ? (int)strlen(body) : 0;
    int reqLen;
    if (body && bodyLen > 0) {
        reqLen = snprintf(req, sizeof(req),
            "%s %s HTTP/1.0\r\nHost: %s\r\nContent-Type: application/json\r\nContent-Length: %d\r\nConnection: close\r\n\r\n%s",
            method, path, HUB_HOST, bodyLen, body);
    } else {
        reqLen = snprintf(req, sizeof(req),
            "%s %s HTTP/1.0\r\nHost: %s\r\nConnection: close\r\n\r\n",
            method, path, HUB_HOST);
    }
    if (reqLen <= 0 || reqLen >= (int)sizeof(req)) {
        pd_sock_close(fd);
        return false;
    }
    if (send(fd, req, reqLen, 0) < reqLen) {
        pd_sock_close(fd);
        return false;
    }

    size_t total = 0;
    while (total + 1 < outCap) {
        int n = (int)recv(fd, out + total, (int)(outCap - 1 - total), 0);
        if (n <= 0) break;
        total += (size_t)n;
    }
    out[total] = '\0';
    pd_sock_close(fd);
    return total > 0;
}
#else
static bool http_request(const char* method, const char* path, const char* body, char* out, size_t outCap) {
    (void)method; (void)path; (void)body; (void)outCap;
    out[0] = '\0';
    return false;
}
#endif

static const char* json_body(const char* resp) {
    const char* p = strstr(resp, "\r\n\r\n");
    return p ? p + 4 : resp;
}

static bool json_get_int(const char* obj, const char* end, const char* key, int* out) {
    char pat[48];
    snprintf(pat, sizeof(pat), "\"%s\":", key);
    const char* p = strstr(obj, pat);
    if (!p || (end && p >= end)) return false;
    p += strlen(pat);
    while (*p == ' ' || *p == '\t') p++;
    *out = atoi(p);
    return true;
}

static bool json_get_str(const char* obj, const char* end, const char* key, char* out, size_t cap) {
    out[0] = '\0';
    char pat[48];
    snprintf(pat, sizeof(pat), "\"%s\":\"", key);
    const char* p = strstr(obj, pat);
    if (!p || (end && p >= end)) return false;
    p += strlen(pat);
    size_t i = 0;
    while (*p && *p != '"' && (!end || p < end) && i + 1 < cap) {
        if (*p == '\\' && p[1]) p++;
        out[i++] = *p++;
    }
    out[i] = '\0';
    return true;
}

static void refresh_online_data(void) {
    char buf[16384];
    g_online.fetched = true;
    g_online.lastFetch = time(NULL);
    g_online.rowCount = 0;

    if (!http_request("GET", "/api/v1/health", NULL, buf, sizeof(buf))) {
        g_online.online = false;
        snprintf(g_online.statusMsg, sizeof(g_online.statusMsg), "Cannot reach %s", HUB_HOST);
        return;
    }
    const char* hb = json_body(buf);
    g_online.online = strstr(hb, "\"ok\":true") != NULL;
    json_get_int(hb, NULL, "online_count", &g_online.onlineCount);
    json_get_int(hb, NULL, "gts_open", &g_online.gtsOpen);
    g_online.statusMsg[0] = '\0';

    if (g_online.sub == SUB_LOBBY) {
        if (http_request("GET", "/api/v1/lobby", NULL, buf, sizeof(buf))) {
            const char* b = json_body(buf);
            const char* chatSec = strstr(b, "\"chat\":[");
            const char* p = strstr(b, "\"players\":[");
            if (p) {
                const char* end = chatSec ? chatSec : b + strlen(b);
                while ((p = strchr(p, '{')) != NULL && p < end && g_online.rowCount < 5) {
                    const char* close = strchr(p, '}');
                    if (!close || close > end) break;
                    char name[24], loc[32];
                    int badges = 0, wins = 0, losses = 0;
                    if (json_get_str(p, close, "trainer_name", name, sizeof(name))) {
                        json_get_int(p, close, "badge_count", &badges);
                        json_get_int(p, close, "battle_wins", &wins);
                        json_get_int(p, close, "battle_losses", &losses);
                        json_get_str(p, close, "current_location", loc, sizeof(loc));
                        struct online_row* r = &g_online.rows[g_online.rowCount++];
                        snprintf(r->left, sizeof(r->left), "%s (%d/16) %s", name, badges, loc);
                        snprintf(r->right, sizeof(r->right), "%dW-%dL", wins, losses);
                    }
                    p = close + 1;
                }
            }
            if (chatSec) {
                const char* p2 = chatSec;
                while ((p2 = strchr(p2, '{')) != NULL && g_online.rowCount < MAX_ITEMS) {
                    const char* close = strchr(p2, '}');
                    if (!close) break;
                    char name[20], msg[48];
                    if (json_get_str(p2, close, "trainer_name", name, sizeof(name)) &&
                        json_get_str(p2, close, "message", msg, sizeof(msg))) {
                        struct online_row* r = &g_online.rows[g_online.rowCount++];
                        snprintf(r->left, sizeof(r->left), "%s: %s", name, msg);
                        snprintf(r->right, sizeof(r->right), "CHAT");
                    }
                    p2 = close + 1;
                }
            }
        }
    } else if (g_online.sub == SUB_GTS) {
        if (http_request("GET", "/api/v1/gts?limit=12", NULL, buf, sizeof(buf))) {
            const char* b = json_body(buf);
            const char* p = strstr(b, "\"listings\":[");
            if (p) {
                while ((p = strchr(p, '{')) != NULL && g_online.rowCount < MAX_ITEMS) {
                    const char* close = strchr(p, '}');
                    if (!close) break;
                    char seller[20], nick[20];
                    int sp = 0, lv = 1, want = 0;
                    if (json_get_int(p, close, "species", &sp)) {
                        json_get_int(p, close, "level", &lv);
                        json_get_int(p, close, "want_species", &want);
                        json_get_str(p, close, "seller_name", seller, sizeof(seller));
                        json_get_str(p, close, "nickname", nick, sizeof(nick));
                        struct online_row* r = &g_online.rows[g_online.rowCount++];
                        if (nick[0]) snprintf(r->left, sizeof(r->left), "%s (#%d) Lv.%d", nick, sp, lv);
                        else snprintf(r->left, sizeof(r->left), "Pokemon #%d Lv.%d", sp, lv);
                        if (want > 0) snprintf(r->right, sizeof(r->right), "W:#%d", want);
                        else snprintf(r->right, sizeof(r->right), "%s", seller);
                    }
                    p = close + 1;
                }
            }
        }
    } else if (g_online.sub == SUB_BOARD) {
        char path[64];
        snprintf(path, sizeof(path), "/api/v1/leaderboard?sort=%s&limit=12", SORT_KEYS[g_online.sort]);
        if (http_request("GET", path, NULL, buf, sizeof(buf))) {
            const char* b = json_body(buf);
            const char* p = strstr(b, "\"entries\":[");
            if (p) {
                while ((p = strchr(p, '{')) != NULL && g_online.rowCount < MAX_ITEMS) {
                    const char* close = strchr(p, '}');
                    if (!close) break;
                    char name[24];
                    int rank = 0, badges = 0, wins = 0, losses = 0, dex = 0, mins = 0;
                    if (json_get_str(p, close, "trainer_name", name, sizeof(name))) {
                        json_get_int(p, close, "rank", &rank);
                        json_get_int(p, close, "badge_count", &badges);
                        json_get_int(p, close, "battle_wins", &wins);
                        json_get_int(p, close, "battle_losses", &losses);
                        json_get_int(p, close, "pokedex_caught", &dex);
                        json_get_int(p, close, "play_minutes", &mins);
                        struct online_row* r = &g_online.rows[g_online.rowCount++];
                        snprintf(r->left, sizeof(r->left), "#%d %s  %d/16  %dW-%dL", rank, name, badges, wins, losses);
                        if (g_online.sort == 2) snprintf(r->right, sizeof(r->right), "DEX %d", dex);
                        else if (g_online.sort == 3) snprintf(r->right, sizeof(r->right), "%dh%dm", mins / 60, mins % 60);
                        else if (g_online.sort == 1) snprintf(r->right, sizeof(r->right), "%dW", wins);
                        else snprintf(r->right, sizeof(r->right), "%d/16", badges);
                    }
                    p = close + 1;
                }
            }
        }
    }
}

void ui_online_tab(struct pd_ui* ui, struct pd_canvas* c) {
    if (!g_online.fetched) refresh_online_data();

    int x = MARGIN, w = c->w - 2 * MARGIN;
    int f = pd_header_box(c, x, CONTENT_Y, w, TITLE_ROW);
    pd_text(c, x + f + 6, pd_text_y(CONTENT_Y, TITLE_ROW), "ONLINE HUB", PD_HEADER_TEXT, PD_HEADER_SHADOW);
    char badge[24];
    if (g_online.online) snprintf(badge, sizeof(badge), "%d ONLINE", g_online.onlineCount);
    else snprintf(badge, sizeof(badge), "OFFLINE");
    pd_text_right(c, x + w - f - 6, pd_text_y(CONTENT_Y, TITLE_ROW), badge, PD_HEADER_TEXT, PD_HEADER_SHADOW);

    int y = CONTENT_Y + TITLE_ROW + 3;
    int bw = (w - 9) / 4;
    const char* tabs[3] = { "LOBBY", "GTS", "BOARD" };
    for (int i = 0; i < 3; i++) {
        int bx = x + i * (bw + 3);
        if (g_online.sub == i) {
            pd_title_box(c, bx, y, bw, SUB_ROW, PD_ROW_SELECTED);
            pd_text(c, bx + (bw - pd_text_width(tabs[i])) / 2, pd_text_y(y, SUB_ROW), tabs[i], PD_VALUE, PD_VALUE_SHADOW);
            ui_add_hit(ui, bx, y, bw, SUB_ROW, HIT_ONLINE_SUB + i);
        } else {
            ui_button(ui, c, bx, y, bw, SUB_ROW, tabs[i], HIT_ONLINE_SUB + i);
        }
    }
    ui_button(ui, c, x + 3 * (bw + 3), y, w - 3 * (bw + 3), SUB_ROW, "SYNC", HIT_ONLINE_REFRESH);
    y += SUB_ROW + 3;

    // Optional sort bar for BOARD or quick-chat bar for LOBBY
    int footerH = 0;
    if (g_online.sub == SUB_BOARD) {
        int sw = (w - 9) / 4;
        for (int i = 0; i < 4; i++) {
            int sx = x + i * (sw + 3);
            if (g_online.sort == i) {
                pd_title_box(c, sx, y, sw, SUB_ROW, PD_ROW_SELECTED);
                pd_text(c, sx + (sw - pd_text_width(SORT_LABELS[i])) / 2, pd_text_y(y, SUB_ROW), SORT_LABELS[i], PD_VALUE, PD_VALUE_SHADOW);
                ui_add_hit(ui, sx, y, sw, SUB_ROW, HIT_ONLINE_SORT + i);
            } else {
                ui_button(ui, c, sx, y, sw, SUB_ROW, SORT_LABELS[i], HIT_ONLINE_SORT + i);
            }
        }
        y += SUB_ROW + 3;
    } else if (g_online.sub == SUB_LOBBY) {
        footerH = SUB_ROW + 3;
    }

    int listH = c->h - y - footerH - 2;
    if (listH < 30) listH = 30;
    int lf = pd_list_box(c, x, y, w, listH);
    int ix = x + lf + 4, iw = w - 2 * (lf + 4), iy = y + lf + 2;

    if (!g_online.online) {
        pd_text_fit(c, ix, iy + 4, iw, g_online.statusMsg[0] ? g_online.statusMsg : "Offline. Tap SYNC to retry.", PD_MUTED, PD_MUTED_SHADOW);
    } else if (g_online.rowCount == 0) {
        const char* empty = g_online.sub == SUB_GTS ? "No open GTS listings right now."
            : g_online.sub == SUB_BOARD ? "No trainers ranked yet."
            : "No trainers online yet. Say hi!";
        pd_text_fit(c, ix, iy + 4, iw, empty, PD_MUTED, PD_MUTED_SHADOW);
    } else {
        int rh = 16;
        int maxRows = (listH - 2 * lf - 4) / rh;
        if (maxRows > g_online.rowCount) maxRows = g_online.rowCount;
        for (int i = 0; i < maxRows; i++) {
            int ry = iy + i * rh;
            int rw = pd_text_width(g_online.rows[i].right) + 6;
            pd_text_fit(c, ix, ry, iw - rw, g_online.rows[i].left, PD_LABEL, PD_LABEL_SHADOW);
            pd_text_right(c, ix + iw, ry, g_online.rows[i].right, PD_VALUE, PD_VALUE_SHADOW);
        }
    }

    if (g_online.sub == SUB_LOBBY) {
        int cy = y + listH + 3;
        int cw = (w - 6) / 3;
        for (int i = 0; i < 3; i++) {
            ui_button(ui, c, x + i * (cw + 3), cy, cw, SUB_ROW, QUICK_CHAT[i], HIT_ONLINE_CHAT + i);
        }
    }
}

bool ui_online_act(struct pd_ui* ui, int id) {
    (void)ui;
    if (id >= HIT_ONLINE_SUB && id < HIT_ONLINE_SUB + 3) {
        g_online.sub = id - HIT_ONLINE_SUB;
        refresh_online_data();
        return true;
    }
    if (id == HIT_ONLINE_REFRESH) {
        refresh_online_data();
        return true;
    }
    if (id >= HIT_ONLINE_SORT && id < HIT_ONLINE_SORT + 4) {
        g_online.sort = id - HIT_ONLINE_SORT;
        refresh_online_data();
        return true;
    }
    if (id >= HIT_ONLINE_CHAT && id < HIT_ONLINE_CHAT + 3) {
        char body[160], resp[512];
        snprintf(body, sizeof(body),
            "{\"player_id\":\"pc_trainer\",\"trainer_name\":\"PC Trainer\",\"message\":\"%s\"}",
            QUICK_CHAT[id - HIT_ONLINE_CHAT]);
        http_request("POST", "/api/v1/chat", body, resp, sizeof(resp));
        refresh_online_data();
        return true;
    }
    return false;
}
