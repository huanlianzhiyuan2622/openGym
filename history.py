import calendar
from datetime import date, timedelta


def setup(db):
    pass


def history(db, day, p):
    selected = date.fromisoformat(day)
    first = selected.replace(day=1)
    last = first.replace(day=calendar.monthrange(first.year,first.month)[1])
    monday = selected-timedelta(days=selected.weekday())
    sunday = monday+timedelta(days=6)
    lower,upper = min(first,monday).isoformat(),max(last,sunday).isoformat()
    checked = {r[0] for r in db.execute('SELECT day FROM checkins WHERE day BETWEEN ? AND ?',(lower,upper))}
    trained = {r[0] for r in db.execute('SELECT DISTINCT day FROM workouts WHERE day BETWEEN ? AND ?',(lower,upper))}
    calories = dict(db.execute('SELECT day,sum(kcal) FROM foods WHERE day BETWEEN ? AND ? GROUP BY day',(lower,upper)))
    html = f'<section><h1>历史日历</h1><div class="row"><strong>{first:%Y 年 %m 月}</strong><a class="action" href="?day={first-timedelta(days=1)}">上月</a><a class="action" href="?day={last+timedelta(days=1)}">下月</a></div><div class="grid">'
    html += ''.join(f'<b>{w}</b>' for w in '一二三四五六日')+'<span></span>'*first.weekday()
    for n in range(1,last.day+1):
        d = first.replace(day=n).isoformat()
        html += f'<a class="{"selected" if d==day else ""}" href="?day={d}">{n}{"✓" if d in checked else ""}</a>'
    html += f'</div><a class="action" href="/?day={day}">查看或补录 {day} 的日志 →</a></section>'
    week = [(monday+timedelta(days=i)).isoformat() for i in range(7)]
    html += f'<section><small>{monday} — {sunday}</small><h2>每周统计</h2><p>签到 {len(checked.intersection(week))} 天 · 训练 {len(trained.intersection(week))} 天</p>'
    for d in week:
        energy = f'{calories[d]:g} kcal' if d in calories else '未记录'
        html += f'<div class="row"><strong>{d[5:]}</strong>{energy}</div>'
    return html+'</section>'


pages = {'/history':history}
actions = {}
