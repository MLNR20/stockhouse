"""Runs render_deploy.py against a pretend Render and a pretend application. Needs nothing but Python."""
import json
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer

import render_deploy as rd

SHA = 'a' * 40


class Fake:
    """What the pretend servers answer; each test sets what it needs."""

    def __init__(self):
        self.reset()

    def reset(self):
        self.statuses = ['created', 'build_in_progress', 'update_in_progress', 'live']
        self.create_status = 201
        self.health = (200, '{"status":"UP"}')
        self.home = (200, '<div id="root"></div>')
        self.requests = []
        self.polls = 0


FAKE = Fake()


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, status, body):
        data = body.encode() if isinstance(body, str) else json.dumps(body).encode()
        self.send_response(status)
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        if self.command != 'HEAD':
            self.wfile.write(data)

    def do_POST(self):
        length = int(self.headers.get('Content-Length', 0))
        body = json.loads(self.rfile.read(length) or b'{}')
        FAKE.requests.append(('POST', self.path, body, self.headers.get('Authorization')))
        if FAKE.create_status == 202:
            self.reply(202, '')
        else:
            self.reply(201, {'id': 'dep-1', 'status': 'created'})

    def do_GET(self):
        FAKE.requests.append(('GET', self.path, None, self.headers.get('Authorization')))
        host = f'http://127.0.0.1:{self.server.server_port}'
        if self.path.startswith('/v1/services/') and '/deploys/' in self.path:
            index = min(FAKE.polls, len(FAKE.statuses) - 1)
            FAKE.polls += 1
            self.reply(200, {'id': 'dep-1', 'status': FAKE.statuses[index]})
        elif self.path.startswith('/v1/services/') and '/deploys' in self.path:
            self.reply(200, [{'deploy': {'id': 'dep-0', 'commit': {'id': 'old'}}, 'cursor': 'x'},
                             {'deploy': {'id': 'dep-1', 'commit': {'id': SHA}}, 'cursor': 'y'}])
        elif self.path.startswith('/v1/services/'):
            self.reply(200, {'serviceDetails': {'url': host + '/app'}})
        elif self.path == '/app/actuator/health':
            self.reply(*FAKE.health)
        elif self.path == '/app':
            self.reply(*FAKE.home)
        else:
            self.reply(404, '')


class RenderDeployTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = HTTPServer(('127.0.0.1', 0), Handler)
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()
        cls.env = {
            'RENDER_API_KEY': 'secret-key', 'RENDER_API_SERVICE_ID': 'srv-api', 'RENDER_WEB_SERVICE_ID': 'srv-web',
            'COMMIT_SHA': SHA, 'RENDER_API_URL': f'http://127.0.0.1:{cls.server.server_port}/v1',
            'POLL_SECONDS': '0.01', 'DEPLOY_TIMEOUT_SECONDS': '2', 'SMOKE_TIMEOUT_SECONDS': '0.3',
        }

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def setUp(self):
        FAKE.reset()
        self.messages = []

    def run_deploy(self, **overrides):
        return rd.run({**self.env, **overrides}, log=self.messages.append)

    def test_deploys_the_api_then_the_site_and_checks_both(self):
        api, web = self.run_deploy()

        self.assertTrue(api.endswith('/app'))
        posts = [r for r in FAKE.requests if r[0] == 'POST']
        self.assertEqual(['/v1/services/srv-api/deploys', '/v1/services/srv-web/deploys'], [p[1] for p in posts])
        self.assertEqual({'clearCache': 'do_not_clear', 'commitId': SHA}, posts[0][2])  # the commit that passed CI
        self.assertTrue(all(p[3] == 'Bearer secret-key' for p in posts))
        self.assertIn('[api] live', self.messages)
        self.assertIn('[web] live', self.messages)

    def test_a_failed_build_fails_the_run_and_the_site_is_not_deployed(self):
        FAKE.statuses = ['build_in_progress', 'build_failed']

        with self.assertRaisesRegex(rd.DeployError, 'the build failed'):
            self.run_deploy()

        self.assertEqual(1, len([r for r in FAKE.requests if r[0] == 'POST']))

    def test_a_deploy_that_never_finishes_times_out(self):
        FAKE.statuses = ['build_in_progress']

        with self.assertRaisesRegex(rd.DeployError, 'still "build_in_progress"'):
            self.run_deploy(DEPLOY_TIMEOUT_SECONDS='0.2')

    def test_a_queued_deploy_is_found_by_its_commit(self):
        FAKE.create_status = 202

        self.run_deploy()

        self.assertIn('[api] queued by Render; waiting for it to start', self.messages)
        self.assertIn('[api] live', self.messages)

    def test_a_live_service_that_is_not_healthy_fails_the_run(self):
        FAKE.health = (200, '{"status":"DOWN"}')

        with self.assertRaisesRegex(rd.DeployError, 'not healthy'):
            self.run_deploy()

    def test_a_site_without_the_app_in_it_fails_the_run(self):
        FAKE.home = (200, '<h1>Not found</h1>')

        with self.assertRaisesRegex(rd.DeployError, 'web: .* is not healthy'):
            self.run_deploy()

    def test_missing_settings_are_named(self):
        env = {k: v for k, v in self.env.items() if k != 'RENDER_API_KEY'}

        with self.assertRaisesRegex(rd.DeployError, 'RENDER_API_KEY'):
            rd.run(env, log=self.messages.append)

    def test_a_wrong_key_is_reported_with_what_render_said(self):
        class Unauthorized(Handler):
            def do_POST(self):
                self.reply(401, '{"message":"Unauthorized"}')

        server = HTTPServer(('127.0.0.1', 0), Unauthorized)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            with self.assertRaisesRegex(rd.DeployError, '401'):
                self.run_deploy(RENDER_API_URL=f'http://127.0.0.1:{server.server_port}/v1')
        finally:
            server.shutdown()
            server.server_close()


if __name__ == '__main__':
    unittest.main()
