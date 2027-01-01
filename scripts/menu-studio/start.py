"""Local-only menu editor. The browser and CLI share a versioned draft."""
import argparse
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import threading
import time
from urllib.parse import urlsplit
from uuid import uuid4
import webbrowser

HERE = Path(__file__).resolve().parent
OUT = HERE.parents[1] / '.local/menu-studio'
FILES = {'/'+name: HERE/name for name in (
    'index.html', 'style.css', 'model.js', 'catalog.js', 'view.js', 'app.js', 'sync.js')}
TYPES = {'.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript'}
LIMIT = 4*1024*1024
CATALOG = json.loads((HERE/'catalog.js').read_text(encoding='utf-8').split('const CATALOG = ', 1)[1].strip()[:-1])


def encode(value):
    return json.dumps(value, ensure_ascii=False, separators=(',', ':'), allow_nan=False).encode()


def atomic(path, data):
    path.parent.mkdir(exist_ok=True, parents=True)
    tmp = path.with_suffix('.tmp')
    tmp.write_bytes(data)
    os.replace(tmp, path)


def check_graph(graph, view):
    if not isinstance(graph, dict) or not isinstance(view, dict):
        raise ValueError
    for kind in ('pages', 'links'):
        items = graph[kind]
        if not isinstance(items, list) or len(items) > 5000:
            raise ValueError
        ids = set()
        for row in items:
            if not isinstance(row, dict):
                raise ValueError
            key = row['id']
            if not key or not key.isascii() or not key.replace('-', 'a').replace('_', 'a').isalnum() or key in ids:
                raise ValueError
            ids.add(key)
            for field in CATALOG[kind][0]:
                val = row[field]
                if field.lower().endswith('slot'):
                    if val is not None and not (type(val) is int and 0 <= val <= 53):
                        raise ValueError
                elif field == 'rows':
                    if not (type(val) is int and 1 <= val <= 6):
                        raise ValueError
                elif not isinstance(val, str) or len(val) > 4000:
                    raise ValueError
    pages = {p['id'] for p in graph['pages']}
    if 'main' not in pages or any(p['back'] not in pages | {'', '*'} for p in graph['pages']):
        raise ValueError
    if any(e['parent'] not in pages or e['target'] and e['target'] not in pages for e in graph['links']):
        raise ValueError
    if view:
        if view['page'] not in pages or view['mode'] not in ('grid', 'flow'):
            raise ValueError
        if view.get('selected') and not any(e['id'] == view['selected'] and e['parent'] == view['page']
                                            for e in graph['links']):
            raise ValueError


class Workspace:
    # All writers use the same listener. A compare-and-swap covers browser tabs and CLI.
    def __init__(self, directory, discussion=False):
        self.directory = directory
        self.discussion = discussion
        self.lock = threading.Lock()
        self.file = directory / 'draft.json'
        self.history = directory / 'history'
        self.report = None
        self.doc = json.loads(self.file.read_bytes()) if self.file.exists() else {
            'version': '', 'revision': CATALOG['revision'], 'graph': None, 'view': {}}

    def update(self, doc):
        check_graph(doc['graph'], doc['view'])
        now = datetime.now()
        version = now.strftime('%Y%m%d-%H%M%S-') + uuid4().hex[:10]
        new = dict(revision=doc['revision'], version=version, view=doc['view'], graph=doc['graph'],
                   updated=now.isoformat(timespec='seconds'), by='agent' if doc.get('by') == 'agent' else 'browser')
        if self.doc['version']:
            atomic(self.history / (self.doc['version']+'.json'), encode(self.doc))
        atomic(self.file, encode(new))
        self.doc = new
        # Auto-save history is bounded. Explicit handoff snapshots are kept separately.
        for path in sorted(self.history.glob('*.json'))[:-100]:
            try:
                path.unlink()
            except OSError:
                pass
        return {'version': version, 'updated': new['updated']}

    def export(self, doc):
        if (doc.get('format') != 'plugmc-menu/1' or not isinstance(doc.get('changes'), list)
                or not isinstance(doc.get('issues'), list) or doc['graph'] != self.doc['graph']
                or any(not isinstance(i, dict) or not i.get('warning') for i in doc['issues'])):
            raise ValueError
        dest = self.directory / 'menu-plan.json'
        if dest.exists():
            atomic(self.directory / datetime.now().strftime('previous-%Y%m%d-%H%M%S-%f.json'), dest.read_bytes())
        atomic(dest, json.dumps(doc, ensure_ascii=False, indent=2).encode())


class Studio(BaseHTTPRequestHandler):
    def log_request(self, code='-', size='-'):
        if str(code) not in ('200', '204', '304'):
            super().log_request(code, size)

    def reply(self, code, data=None, mime='application/json'):
        raw = data if isinstance(data, bytes) else encode(data) if data is not None else b''
        self.send_response(code)
        self.send_header('Content-Type', mime + '; charset=utf-8')
        self.send_header('Content-Length', str(len(raw)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Content-Security-Policy', "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'")
        self.end_headers()
        if raw:
            self.wfile.write(raw)

    def allowed(self):
        return (self.headers.get('Host') == self.server.origin[7:]
                and self.headers.get('Origin', self.server.origin) == self.server.origin)

    def do_GET(self):
        if not self.allowed():
            return self.reply(403)
        url = urlsplit(self.path).path
        path = FILES.get('/index.html' if url == '/' else url)
        if path:
            return self.reply(200, path.read_bytes(), TYPES[path.suffix])
        if self.headers.get('X-Menu-Studio') != '1':
            return self.reply(403)
        ws = self.server.workspace
        with ws.lock:
            if url == '/draft':
                if self.headers.get('If-None-Match') == ws.doc['version']:
                    return self.reply(304)
                return self.reply(200, {**ws.doc, 'discussion': ws.discussion})
            if url == '/status':
                return self.reply(200, {'version': ws.doc['version'], 'browser': ws.report,
                                        'discussion': ws.discussion, 'time': time.time()})
            if url == '/history':
                return self.reply(200, sorted([p.stem for p in ws.history.glob('*.json')], reverse=True))
            if url.startswith('/history/'):
                version = url[len('/history/'):]
                for item in ws.history.glob('*.json'):
                    if item.stem == version:
                        return self.reply(200, item.read_bytes())
        self.reply(404)

    def do_POST(self):
        if (not self.allowed() or self.headers.get('Origin') != self.server.origin
                or self.headers.get('X-Menu-Studio') != '1'
                or self.headers.get('Content-Type') != 'application/json'):
            return self.reply(403)
        ws = self.server.workspace
        try:
            length = int(self.headers.get('Content-Length', 0))
            if not 0 < length <= LIMIT:
                raise ValueError
            doc = json.loads(self.rfile.read(length))
            if not isinstance(doc, dict):
                raise ValueError
            with ws.lock:
                if self.path == '/status' and length < 65536:
                    ws.report = {**doc, 'time': time.time()}
                    return self.reply(204)
                if self.path not in ('/draft', '/plan'):
                    return self.reply(404)
                if (doc.get('revision') != CATALOG['revision'] or ws.doc['revision'] != CATALOG['revision']
                        or doc.get('version') != ws.doc['version']):
                    return self.reply(409, {'error': '版本已变动，请重新读取草稿', 'version': ws.doc['version']})
                if self.path == '/draft':
                    return self.reply(200, ws.update(doc))
                ws.export(doc)
                return self.reply(204)
        except (ValueError, TypeError, KeyError, AttributeError, RecursionError):
            self.reply(400, {'error': '草稿结构无效、大小超限或尚未同步'})
        except OSError:
            self.reply(500, {'error': '无法读写本地草稿'})


def serve(port, directory, discussion=False):
    server = ThreadingHTTPServer(('127.0.0.1', port), Studio)
    server.workspace = Workspace(directory, discussion)
    server.origin = f'http://127.0.0.1:{server.server_port}'
    return server


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--no-browser', action='store_true')
    parser.add_argument('--discussion', action='store_true')
    args = parser.parse_args()
    with serve(18737 if args.discussion else 18736, OUT/'discussion' if args.discussion else OUT, args.discussion) as server:
        print(f'{server.origin}  ·  Ctrl+C to exit', flush=True)
        if not args.no_browser:
            webbrowser.open(server.origin)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass
