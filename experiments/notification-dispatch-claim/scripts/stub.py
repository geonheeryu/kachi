"""user-service의 채널 바인딩 조회와 Telegram sendMessage를 흉내 내는 로컬 서버. 받은 발송의 시각과 본문을 파일에 남긴다."""
import json
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

out = open(sys.argv[1], "a", buffering=1)
port, delay = int(sys.argv[2]), float(sys.argv[3])
lock = threading.Lock()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def reply(self, body):
        data = json.dumps(body).encode()
        try:
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        except OSError:
            pass

    def do_GET(self):
        parts = self.path.split("/")
        self.reply({"success": True, "data": {"channel": parts[-1], "status": "ACTIVE", "address": "chat-" + parts[-3]}})

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        with lock:
            out.write(json.dumps({"t": time.time(), "id": body["text"]}) + "\n")
        time.sleep(delay)
        self.reply({"ok": True, "result": {}})


ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
