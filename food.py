from html import escape
from forms import controls, hidden, number, options

MEALS = ('早餐', '午餐', '晚餐', '加餐')


def setup(db):
    db.execute('''CREATE TABLE IF NOT EXISTS foods(
        id INTEGER PRIMARY KEY, day TEXT, meal TEXT, name TEXT, portion TEXT,
        grams REAL, density REAL, kcal REAL NOT NULL)''')


def summary(db, day):
    rows = db.execute('SELECT * FROM foods WHERE day=? ORDER BY id', (day,)).fetchall()
    total = f'{sum(r["kcal"] for r in rows):g} kcal' if rows else '尚未记录'
    html = f'<section><h2>饮食摄入</h2><div class="metric">{total}</div><a class="action" href="/food?day={day}">＋ 记录饮食</a>'
    for meal in MEALS:
        items = [r for r in rows if r['meal'] == meal]
        if items:
            html += f'<h3>{meal} · {sum(r["kcal"] for r in items):g} kcal</h3>'
        for r in items:
            portion = r["portion"] or (f'{r["grams"]:g} 克' if r["grams"] is not None else '')
            html += f'<div class="row"><strong>{escape(r["name"])} {escape(portion)}</strong>{r["kcal"]:g} kcal{controls("food",day,r["id"])}</div>'
    return html + '</section>'


def form(db, day, p):
    key = p.get('id', [''])[0]
    r = dict(db.execute('SELECT * FROM foods WHERE day=? AND id=?',(day,key)).fetchone() or {})
    if key and not r:
        raise ValueError('记录不存在')
    mode = '按克换算' if r.get('grams') is not None else '整份热量'
    def field(label, name, numeric=False):
        value = r.get(name)
        attr = 'type="number" min="0" max="1000000" step="any"' if numeric else 'maxlength="100"'
        return f'<label>{label}<input name="{name}" {attr} value="{escape(str(value)) if value is not None else ""}"></label>'
    return f'''<section><h1>记录饮食</h1><p>{day}</p><form method="post" action="/food/save">{hidden(day,key)}
    <label>餐次<select name="meal">{options(MEALS,r.get("meal"))}</select></label>{field("食物名称","name")}{field("份量描述（如一碗）","portion")}
    <label>计算方式<select id="mode" name="mode">{options(("整份热量","按克换算"),mode)}</select></label>
    <div id="direct">{field("整份热量（kcal）","kcal",True)}</div><div id="weight">{field("重量（克）","grams",True)}{field("每 100 克热量（kcal）","density",True)}</div><button>保存饮食</button></form></section>
    <script>function toggle(){{direct.hidden=mode.selectedIndex===1;weight.hidden=!direct.hidden}}mode.onchange=toggle;toggle()</script>'''


def save(db, day, p):
    name = p['name'][0].strip()
    meal = p['meal'][0]
    portion = p['portion'][0].strip()
    if not name or len(name)>100 or meal not in MEALS:
        raise ValueError('请填写食物名称并选择餐次')
    grams = density = None
    if p['mode'][0] == '按克换算':
        grams, density = number(p['grams'][0]), number(p['density'][0])
        kcal = round(grams*density/100, 3)
    else:
        kcal = number(p['kcal'][0])
    values = (meal,name,portion,grams,density,kcal,day)
    if p['id'][0]:
        db.execute('UPDATE foods SET meal=?,name=?,portion=?,grams=?,density=?,kcal=? WHERE day=? AND id=?',values+(p['id'][0],))
    else:
        db.execute('INSERT INTO foods(meal,name,portion,grams,density,kcal,day) VALUES(?,?,?,?,?,?,?)',values)


def delete(db, day, p):
    db.execute('DELETE FROM foods WHERE day=? AND id=?',(day,p['id'][0]))


pages = {'/food':form}
actions = {'/food/save':save,'/food/delete':delete}
