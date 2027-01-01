"""Optional localhost-only launcher with a fixed workspace handoff destination."""
from datetime import datetime
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
from pathlib import Path
import webbrowser

HERE = Path(__file__).resolve().parent
OUT = HERE.parents[1] / '.local/menu-studio'
FILES = {'/'+name: HERE/name for name in (
    'index.html', 'style.css', 'model.js', 'catalog.js', 'view.js', 'app.js')}
TYPES = {'.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript'}
ORIGIN = 'http://127.0.0.1:18736'


class Studio(BaseHTTPRequestHandler):
    def do_GET(self):
        path = FILES.get('/index.html' if self.path == '/' else self.path)
        if not path:
            self.send_error(404)
            return
        data = path.read_bytes()
        self.send_response(200)
        self.send_header('Content-Type', TYPES[path.suffix] + '; charset=utf-8')
        self.send_header('Content-Length', str(len(data)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('Content-Security-Policy', "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'")
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        if (self.path != '/plan' or self.headers.get('Origin') != ORIGIN
                or self.headers.get('X-Menu-Studio') != '1'
                or self.headers.get('Content-Type') != 'application/json'):
            self.send_error(403)
            return
        try:
            length = int(self.headers.get('Content-Length', 0))
            if not 0 < length <= 4*1024*1024:
                raise ValueError
            raw = self.rfile.read(length)
            doc = json.loads(raw)
            if (not isinstance(doc, dict) or doc.get('format') != 'plugmc-menu/1'
                    or not isinstance(doc.get('graph'), dict)
                    or not isinstance(doc.get('changes'), list)
                    or not isinstance(doc.get('issues'), list)
                    or any(not isinstance(i, dict) or not i.get('warning') for i in doc['issues'])):
                raise ValueError
        except (ValueError, RecursionError):
            self.send_error(400)
            return
        try:
            OUT.mkdir(exist_ok=True, parents=True)
            dest = OUT/'menu-plan.json'
            if dest.exists():
                (OUT/datetime.now().strftime('previous-%Y%m%d-%H%M%S-%f.json')).write_bytes(dest.read_bytes())
            tmp = OUT/'menu-plan.tmp'
            tmp.write_bytes(raw)
            tmp.replace(dest)
        except OSError:
            self.send_error(500)
            return
        self.send_response(204)
        self.end_headers()


if __name__ == '__main__':
    with HTTPServer(('127.0.0.1', 18736), Studio) as server:
        print(f'{ORIGIN}  ·  Ctrl+C to exit', flush=True)
        webbrowser.open(ORIGIN)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
