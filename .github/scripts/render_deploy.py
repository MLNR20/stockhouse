#!/usr/bin/env python3
"""Deploys one Git commit to the Render services and waits until it is live.

The API goes first, because starting it applies the database migrations; the client follows only once the API is
up. Afterwards the health endpoint and the client's home page are called, so a deploy that went "live" but does not
answer still fails the run.

Settings come from the environment:
  RENDER_API_KEY              a Render API key
  RENDER_API_SERVICE_ID       the stockwise-api service (srv-...)
  RENDER_WEB_SERVICE_ID       the stockwise-web service (srv-...)
  COMMIT_SHA                  the commit to deploy: the one that passed CI
  RENDER_API_URL              optional, https://api.render.com/v1
  POLL_SECONDS, DEPLOY_TIMEOUT_SECONDS, SMOKE_TIMEOUT_SECONDS   optional timings
"""
import json
import os
import sys
import time
import urllib.error
import urllib.request

# Statuses from Render's API (https://api-docs.render.com/reference/retrieve-deploy).
FAILED = {
    'build_failed': 'the build failed',
    'update_failed': 'the new version did not start',
    'pre_deploy_failed': 'the pre-deploy command failed',
    'canceled': 'it was cancelled',
    'deactivated': 'a newer deploy replaced it',
}


class DeployError(Exception):
    pass


class Render:
    def __init__(self, base, token, log=print):
        self.base = base.rstrip('/')
        self.token = token
        self.log = log

    def call(self, method, path, body=None, tries=4):
        """Returns (status, parsed JSON or None). Network errors, 429 and 5xx are retried."""
        data = None if body is None else json.dumps(body).encode()
        for attempt in range(1, tries + 1):
            request = urllib.request.Request(self.base + path, data=data, method=method, headers={
                'Authorization': 'Bearer ' + self.token,
                'Accept': 'application/json',
                'Content-Type': 'application/json',
                'User-Agent': 'stockwise-deploy',
            })
            try:
                with urllib.request.urlopen(request, timeout=30) as response:
                    text = response.read().decode()
                    return response.status, json.loads(text) if text else None
            except urllib.error.HTTPError as e:
                if e.code not in (429, 500, 502, 503, 504) or attempt == tries:
                    detail = e.read().decode(errors='replace')[:300]
                    raise DeployError(f'{method} {path} answered {e.code}: {detail}') from None
            except (urllib.error.URLError, TimeoutError) as e:
                if attempt == tries:
                    raise DeployError(f'{method} {path} failed: {e}') from None
            time.sleep(2 * attempt)


def deploy(render, label, service_id, commit, poll, timeout):
    """Starts a deploy of the commit and waits for it. Returns the service's public URL."""
    render.log(f'[{label}] deploying {commit[:7]}')
    status, deploy_ = render.call('POST', f'/services/{service_id}/deploys',
                                  {'clearCache': 'do_not_clear', 'commitId': commit})
    deadline = time.monotonic() + timeout
    if status == 201 and deploy_ and deploy_.get('id'):
        deploy_id = deploy_['id']
    else:
        # 202: Render queued it and gave no id, so find the deploy of this commit once it shows up.
        render.log(f'[{label}] queued by Render; waiting for it to start')
        deploy_id = find_deploy(render, service_id, commit, poll, deadline)

    last = None
    while True:
        _, current = render.call('GET', f'/services/{service_id}/deploys/{deploy_id}')
        state = (current or {}).get('status')
        if state != last:
            render.log(f'[{label}] {state}')
            last = state
        if state == 'live':
            break
        if state in FAILED:
            raise DeployError(f'{label}: deploy {deploy_id} stopped, {FAILED[state]} (status {state})')
        if time.monotonic() > deadline:
            raise DeployError(f'{label}: deploy {deploy_id} was still "{state}" after {int(timeout)} seconds')
        time.sleep(poll)

    _, service = render.call('GET', f'/services/{service_id}')
    url = ((service or {}).get('serviceDetails') or {}).get('url')
    if not url:
        raise DeployError(f'{label}: Render gave no public URL for the service')
    return url


def find_deploy(render, service_id, commit, poll, deadline):
    while True:
        _, listed = render.call('GET', f'/services/{service_id}/deploys?limit=10')
        for item in listed or []:
            found = item.get('deploy', item)
            if (found.get('commit') or {}).get('id') == commit:
                return found['id']
        if time.monotonic() > deadline:
            raise DeployError(f'no deploy of {commit[:7]} appeared on service {service_id}')
        time.sleep(poll)


def fetch(url, timeout=20):
    request = urllib.request.Request(url, headers={'User-Agent': 'stockwise-deploy'})
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return response.status, response.read().decode(errors='replace')


def smoke_test(label, url, check, poll, timeout, log=print):
    """Calls the URL until `check(status, body)` is true: a free service can take a while to wake up."""
    deadline = time.monotonic() + timeout
    problem = ''
    while True:
        try:
            status, body = fetch(url)
            if check(status, body):
                log(f'[{label}] {url} answered {status}')
                return
            problem = f'answered {status}: {body[:120]!r}'
        except (urllib.error.URLError, TimeoutError) as e:
            problem = str(getattr(e, 'reason', e))
        if time.monotonic() > deadline:
            raise DeployError(f'{label}: {url} is not healthy ({problem})')
        time.sleep(poll)


def run(env, log=print):
    missing = [k for k in ('RENDER_API_KEY', 'RENDER_API_SERVICE_ID', 'RENDER_WEB_SERVICE_ID', 'COMMIT_SHA')
               if not env.get(k)]
    if missing:
        raise DeployError('missing settings: ' + ', '.join(missing) + '. See "Deploy to Render" in the README.')
    render = Render(env.get('RENDER_API_URL', 'https://api.render.com/v1'), env['RENDER_API_KEY'], log)
    commit = env['COMMIT_SHA']
    poll = float(env.get('POLL_SECONDS', 10))
    timeout = float(env.get('DEPLOY_TIMEOUT_SECONDS', 1500))
    smoke = float(env.get('SMOKE_TIMEOUT_SECONDS', 180))

    api_url = deploy(render, 'api', env['RENDER_API_SERVICE_ID'], commit, poll, timeout)
    smoke_test('api', api_url.rstrip('/') + '/actuator/health',
               lambda status, body: status == 200 and '"UP"' in body.replace(' ', ''), poll, smoke, log)
    web_url = deploy(render, 'web', env['RENDER_WEB_SERVICE_ID'], commit, poll, timeout)
    smoke_test('web', web_url, lambda status, body: status == 200 and 'id="root"' in body, poll, smoke, log)
    return api_url, web_url


def main():
    try:
        api_url, web_url = run(os.environ)
    except DeployError as e:
        print(f'::error title=Deploy failed::{e}')
        return 1
    summary = os.environ.get('GITHUB_STEP_SUMMARY')
    if summary:
        with open(summary, 'a', encoding='utf-8') as f:
            f.write(f'### Deployed {os.environ["COMMIT_SHA"][:7]}\n\n- Site: {web_url}\n- API: {api_url}\n')
    return 0


if __name__ == '__main__':
    sys.exit(main())
