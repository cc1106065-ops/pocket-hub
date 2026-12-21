#!/usr/bin/env python3
"""
联想 A278t (Android 2.3.5) 极简AI 局域网 HTTPS 中转桥 + 24小时跨设备剪贴板
用法：在电脑（或华为手机 Termux）直接运行：python3 ai_relay_a278t.py
"""
import http.server
import json
import socket
import ssl
import time
import urllib.request
import urllib.error

PORT = 8787
CHAT_TARGET = "https://openminds.one/v1/responses"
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


class RelayHandler(http.server.BaseHTTPRequestHandler):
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
            target = CHAT_TARGET
        headers = {
            "Authorization": auth_hdr,
            "Content-Type": self.headers.get("Content-Type", "application/json"),
            "User-Agent": "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36",
        }
        req = urllib.request.Request(target, data=body, headers=headers, method="POST")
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


if __name__ == "__main__":
    ip = get_lan_ip()
    print("==============================================")
    print(" 极简AI (A278t) 中转 + 24h跨设备剪贴板已启动！")
    print(f" 网页剪贴板 / 中转地址：http://{ip}:{PORT}")
    print("==============================================")
    http.server.ThreadingHTTPServer(("0.0.0.0", PORT), RelayHandler).serve_forever()
