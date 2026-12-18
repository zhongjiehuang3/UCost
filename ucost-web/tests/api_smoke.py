#!/usr/bin/env python3
"""Run against an isolated UCost test context; prints disposable usernames for cleanup."""

import http.client, json, os, secrets, uuid
from urllib.parse import urlparse

base = urlparse(os.environ.get('UCOST_TEST_URL', 'http://127.0.0.1:8080/ucost-preview'))
origin = 'https://ucost.zhongjiehuang.com'
suffix = secrets.token_hex(6)
users = ['testa' + suffix, 'testb' + suffix]
password = 'Uc' + secrets.token_urlsafe(18)
print('TEMP_USERS ' + ','.join(users), flush=True)


class Client:
    def __init__(self):
        self.cookie = None
        self.csrf = None
        self.generation = None

    def request(self, path, data=None, csrf=True, override_origin=origin):
        if path == 'data' and data is not None:
            data = {**data, 'operationId': data.get('operationId', str(uuid.uuid4()))}
        c = (http.client.HTTPSConnection if base.scheme == 'https' else http.client.HTTPConnection)(
            base.hostname, base.port, timeout=20
        )
        headers = {}
        if self.cookie:
            headers['Cookie'] = self.cookie
        if self.generation:
            headers['X-UCost-User-Generation'] = self.generation
        if data is not None:
            headers.update({'Content-Type': 'application/json', 'Origin': override_origin})
            if csrf:
                headers['X-CSRF-Token'] = self.csrf
            body = json.dumps(data).encode()
        else:
            body = None
        c.request('POST' if data is not None else 'GET', base.path + '/api/' + path, body, headers)
        r = c.getresponse()
        raw = r.read()
        cookie = r.getheader('Set-Cookie')
        if cookie:
            self.cookie = cookie.split(';', 1)[0]
        try:
            result = json.loads(raw)
        except Exception:
            raise AssertionError(f'{path}: HTTP {r.status} returned {raw[:200]!r}')
        return r.status, result

    def session(self):
        status, d = self.request('session')
        assert status == 200, (status, d)
        self.csrf = d['csrf']
        return d

    def probe_interval(self):
        c = (http.client.HTTPSConnection if base.scheme == 'https' else http.client.HTTPConnection)(
            base.hostname, base.port, timeout=20
        )
        c.request('GET', base.path + '/_test_session', headers={'Cookie': self.cookie})
        r = c.getresponse()
        return r.status, r.read().decode()

    def login(self, user, pwd=password):
        status, d = self.request('login', {'username': user, 'password': pwd})
        assert status == 200, (status, d)
        self.csrf = d['csrf']
        self.generation = d['userRef']['generation']
        if os.environ.get('UCOST_INTERVAL_PROBE') == '1':
            assert self.probe_interval() == (200, '600')


A, B, C = Client(), Client(), Client()
try:
    for c in (A, B, C):
        c.session()
    if os.environ.get('UCOST_INTERVAL_PROBE') == '1':
        assert A.probe_interval() == (200, '600')
    assert A.request('register', {'username': users[0], 'password': password}, csrf=False)[0] == 403
    assert (
        A.request(
            'register',
            {'username': users[0], 'password': password},
            override_origin='https://evil.invalid',
        )[0]
        == 403
    )
    for c, u in ((A, users[0]), (B, users[1])):
        code, result = c.request('register', {'username': u, 'password': password})
        assert code == 201, (code, result)
        c.login(u)
    assert B.request('data')[1]['data'] is None
    payload = {
        'meta': {'company': '测试公司'},
        'products': [],
        'materials': [],
        'labor': [],
        'extras': [],
        'pools': [],
    }
    code, result = A.request('data', {'revision': 0, 'data': payload})
    assert code == 200 and result['revision'] == 1, (code, result)
    assert B.request('data')[1]['data'] is None
    assert A.request('data')[1]['data'] == payload
    assert A.request('data', {'revision': 0, 'data': payload})[0] == 409
    C.login(users[0])
    assert C.request('data')[1]['revision'] == 1
    assert A.request('data', {'revision': 1, 'data': payload})[1]['revision'] == 2
    assert C.request('data', {'revision': 1, 'data': payload})[0] == 409
    newpass = 'New' + secrets.token_urlsafe(18)
    assert A.request('password', {'currentPassword': password, 'newPassword': newpass})[0] == 200
    assert C.request('data')[0] == 401
    A.session()
    assert A.request('login', {'username': users[0], 'password': password})[0] == 401
    A.login(users[0], newpass)
    assert A.request('data')[1]['revision'] == 2
    assert A.request('logout', {})[0] == 200
    assert A.request('data')[0] == 401
    A.session()
    A.login(users[0], newpass)
    old_cookie = A.cookie
    assert (
        A.request('cookie/disable', {}, csrf=False, override_origin='https://evil.invalid')[0]
        == 403
    )
    assert A.request('cookie/disable', {}, csrf=False)[0] == 200
    A.cookie = old_cookie
    assert A.request('data')[0] == 401
    print(
        'PASS: cookie revocation, CSRF, registration, login, isolation, save/load, version conflicts, password revocation, logout',
        flush=True,
    )
except Exception:
    import traceback

    traceback.print_exc()
    raise
