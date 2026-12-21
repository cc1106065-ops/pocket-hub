#!/usr/bin/env python3
"""
联想 A278t (Android 2.3.5) 极简AI 局域网 HTTPS 中转桥 + 24小时跨设备剪贴板
用法：在电脑（或华为手机 Termux）直接运行：python3 ai_relay_a278t.py
支持：
- GET/POST /clip 跨设备剪贴板
- GET /v1/models（或 /models）拉取上游模型列表（支持 X-Target-Url 动态目标）
- POST /v1/responses、/v1/chat/completions、Gemini 等上游对话转发（支持 X-Target-Url）
- POST /voice 语音转文字（自动按 gsk_ / sk- 分流 Groq / 硅基流动）
"""
import http.server
import json
import socket
import ssl
import time
import urllib.request
import urllib.error

PORT = 8787
DEFAULT_BASE = "https://openminds.one/v1"
VOICE_TARGET_SF = "https://api.siliconflow.cn/v1/audio/transcriptions"
VOICE_TARGET_GROQ = "https://api.groq.com/openai/v1/audio/transcriptions"
CLIP_TTL = 24 * 3600
CLIP_ITEMS = []


def prune_clips():
    now = time.time()
    CLIP_ITEMS[:] = [x for x in CLIP_ITEMS if now - x["ts"] <= CLIP_TTL]


def get_lan_ip():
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
    def _proxy(self, method, target, body=None):
        auth_hdr = self.headers.get("Authorization", "")
        headers = {
            "User-Agent": "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36",
            "Accept": self.headers.get("Accept", "application/json"),
        }
        if auth_hdr:
            headers["Authorization"] = auth_hdr
        if method == "POST":
            headers["Content-Type"] = self.headers.get("Content-Type", "application/json")
        req = urllib.request.Request(target, data=body, headers=headers, method=method)
        ctx = ssl.create_default_context()
        try:
            with urllib.request.urlopen(req, context=ctx, timeout=120) as resp:
                data = resp.read()
                self.send_response(resp.status)
                self.send_header("Content-Type", resp.headers.get("Content-Type", "application/json"))
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)
        except urllib.error.HTTPError as e:
            err_body = e.read()
            self.send_response(e.code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(err_body)))
            self.end_headers()
            self.wfile.write(err_body)
        except Exception as e:
            msg = str(e).encode("utf-8")
            self.send_response(502)
            self.send_header("Content-Type", "text/plain; charset=utf-8")
            self.send_header("Content-Length", str(len(msg)))
            self.end_headers()
            self.wfile.write(msg)

    def do_GET(self):
        prune_clips()
        if self.path.startswith("/clip"):
            data = json.dumps(CLIP_ITEMS, ensure_ascii=False).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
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
        self.end_headers()
        self.wfile.write(html)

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
            self.end_headers()
            self.wfile.write(out)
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
    print(" 极简AI (A278t) 中转 + 模型拉取 + 24h剪贴板已启动！")
    print(f" 网页剪贴板 / 中转地址：http://{ip}:{PORT}")
    print("==============================================")
    http.server.ThreadingHTTPServer(("0.0.0.0", PORT), RelayHandler).serve_forever()
