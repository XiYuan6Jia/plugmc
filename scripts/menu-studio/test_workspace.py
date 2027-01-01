"""Run with python scripts/menu-studio/test_workspace.py (standard library only)."""
import json
from pathlib import Path
import tempfile
import threading
import unittest
from urllib import request, error

import start


class WorkspaceTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.out = Path(tmp.name)
        self.server = start.serve(0, self.out, True)
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.doc = dict(version='', revision=start.CATALOG['revision'], graph={
            'pages': start.CATALOG['pages'], 'links': start.CATALOG['links']},
            view={'page': 'main', 'mode': 'flow'}, by='agent')

    def api(self, path, doc=None, **headers):
        h = {'Origin': self.server.origin, 'X-Menu-Studio': '1', 'Content-Type': 'application/json', **headers}
        query = request.Request(self.server.origin + path, start.encode(doc) if doc else None, headers=h)
        with request.urlopen(query, timeout=4) as response:
            return json.loads(response.read() or 'null')

    def rejected(self, code, *args, **kwargs):
        with self.assertRaises(error.HTTPError) as exc:
            self.api(*args, **kwargs)
        self.assertEqual(exc.exception.code, code)

    def test_version_conflict_and_restore(self):
        v1 = self.api('/draft', self.doc)['version']
        self.rejected(409, '/draft', self.doc)
        self.rejected(304, '/draft', **{'If-None-Match': v1})
        self.doc.update(version=v1, view={'page': 'shop', 'mode': 'grid'})
        v2 = self.api('/draft', self.doc)['version']
        self.assertNotEqual(v1, v2)
        self.assertEqual(self.api('/history'), [v1])
        previous = self.api('/history/'+v1)
        self.assertEqual(previous['view']['page'], 'main')
        self.assertEqual(start.Workspace(self.out).doc['version'], v2)
        self.api('/draft', {**previous, 'version': v2})
        self.assertEqual(self.api('/draft')['view']['page'], 'main')

    def test_draft_not_handoff(self):
        version = self.api('/draft', self.doc)['version']
        self.assertFalse((self.out/'menu-plan.json').exists())
        plan = dict(self.doc, format='plugmc-menu/1', changes=[], issues=[])
        self.rejected(409, '/plan', plan)
        plan['version'] = version
        self.api('/plan', plan)
        self.assertEqual(json.loads((self.out/'menu-plan.json').read_bytes()), plan)
        self.api('/status', dict(version=version, page='main'))
        self.assertEqual(self.api('/status')['browser']['page'], 'main')

    def test_reject_untrusted_and_invalid_updates(self):
        self.rejected(403, '/draft', self.doc, Origin='https://other.invalid')
        self.rejected(403, '/draft', Host='other.invalid')
        self.rejected(400, '/draft', {**self.doc, 'graph': {}})
        self.rejected(409, '/draft', {**self.doc, 'revision': 'stale'})
        self.rejected(400, '/draft', {**self.doc, 'view': {'page': 'wrong', 'mode': 'flow'}})
        self.rejected(404, '/history/../draft.json')
        self.assertFalse((self.out/'draft.json').exists())


if __name__ == '__main__':
    unittest.main()
