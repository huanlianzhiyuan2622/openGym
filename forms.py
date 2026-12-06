from html import escape
from math import isfinite


def number(value, maximum=1000000):
    n = float(value)
    if not isfinite(n) or not 0 <= n <= maximum:
        raise ValueError('数值超出范围')
    return n


def hidden(day, key=''):
    return f'<input type="hidden" name="day" value="{day}"><input type="hidden" name="id" value="{escape(str(key), quote=True)}">'


def controls(kind, day, key):
    return f'<a class="action" href="/{kind}?day={day}&amp;id={key}">编辑</a><form method="post" action="/{kind}/delete">{hidden(day,key)}<button>删除</button></form>'


def options(values, selected):
    return ''.join(f'<option {"selected" if v == selected else ""}>{v}</option>' for v in values)
