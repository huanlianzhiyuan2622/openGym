function mountCourses(root) {
  const labels = {
    EARLY: '等待开抢', CLOSED: '已截止', CANCELLED: '已取消', FULL: '已抢光',
    PENDING: '处理中', CONFIRMED: '已预约', FAILED: '抢课失败', WITHDRAWN: '已退课',
    UNAVAILABLE: '库存同步中', OPEN: '立即抢课'
  };
  const date = new Intl.DateTimeFormat('zh-CN', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
  });
  root.innerHTML = `<details>
    <summary>团课抢课 <small>查看场次与我的预约</small></summary>
    <div class="course-tools">
      <button data-mode="all">全部场次</button>
      <button data-mode="mine">我的预约</button>
      <button data-mode="publish" hidden>发布课程</button>
      <button data-refresh class="secondary-button">刷新</button>
    </div>
    <small>以下时间均为北京时间</small>
    <p role="status"></p>
    <div class="course-grid"></div>
    <form hidden>
      <label>课程名称<input name="name" required maxlength="80"></label>
      <label>教练<input name="coach" required maxlength="80"></label>
      <label>地点<input name="location" required maxlength="120"></label>
      <label>名额<input name="capacity" type="number" min="1" max="2147483647" required></label>
      <label>开抢时间<input name="opens" type="datetime-local" required></label>
      <label>上课时间<input name="starts" type="datetime-local" required></label>
      <label>结束时间<input name="ends" type="datetime-local" required></label>
      <button>确认发布</button>
    </form>
  </details>`;

  const panel = root.querySelector('details');
  const grid = root.querySelector('.course-grid');
  const notice = root.querySelector('[role=status]');
  const form = root.querySelector('form');
  let mode = 'all';
  let offset = 0;
  let busy = false;
  let cards = [];
  let admin = false;
  let refreshed = 0;

  async function api(path, post = false, body) {
    const response = await fetch('/api/' + path, {
      method: post ? 'POST' : 'GET',
      headers: body ? {'Content-Type': 'application/json'} : {},
      body: JSON.stringify(body)
    });
    if (response.status === 401) location.replace(loginPage());
    if (response.status === 400) throw Error('请检查课程信息、人数和时间顺序。');
    if (response.status === 403) throw Error('当前账号没有管理权限。');
    if (response.status === 409) throw Error('场次已开始或已取消，请刷新。');
    if (!response.ok) throw Error('暂时无法确认结果，请刷新查看。');
    if (response.status !== 204) return response.json();
  }

  function state({course, booking, remaining}, now) {
    if (course.cancelled) return 'CANCELLED';
    if (booking && (mode === 'mine' || ['PENDING', 'CONFIRMED'].includes(booking.status))) {
      return booking.status;
    }
    if (now >= course.starts) return 'CLOSED';
    if (remaining < 0) return 'UNAVAILABLE';
    if (now < course.opens) return 'EARLY';
    return remaining ? 'OPEN' : 'FULL';
  }

  function countdown(ms) {
    const seconds = Math.ceil(ms / 1000);
    return [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60]
      .map(value => String(value).padStart(2, '0')).join(':');
  }

  function tick() {
    const now = Date.now() + offset;
    grid.querySelectorAll('article').forEach((node, i) => {
      const card = cards[i];
      const status = state(card, now);
      const action = node.querySelector('[data-grab]');
      action.textContent = labels[status];
      action.disabled = status !== 'OPEN' || busy;
      node.querySelector('strong').textContent = status === 'EARLY'
        ? '距开抢 ' + countdown(card.course.opens - now) : '';
      node.querySelectorAll('[data-close], [data-withdraw]').forEach(button => {
        button.hidden = now >= card.course.starts;
      });
    });
  }

  function render() {
    form.hidden = mode !== 'publish';
    root.querySelector('[data-mode=publish]').hidden = !admin;
    root.querySelectorAll('[data-mode]').forEach(button => {
      button.setAttribute('aria-pressed', button.dataset.mode === mode);
    });
    if (!form.hidden) {
      grid.innerHTML = '';
      return;
    }
    grid.innerHTML = cards.map(({course: c, booking, remaining}) => `
      <article>
        <h3>${esc(c.name)}</h3>
        <div>${esc(c.coach)} · ${esc(c.location)}</div>
        <div>${date.format(c.starts)} 至 ${date.format(c.ends)}</div>
        ${mode === 'all' && !c.cancelled ? `
          <small>${date.format(c.opens)} 开抢</small>
          <div>剩余名额 ${remaining < 0 ? '—' : remaining} / ${c.capacity}</div>
          <progress aria-label="剩余名额" max="${c.capacity}" value="${Math.max(0, remaining)}"></progress>` : ''}
        <strong></strong>
        <div class="course-tools">
          <button data-grab="${c.id}"></button>
          ${!c.cancelled && booking?.status === 'CONFIRMED'
            ? `<button class="secondary-button" data-withdraw="${esc(booking.ticket)}">退课</button>` : ''}
          ${admin && mode === 'all' && !c.cancelled
            ? `<button class="secondary-button" data-close="${c.id}">取消场次</button>` : ''}
        </div>
      </article>`).join('') || (mode === 'mine' ? '还没有预约记录' : '暂无团课场次');
    tick();
  }

  async function refresh() {
    const board = await api('courses');
    offset = board.now - Date.now();
    admin = board.admin;
    let next = board.courses;
    if (mode === 'mine') {
      const history = await api('course-bookings/mine');
      const pending = next.filter(card => card.booking?.status === 'PENDING');
      const ids = new Set(pending.map(card => card.course.id));
      next = pending.concat(history.filter(card => !ids.has(card.course.id)));
    }
    cards = next;
    refreshed = Date.now();
    render();
  }

  async function run(work) {
    if (busy) return;
    busy = true;
    try {
      await work();
    } catch (error) {
      notice.textContent = error.message;
    } finally {
      busy = false;
      tick();
    }
  }

  panel.ontoggle = () => {
    if (panel.open) run(refresh);
  };
  root.addEventListener('click', event => {
    const button = event.target.closest('button');
    if (!button || form.contains(button)) return;
    const {mode: tab, grab, withdraw, close} = button.dataset;
    run(async () => {
      notice.textContent = '';
      if (tab) mode = tab;
      if (grab) {
        const result = await api('courses/' + grab + '/grab', true);
        notice.textContent = labels[result.status];
        // 高峰期避免每次点击都重新查全部场次，仅预占成功者轮询编号。
        const card = cards.find(item => item.course.id === Number(grab));
        if (result.ticket) {
          card.booking = result;
          if (result.status === 'PENDING') card.remaining = Math.max(0, card.remaining - 1);
        }
        if (result.status === 'FULL') card.remaining = 0;
        if (result.status === 'CANCELLED') card.course.cancelled = true;
        if (result.status === 'UNAVAILABLE') card.remaining = -1;
        render();
        return;
      }
      if (withdraw && confirm('确认退课并释放名额？')) {
        await api('course-bookings/' + withdraw + '/cancel', true);
        notice.textContent = '已退课';
      }
      if (close && confirm('取消场次将使所有人的预约失效，确认取消？')) {
        await api('admin/courses/' + close + '/cancel', true);
        notice.textContent = '场次已取消';
      }
      await refresh();
    });
  });

  form.onsubmit = event => {
    event.preventDefault();
    run(async () => {
      const draft = Object.fromEntries(new FormData(form));
      draft.capacity = Number(draft.capacity);
      for (const key of ['opens', 'starts', 'ends']) {
        draft[key] = Date.parse(draft[key] + '+08:00');
      }
      await api('admin/courses', true, draft);
      form.reset();
      mode = 'all';
      notice.textContent = '课程已发布';
      await refresh();
    });
  };

  // 仅展开时刷新。倒计时只控制按钮，实际资格由 Redis 时间决定。
  const timer = setInterval(() => {
    if (!root.isConnected) return clearInterval(timer);
    if (!panel.open || document.hidden || mode === 'publish' || busy) return;
    tick();
    const pending = cards.find(card => card.booking?.status === 'PENDING');
    if (pending || Date.now() - refreshed > 15000) {
      run(async () => {
        if (pending) {
          let result;
          try {
            result = await api('course-bookings/' + pending.booking.ticket);
          } catch (error) {
            await refresh();
            throw error;
          }
          if (result.status === 'PENDING' && Date.now() - refreshed < 15000) return;
          notice.textContent = labels[result.status];
        }
        await refresh();
      });
    }
  }, 1000);
}
