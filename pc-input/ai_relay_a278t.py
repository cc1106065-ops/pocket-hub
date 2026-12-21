#!/usr/bin/env python3
"""
联想 A278t (Android 2.3.5) 极简AI 局域网 HTTPS 中转桥 + 真流式 SSE + OTA 自动更新代理 + 24小时跨设备剪贴板
用法：在电脑（或华为手机 Termux）直接运行：python3 ai_relay_a278t.py
支持：
- GET/POST /clip 跨设备剪贴板
- GET /retro_version.json & /ota_apk?target=retroai 极简AI 内置自动更新代理（免 HTTPS / 免梯）
- GET /v1/models（或 /models）拉取上游模型列表（支持 X-Target-Url 动态目标）
- POST /v1/responses、/v1/chat/completions、Gemini 等上游对话真流式 SSE 转发（支持 X-Target-Url）
- POST /voice 语音转文字（自动按 gsk_ / sk- 分流 Groq / 硅基流动）
"""
import http.server
import json
import re
import socket
import ssl
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

PORT = 8787
DEFAULT_BASE = "https://openminds.one/v1"
VOICE_TARGET_SF = "https://api.siliconflow.cn/v1/audio/transcriptions"
VOICE_TARGET_GROQ = "https://api.groq.com/openai/v1/audio/transcriptions"
GITHUB_RELEASE_BASE = "https://github.com/cc1106065-ops/pocket-hub/releases/latest/download"
OTA_MIRRORS = [
    "https://gh-proxy.com/",
    "https://ghfast.top/",
    "",
]
CLIP_TTL = 24 * 3600
CLIP_ITEMS = []


def prune_clips():
    now = time.time()
    CLIP_ITEMS[:] = [x for x in CLIP_ITEMS if now - x["ts"] <= CLIP_TTL]


def get_lan_ip():
    # 优先读取 Wi-Fi 局域网 192.168.x.x / 10.x.x.x，避免开启 VPN 时显示 172.19.0.1
    for cmd in (["ip", "-4", "addr", "show", "wlan0"], ["ifconfig"]):
        try:
            out = subprocess.check_output(cmd, stderr=subprocess.DEVNULL, timeout=2).decode("utf-8", errors="ignore")
            m = re.search(r"\b(192\.168\.\d+\.\d+|10\.\d+\.\d+\.\d+)\b", out)
            if m:
                return m.group(1)
        except Exception:
            pass
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


def resolve_upstream_url(req_path, target_hdr):
    if target_hdr and (target_hdr.startswith("http://") or target_hdr.startswith("https://")):
        return target_hdr.strip()
    base = DEFAULT_BASE.rstrip("/")
    if req_path.startswith("/v1/"):
        return base[:-3] + req_path if base.endswith("/v1") else (base + req_path)
    if req_path == "/models" or req_path.startswith("/models?"):
        return base + req_path
    if req_path.startswith("/chat/completions") or req_path.startswith("/responses"):
        return base + req_path
    return base + "/responses"


class RelayHandler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def _proxy_ota_file(self, filename, content_type):
        ctx = ssl.create_default_context()
        last_err = "unknown"
        for prefix in OTA_MIRRORS:
            url = f"{prefix}{GITHUB_RELEASE_BASE}/{filename}"
            req = urllib.request.Request(
                url,
                headers={"User-Agent": "PocketHub-RetroAi-Relay/4.0.6"},
                method="GET",
            )
            try:
                with urllib.request.urlopen(req, context=ctx, timeout=60) as resp:
                    cl = resp.headers.get("Content-Length")
                    self.send_response(200)
                    self.send_header("Content-Type", content_type)
                    if cl:
                        self.send_header("Content-Length", cl)
                    self.send_header("Connection", "close")
                    self.end_headers()
                    while True:
                        chunk = resp.read(16384)
                        if not chunk:
                            break
                        self.wfile.write(chunk)
                    self.wfile.flush()
                    self.close_connection = True
                    return
            except Exception as e:
                last_err = str(e)
        msg = f"OTA proxy failed: {last_err}".encode("utf-8")
        self.send_response(502)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(msg)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(msg)
        self.close_connection = True

    def _proxy(self, method, target, body=None):
        auth_hdr = self.headers.get("Authorization", "")
        accept_hdr = self.headers.get("Accept", "application/json")
        headers = {
            "User-Agent": "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36",
            "Accept": accept_hdr,
        }
        if auth_hdr:
            headers["Authorization"] = auth_hdr
        if method == "POST":
            headers["Content-Type"] = self.headers.get("Content-Type", "application/json")
        req = urllib.request.Request(target, data=body, headers=headers, method=method)
        ctx = ssl.create_default_context()
        try:
            with urllib.request.urlopen(req, context=ctx, timeout=180) as resp:
                ctype = resp.headers.get("Content-Type", "application/json")
                is_sse = ("text/event-stream" in ctype.lower()) or ("text/event-stream" in accept_hdr.lower())
                if is_sse:
                    self.send_response(resp.status)
                    self.send_header("Content-Type", ctype)
                    self.send_header("Cache-Control", "no-cache")
                    self.send_header("Connection", "close")
                    self.end_headers()
                    while True:
                        line = resp.readline()
                        if not line:
                            break
                        self.wfile.write(line)
                        self.wfile.flush()
                    self.close_connection = True
                    return
                data = resp.read()
                self.send_response(resp.status)
                self.send_header("Content-Type", ctype)
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Connection", "close")
                self.end_headers()
                self.wfile.write(data)
                self.wfile.flush()
                self.close_connection = True
        except urllib.error.HTTPError as e:
            err_body = e.read()
            self.send_response(e.code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(err_body)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(err_body)
            self.close_connection = True
        except Exception as e:
            msg = str(e).encode("utf-8")
            self.send_response(502)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(msg)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(msg)
            self.close_connection = True

    def do_GET(self):
        prune_clips()
        if self.path.startswith("/retro_version.json"):
            self._proxy_ota_file("retro_version.json", "application/json; charset=utf-8")
            return
        if self.path.startswith("/ota_apk"):
            qs = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            target = (qs.get("target") or ["retroai"])[0].lower()
            apk_map = {
                "retroai": "RetroAi-Android2.3.apk",
                "retroclock": "RetroClock-Android2.3.apk",
                "retroupdater": "RetroUpdater-Android2.3.apk",
            }
            fname = apk_map.get(target, "RetroAi-Android2.3.apk")
            self._proxy_ota_file(fname, "application/vnd.android.package-archive")
            return
        if self.path.startswith("/clip"):
            data = json.dumps(CLIP_ITEMS, ensure_ascii=False).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(data)
            self.close_connection = True
            return
        if self.path.startswith("/v1/models") or self.path.startswith("/models") or self.headers.get("X-Target-Url"):
            target = resolve_upstream_url(self.path, self.headers.get("X-Target-Url", ""))
            self._proxy("GET", target, None)
            return
        html = (
            "<!doctype html><html><head><meta charset=\"utf-8\"><title>极简AI 跨设备剪贴板</title>"
            "<style>body{background:#0f172a;color:#e2e8f0;font-family:sans-serif;max-width:640px;margin:20px auto;padding:0 14px;}"
            "textarea{width:100%;height:90px;background:#1e293b;color:#fff;border:1px solid #334155;border-radius:8px;padding:10px;}"
            "button{background:#0d9488;color:#fff;border:none;border-radius:8px;padding:9px 16px;margin-top:8px;cursor:pointer;}"
            ".c{background:#1e293b;padding:10px;border-radius:8px;margin-top:8px;word-break:break-all;}</style></head><body>"
            "<h3>跨设备剪贴板（24小时自动删）</h3>"
            "<textarea id=\"t\" placeholder=\"粘贴密钥/文字，小破手机点「剪贴板」自动同步...\"></textarea>"
            "<button onclick=\"fetch('/clip',{method:'POST',body:t.value}).then(()=>location.reload())\">上传到剪贴板</button>"
            + "".join(f"<div class='c'>{x['text']}</div>" for x in CLIP_ITEMS)
            + "</body></html>"
        ).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(html)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(html)
        self.close_connection = True

    def do_POST(self):
        prune_clips()
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length)
        if self.path.startswith("/clip"):
            txt = body.decode("utf-8", errors="ignore").strip()
            if txt:
                CLIP_ITEMS.insert(0, {"id": str(int(time.time() * 1000)), "text": txt, "ts": time.time()})
                del CLIP_ITEMS[40:]
            out = b"OK"
            self.send_response(200)
            self.send_header("Content-Length", str(len(out)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(out)
            self.close_connection = True
            return

        auth_hdr = self.headers.get("Authorization", "")
        if self.path.startswith("/voice"):
            target = VOICE_TARGET_GROQ if "gsk_" in auth_hdr else VOICE_TARGET_SF
        else:
            target = resolve_upstream_url(self.path, self.headers.get("X-Target-Url", ""))
        self._proxy("POST", target, body)


if __name__ == "__main__":
    ip = get_lan_ip()
    print("==============================================")
    print(" 极简AI (A278t) 真流式SSE + OTA更新代理 + 24h剪贴板已启动！")
    print(f" 网页剪贴板 / 中转地址：http://{ip}:{PORT}")
    print("==============================================")
    http.server.ThreadingHTTPServer(("0.0.0.0", PORT), RelayHandler).serve_forever()
