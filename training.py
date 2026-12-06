from pathlib import Path
from html import escape
from forms import controls, hidden, number, options


def setup(db):
    db.executescript('''
        CREATE TABLE IF NOT EXISTS exercises(name TEXT PRIMARY KEY, area TEXT, gear TEXT, kind TEXT, posture TEXT, steps TEXT, mistakes TEXT);
        CREATE TABLE IF NOT EXISTS workouts(id INTEGER PRIMARY KEY, day TEXT, name TEXT REFERENCES exercises, minutes REAL);
        CREATE TABLE IF NOT EXISTS sets(workout INTEGER REFERENCES workouts ON DELETE CASCADE, seq INTEGER, reps INTEGER, kg REAL, PRIMARY KEY(workout,seq));''')
    lines = Path(__file__).with_name('exercises.tsv').read_text(encoding='utf8').splitlines()
    db.executemany('INSERT OR IGNORE INTO exercises VALUES(?,?,?,?,?,?,?)',(line.split('\t') for line in lines))


def library(db, day, p):
    q,area,gear = (p.get(k,[''])[0] for k in ('q','area','gear'))
    rows = db.execute('SELECT rowid,* FROM exercises ORDER BY rowid').fetchall()
    html = f'<section><h1>动作库</h1><form>{hidden(day)}<label>动作名称<input name="q" value="{escape(q)}"></label>'
    for key,label,selected in [('area','部位',area),('gear','器械',gear)]:
        html += f'<label>{label}<select name="{key}"><option value="">全部</option>{options(sorted(set(r[key] for r in rows)),selected)}</select></label>'
    html += '<button>查找动作</button></form></section>'
    found = False
    for r in rows:
        if q not in r['name'] or area and r['area']!=area or gear and r['gear']!=gear:
            continue
        found = True
        html += f'<section><small>{r["area"]} / {r["gear"]}</small><details><summary>{r["name"]}</summary><dl>'
        for title,key in [('起始姿势','posture'),('动作步骤','steps'),('常见错误','mistakes')]:
            html += f'<dt><b>{title}</b></dt><dd>{r[key]}</dd>'
        html += f'</dl><a class="action" href="/training?day={day}&amp;exercise={r["rowid"]}">记入训练</a></details></section>'
    return html if found else html+'<p>未找到匹配动作</p>'


def summary(db, day):
    html = f'<section><h2>训练日志</h2><a class="action" href="/library?day={day}">＋ 添加训练</a>'
    rows = db.execute('SELECT * FROM workouts WHERE day=? ORDER BY id',(day,)).fetchall()
    for r in rows:
        items = db.execute('SELECT * FROM sets WHERE workout=? ORDER BY seq',(r['id'],))
        desc = f'{r["minutes"]:g} 分钟' if r['minutes'] else ' / '.join(f'{s["reps"]} 次'+(f' × {s["kg"]:g} kg' if s['kg'] is not None else '') for s in items)
        html += f'<div class="row"><strong>{r["name"]}</strong>{desc}{controls("training",day,r["id"])}</div>'
    return html+('' if rows else '<p>尚未记录训练</p>')+'</section>'


def form(db, day, p):
    key = p.get('id',[''])[0]
    if key:
        r = db.execute('SELECT e.rowid,e.*,w.minutes FROM workouts w JOIN exercises e USING(name) WHERE w.id=? AND w.day=?',(key,day)).fetchone()
    else:
        r = db.execute('SELECT rowid,*,NULL AS minutes FROM exercises WHERE rowid=?',(p['exercise'][0],)).fetchone()
    if not r:
        raise ValueError('动作不存在')
    html = f'<section><small>{day} / {r["kind"]}</small><h1>{r["name"]}</h1><form method="post" action="/training/save">{hidden(day,key)}<input type="hidden" name="exercise" value="{r["rowid"]}">'
    if r['kind']=='有氧':
        html += f'<label>时长（分钟）<input type="number" min="0.1" step="any" required name="minutes" value="{r["minutes"] or ""}"></label>'
    else:
        rows = db.execute('SELECT reps,kg FROM sets WHERE workout=? ORDER BY seq',(key,)).fetchall()
        html += '<div id="groups">'
        for reps,kg in rows or [('',None)]:
            html += f'<div class="sets"><label>次数<input type="number" min="1" required name="reps" value="{reps}"></label><label>重量 kg（选填）<input type="number" min="0" step="any" name="kg" value="{kg if kg is not None else ""}"></label><button type="button" onclick="if(groups.children.length>1)this.parentNode.remove()">移除组</button></div>'
        html += '</div><button type="button" onclick="let g=groups.firstElementChild.cloneNode(true);g.querySelectorAll(\'input\').forEach(i=>i.value=\'\');groups.append(g)">＋ 一组</button> '
    return html+'<button>保存训练</button></form></section>'


def save(db, day, p):
    r = db.execute('SELECT * FROM exercises WHERE rowid=?',(p['exercise'][0],)).fetchone()
    if not r:
        raise ValueError('动作不存在')
    minutes = None
    sets = []
    if r['kind']=='有氧':
        minutes = number(p['minutes'][0])
        if minutes<=0:
            raise ValueError('时长须大于零')
    else:
        if len(p['reps']) != len(p['kg']):
            raise ValueError('组数不匹配')
        for i,(rep,kg) in enumerate(zip(p['reps'],p['kg'])):
            reps = int(rep)
            if not 1<=reps<=100000:
                raise ValueError('次数超出范围')
            sets.append((i,reps,number(kg) if kg else None))
    key = p['id'][0]
    if key:
        changed = db.execute('UPDATE workouts SET name=?,minutes=? WHERE id=? AND day=?',(r['name'],minutes,key,day))
        if changed.rowcount!=1:
            raise ValueError('训练记录不存在')
        db.execute('DELETE FROM sets WHERE workout=?',(key,))
    else:
        key = db.execute('INSERT INTO workouts(day,name,minutes) VALUES(?,?,?)',(day,r['name'],minutes)).lastrowid
    db.executemany('INSERT INTO sets VALUES(?,?,?,?)',((key,)+s for s in sets))


def delete(db, day, p):
    db.execute('DELETE FROM workouts WHERE day=? AND id=?',(day,p['id'][0]))


pages = {'/training':form,'/library':library}
actions = {'/training/save':save,'/training/delete':delete}
