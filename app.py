import argparse
import importlib
import sqlite3
from contextlib import closing
from datetime import date
from html import escape
from pathlib import Path
from urllib.parse import parse_qs, urlsplit
from wsgiref.simple_server import make_server

ROOT = Path(__file__).resolve().parent
DATABASE = ROOT / 'data/opengym.db'
modules = [importlib.import_module(name) for name in ('food', 'training', 'history')
           if (ROOT / (name + '.py')).exists()]
pages = {}
actions = {}
for module in modules:
    pages.update(module.pages)
    actions.update(module.actions)


def setup():
    DATABASE.parent.mkdir(parents=True, exist_ok=True)
    with closing(sqlite3.connect(DATABASE)) as db:
        db.execute('CREATE TABLE IF NOT EXISTS checkins(day TEXT PRIMARY KEY)')
        for module in modules:
            module.setup(db)
        db.commit()


def application(env, respond):
    path = env['PATH_INFO']
    status = '200 OK'
    headers = [('Content-Type', 'text/html; charset=utf-8')]
    try:
        method = env['REQUEST_METHOD']
        if method == 'POST':
            if urlsplit(env.get('HTTP_ORIGIN', '')).netloc not in ('', env.get('HTTP_HOST')):
                raise ValueError('来源无效')
            size = int(env.get('CONTENT_LENGTH') or 0)
            if not 0 < size <= 100000:
                raise ValueError('表单大小无效')
            raw = env['wsgi.input'].read(size).decode()
        else:
            raw = env.get('QUERY_STRING', '')
        p = parse_qs(raw, keep_blank_values=True)
        day = date.fromisoformat(p.get('day', [date.today().isoformat()])[0]).isoformat()
        with closing(sqlite3.connect(DATABASE)) as db, db:
            db.row_factory = sqlite3.Row
            db.execute('PRAGMA foreign_keys=ON')
            if method == 'POST':
                if path == '/check':
                    if p['value'][0] == '1':
                        db.execute('INSERT OR IGNORE INTO checkins VALUES (?)', (day,))
                    else:
                        db.execute('DELETE FROM checkins WHERE day=?', (day,))
                elif path in actions:
                    actions[path](db, day, p)
                else:
                    raise ValueError('未知操作')
                status = '303 See Other'
                headers.append(('Location', '/?day=' + day))
                body = ''
            elif path == '/style.css':
                headers = [('Content-Type', 'text/css; charset=utf-8')]
                body = (ROOT / 'style.css').read_text(encoding='utf8')
            elif path == '/':
                checked = db.execute('SELECT 1 FROM checkins WHERE day=?', (day,)).fetchone()
                content = f'<header><small>每日记录</small><h1>{day[5:7]} 月 {day[8:]} 日</h1><form method="post" action="/check?"><input type="hidden" name="day" value="{day}"><button name="value" value="{0 if checked else 1}">{"已打卡 · 撤销" if checked else "签到打卡"}</button></form></header>'
                for module in modules:
                    if hasattr(module, 'summary'):
                        content += module.summary(db, day)
                body = layout(content, day)
            elif path in pages:
                body = layout(pages[path](db, day, p), day)
            else:
                status, body = '404 Not Found', '页面不存在'
    except (ValueError, KeyError, IndexError, OverflowError) as error:
        status, body = '400 Bad Request', layout('<h1>请检查输入</h1><p>' + escape(str(error)) + '</p><button onclick="history.back()">返回修改</button>', date.today().isoformat())
    respond(status, headers)
    return [body.encode()]


def layout(content, day):
    return f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>OpenGym · 训练手记</title><link rel="stylesheet" href="/style.css"><body><main><div class="brand"><b>OpenGym</b> / 训练手记</div><nav><a href="/">今日</a><a href="/history?day={day}">日历</a><a href="/library?day={day}">动作库</a></nav>{content}</main><script>if(!location.search && ['/', '/history','/library'].includes(location.pathname)){{let d=new Date();d.setMinutes(d.getMinutes()-d.getTimezoneOffset());location.replace('?day='+d.toISOString().slice(0,10))}}</script></body></html>'''


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--host', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8000)
    args = parser.parse_args()
    setup()
    with make_server(args.host, args.port, application) as server:
        print('OpenGym http://%s:%d' % server.server_address, flush=True)
        server.serve_forever()
