#!/usr/bin/env python3
"""
联想 A278t (Android 2.3.5) 极简AI 局域网 HTTPS 中转桥
用法：在电脑（或华为手机 Termux）直接运行：python3 ai_relay_a278t.py
然后把终端打印的 http://192.168.x.x:8787 填入小破机「极简AI -> 设置 -> 局域网中转地址」即可！
"""
import http.server
import socket
import ssl
import urllib.request
import urllib.error

PORT = 8787
CHAT_TARGET = "https://openminds.one/v1/responses"
VOICE_TARGET_SF = "https://api.siliconflow.cn/v1/audio/transcriptions"
VOICE_TARGET_GROQ = "https://api.groq.com/openai/v1/audio/transcriptions"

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
    def do_POST(self):
        auth_hdr = self.headers.get("Authorization", "")
        if self.path.startswith("/voice"):
            target = VOICE_TARGET_GROQ if "gsk_" in auth_hdr else VOICE_TARGET_SF
        else:
            target = CHAT_TARGET
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length)
        headers = {
            "Authorization": self.headers.get("Authorization", ""),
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
    print(f"==============================================")
    print(f" 极简AI (A278t) 中转服务已启动！")
    print(f" 请在小破机「极简AI -> 设置 -> 局域网中转地址」填写：")
    print(f"     http://{ip}:{PORT}")
    print(f"==============================================")
    http.server.ThreadingHTTPServer(("0.0.0.0", PORT), RelayHandler).serve_forever()
