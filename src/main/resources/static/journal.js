const params = new URLSearchParams(location.search);
function iso(d) {
  return [
    d.getFullYear(),
    String(d.getMonth() + 1).padStart(2, '0'),
    String(d.getDate()).padStart(2, '0')
  ].join('-');
}
const day = params.get('day') || iso(new Date());
const view = document.querySelector('#view');
function url(path, extra = {}) {
  return path + '?' + new URLSearchParams({day, ...extra});
}
const meals = ['早餐', '午餐', '晚餐', '加餐'];
function esc(v) {
  return String(v ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}
function options(list, current) {
  return list.map(v => `<option ${v === current ? 'selected' : ''}>${esc(v)}</option>`).join('');
}
function hidden(id = '') {
  return `<input type="hidden" name="day" value="${esc(day)}"><input type="hidden" name="id" value="${esc(id)}">`;
}
async function read(path) {
  const response = await fetch(url('/api/' + path));
  if (response.status === 401) {
    const error = new Error('登录已过期。');
    error.status = 401;
    throw error;
  }
  if (!response.ok) throw Error('读取失败，请检查日期并刷新页面。');
  return response.json();
}
function controls(type, id, back = '') {
  return `<a class="action" href="${url('/' + type, {id, back})}">编辑</a><form method="post" action="/${type}/delete">${hidden(id)}${back ? `<input type="hidden" name="back" value="${back}">` : ''}<button>删除</button></form>`;
}
function sum(rows) {
  return +rows.reduce((n, r) => n + r.kcal, 0).toFixed(3);
}

// 同一场计划训练的动作共用一张卡片，自由训练的动作各自显示。
function workoutLogs(workouts) {
  const groups = new Map();
  for (const workout of workouts) {
    const key = workout.session_id == null ? 'workout-' + workout.id : 'session-' + workout.session_id;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(workout);
  }
  return Array.from(groups.values(), rows => {
    const logs = rows
      .map(r => {
        const desc =
          r.minutes != null
            ? r.minutes + ' 分钟'
            : r.sets.map(s => s.reps + ' 次' + (s.kg == null ? '' : ' × ' + s.kg + ' kg')).join(' / ');
        return `<div class="journal-entry"><div><strong>${esc(r.name)}</strong><p>${esc(desc)}</p></div><div class="journal-entry-actions">${controls('training', r.id)}</div></div>`;
      })
      .join('');
    const first = rows[0];
    return first.session_id == null
      ? logs
      : `<div class="workout-session"><h3>${esc(first.plan_name)} · ${esc(first.day_label)}</h3>${logs}</div>`;
  }).join('');
}

function home() {
  return Promise.all([read('day'), read('planned-training')]).then(
    ([{foods, workouts, checked, statistics}, training]) => {
      const logs = workoutLogs(workouts);
      view.innerHTML = `<div class="journal-title journal-split">
      <div><h1>${day === iso(new Date()) ? '今日日志' : '每日日志'}</h1><p>${esc(day)}</p></div>
      <form method="post" action="/check">${hidden()}<button ${checked ? 'class="secondary-button"' : ''} name="value" value="${checked ? 0 : 1}">${checked ? '已签到 · 撤销' : '签到打卡'}</button></form>
    </div>
      ${dailyCard(statistics)}
      <section id="beginner-equipment-tip" class="beginner-card" aria-labelledby="beginner-equipment-title" hidden>
        <h2 id="beginner-equipment-title">这台器械怎么用？</h2>
        <p>拍下器械正面或铭牌，也可以用「腿举机」或「Leg Press」这样的名称查找动作。</p>
        <div class="form-actions"><a class="equipment-link" href="${esc(url('/training'))}#exercise-photo">查器械</a><button class="secondary-button" type="button">关闭提示</button></div>
      </section>
      ${training.plans.length ? '<section id="planned-training"></section>' : ''}
      <section aria-labelledby="home-training-title">
        <div class="journal-split"><h2 id="home-training-title">训练记录</h2><a class="journal-button" href="${esc(url('/training'))}">记录训练</a></div>
        ${logs || '<p class="journal-note">当天还没有训练记录。</p>'}
      </section>
      <section id="food-record">
        <div class="journal-split"><h2>饮食记录</h2>
          <button id="record-meal" type="button" aria-expanded="false" aria-controls="food-editor">记录饮食</button>
        </div>
        ${foods.length ? `<p class="journal-note">当天摄入 <strong>${sum(foods)} kcal</strong></p>` : ''}
        ${foodSavedMessage()}
        <div id="food-editor" hidden></div>${foodGroups(foods)}
        <a class="action" href="${esc(url('/food'))}">打开饮食页</a>
      </section>
      ${training.plans.length ? '' : '<section id="planned-training"></section>'}`;
      showPlannedTraining(document.querySelector('#planned-training'), training);
      const button = document.querySelector('#record-meal');
      const editor = document.querySelector('#food-editor');
      const toggleEditor = open => {
        if (open && !editor.firstChild) catalogForm(editor, foods, {}, '/');
        editor.hidden = !open;
        button.setAttribute('aria-expanded', open);
        button.textContent = open ? '收起饮食表单' : '记录饮食';
        if (open) editor.querySelector('#query').focus();
      };
      button.onclick = () => toggleEditor(editor.hidden);
      if (params.get('record') === '1') toggleEditor(true);
      scrollToFoodRecord();
    }
  );
}
function edited(rows) {
  const id = params.get('id');
  if (!id) return {};
  const row = rows.find(r => String(r.id) === id);
  if (!row) throw Error('记录不存在');
  return row;
}
function field(label, key, value, attrs = '') {
  return `<label>${label}<input name="${key}" value="${esc(value)}" ${attrs}></label>`;
}
const numeric = 'type="number" step="any" min="0" max="1000000"';
async function foodForm() {
  const {foods} = await read('day');
  const returnPath = params.get('back') === 'food' ? '/food' : '/';
  view.innerHTML = `<section id="food-record"><small>${esc(day)}</small><h1>编辑饮食</h1>
    <a class="action" href="${esc(url(returnPath))}#food-record">取消</a><div id="food-editor"></div></section>`;
  catalogForm(document.querySelector('#food-editor'), foods, edited(foods), returnPath);
}
async function foodView() {
  const {foods} = await read('day');
  view.innerHTML = `<div class="journal-title journal-split">
      <div><h1>饮食记录</h1><p>${esc(day)}</p></div>
      <a class="action" href="#food-day-log">当天记录</a>
    </div>
    <section id="food-record"><h2>记录饮食</h2>${foodSavedMessage()}<div id="food-editor"></div></section>
    <section id="food-day-log"><div class="journal-split"><h2>当天记录</h2>${foods.length ? `<strong>${sum(foods)} kcal</strong>` : ''}</div>${foodGroups(foods, 'food')}</section>`;
  const editor = document.querySelector('#food-editor');
  catalogForm(editor, foods, {}, '/food');
  if (params.get('record') === '1' || meals.includes(params.get('meal')))
    editor.querySelector('#query').focus();
  scrollToFoodRecord();
}
function foodGroups(foods, back = '') {
  return (
    meals
      .map(meal => {
        const items = foods.filter(row => row.meal === meal);
        if (!items.length) return '';
        const add =
          back === 'food'
            ? `<a class="action" href="${esc(url('/food', {meal}))}#food-record">＋ 添加到${meal}</a>`
            : '';
        return `<h3>${meal} · ${sum(items)} kcal</h3>${items
          .map(row => {
            const portion = row.portion || (row.grams != null ? row.grams + ' 克' : '');
            return `<div class="journal-entry"><div><strong>${esc(row.name)}</strong><p>${[esc(portion), row.kcal + ' kcal'].filter(Boolean).join(' · ')}</p></div><div class="journal-entry-actions">${controls('food', row.id, back)}</div></div>`;
          })
          .join('')}${add}`;
      })
      .join('') || '<p>当天还没有饮食记录</p>'
  );
}
function foodSavedMessage() {
  return params.get('saved') === '1' && params.get('record') !== '1'
    ? '<p role="status">饮食已保存。</p>'
    : '';
}
function scrollToFoodRecord() {
  if (location.hash === '#food-record' && document.activeElement?.id !== 'query') {
    document.querySelector('#food-record').scrollIntoView();
  }
}
const equipmentAliases = new Map([
  ['腿举机', ['Leg Press', '蹬腿机']],
  ['推胸机', ['Chest Press', '坐姿推胸机']],
  ['上斜推胸机', ['Incline Press', 'Incline Chest Press', '上斜胸推机']],
  ['胸托划船机', ['Chest Supported Row', 'Seated Row Machine', 'Machine Row', '胸靠划船机']],
  ['侧平举机', ['Lateral Raise Machine', '器械侧平举机']],
  ['二头弯举机', ['Biceps Curl', 'Bicep Curl Machine', 'Arm Curl', '肱二头肌弯举机']],
  ['三头下压机', ['Triceps Press', 'Tricep Press', 'Seated Dip Machine', '三头肌下压机']],
  ['臀推机', ['Hip Thrust', 'Glute Drive', 'Glute Bridge Machine', '臀桥机']],
  ['腿屈伸机', ['Leg Extension', '腿伸展机']],
  ['腿弯举机', ['Leg Curl', '屈腿机']],
  ['髋外展机', ['Hip Abductor', 'Hip Abduction', '大腿外展机']],
  ['髋内收机', ['Hip Adductor', 'Hip Adduction', '大腿内收机']],
  ['肩推机', ['Shoulder Press', '推肩机']],
  ['拉力器', ['Cable Machine', 'Functional Trainer', 'Cable Crossover', '龙门架', '绳索机']],
  ['史密斯机', ['Smith Machine', '史密斯架']],
  ['哈克深蹲机', ['Hack Squat', '哈克机']],
  ['蝴蝶机', ['Pec Deck', '夹胸反向飞鸟一体机']],
  ['辅助引体双杠机', ['辅助引体机', '引体向上辅助机']],
  ['坐姿提踵机', ['Seated Calf Raise']],
  ['站姿提踵机', ['Standing Calf Raise']],
  ['卷腹机', ['Ab Crunch', 'Abdominal Crunch', '腹肌训练机']],
  ['罗马椅', ['Roman Chair', 'Back Extension', '背伸凳']],
  ['跑步机', ['Treadmill']],
  ['单车', ['Stationary Bike', 'Exercise Bike', '健身单车']],
  ['椭圆机', ['Elliptical', 'Cross Trainer']],
  ['划船机', ['Rowing Machine', 'Rower']],
  ['登阶机', ['Stair Climber', 'StairMaster', 'Step Mill', 'StepMill', '爬楼机', '楼梯机']]
]);
const combinedEquipmentLabels = new Map([
  ['蝴蝶机', ['Pec Fly / Rear Delt', 'Pectoral Fly / Rear Deltoid']],
  ['辅助引体双杠机', ['Assisted Dip / Chin', 'Assist Dip / Chin', 'Assisted Chin / Dip', 'Dip / Chin Assist']]
]);
const exerciseAliases = new Map([
  ['高位下拉', ['高位下拉机', 'Lat Pulldown', 'Lat Pull Down']],
  ['坐姿划船', ['坐姿划船机', 'Seated Row']],
  ['坐姿腿弯举', ['Seated Leg Curl']],
  ['俯卧腿弯举', ['Lying Leg Curl', 'Prone Leg Curl']],
  ['史密斯深蹲', ['Smith Machine Squat', 'Smith Squat']],
  ['史密斯卧推', ['Smith Machine Bench Press', 'Smith Bench Press']],
  ['史密斯上斜卧推', ['Smith Machine Incline Bench Press', 'Incline Smith Press']],
  ['史密斯提踵', ['Smith Machine Calf Raise']],
  ['蝴蝶机夹胸', ['Pectoral Fly', 'Pec Fly', 'Butterfly']],
  ['蝴蝶机反向飞鸟', ['Rear Deltoid', 'Rear Delt Fly', 'Reverse Pec Deck', 'Reverse Machine Fly']],
  ['辅助引体向上', ['Assisted Pull-Up', 'Assisted Chin-Up']],
  ['辅助双杠臂屈伸', ['Assisted Dip']],
  ['腿举机提踵', ['Calf Press', 'Leg Press Calf Raise']],
  ['绳索直臂下拉', ['Straight-Arm Pulldown']],
  ['绳索锤式弯举', ['Cable Hammer Curl', 'Rope Hammer Curl']],
  ['跪姿绳索卷腹', ['Cable Crunch']],
  ['绳索后踢腿', ['Cable Kickback', 'Cable Glute Kickback']],
  ['绳索侧平举', ['Cable Lateral Raise', 'Low Pulley Lateral Raise']]
]);
function normalizeExerciseSearch(value) {
  return String(value ?? '')
    .normalize('NFKC')
    .replace(/[-/‐‑–—]+/g, ' ')
    .trim()
    .replace(/\s+/g, ' ')
    .toLowerCase();
}
function matchesExerciseSearch(row, query) {
  const terms = [
    row.name,
    row.gear,
    ...(equipmentAliases.get(row.gear) ?? []),
    ...(exerciseAliases.get(row.name) ?? [])
  ];
  // 搜索组合器械的完整铭牌名称时，才同时匹配它的两种动作。
  const combinedLabels = combinedEquipmentLabels.get(row.gear) ?? [];
  return (
    terms.some(term => normalizeExerciseSearch(term).includes(query)) ||
    combinedLabels.some(label => normalizeExerciseSearch(label) === query)
  );
}
function exerciseCard(row) {
  return `<article class="journal-exercise">
    <div class="journal-split"><div><h3>${esc(row.name)}</h3><p class="journal-note">${esc(row.area)} · ${esc(row.gear)}</p></div>
      <a class="action" href="${esc(url('/training', {exercise: row.id}))}" aria-label="记录${esc(row.name)}">记入训练</a></div>
    <details><summary>动作说明</summary><dl><dt>起始姿势</dt><dd>${esc(row.posture)}</dd><dt>动作步骤</dt><dd>${esc(row.steps)}</dd><dt>常见错误</dt><dd>${esc(row.mistakes)}</dd></dl></details>
  </article>`;
}
async function library() {
  const rows = await read('library');
  const filter = (key, label) =>
    `<label>${label}<select name="${key}"><option value="">全部</option>${options([...new Set(rows.map(r => r[key]))], params.get(key))}</select></label>`;
  const query = normalizeExerciseSearch(params.get('q'));
  const matches = rows.filter(
    row =>
      ['gear', 'area'].every(key => !params.get(key) || row[key] === params.get(key)) &&
      matchesExerciseSearch(row, query)
  );
  view.innerHTML = `<div class="journal-title journal-split"><h1>训练</h1><a class="action" href="${url('/plans')}">训练计划</a></div>
    <section id="courses"></section>
    <section class="journal-search" aria-labelledby="exercise-search-title">
      <h2 id="exercise-search-title">动作搜索</h2>
      <form><input type="hidden" name="day" value="${esc(day)}">
        ${field('动作或器械名称', 'q', params.get('q'), 'id="exercise-search" type="search" placeholder="如深蹲、腿举机"')}
        <div class="journal-form-grid">${filter('area', '部位')}${filter('gear', '器械')}</div>
        <button>查找动作</button>
        ${params.get('q') || params.get('area') || params.get('gear') ? `<a class="action" href="${url(location.pathname)}">清除筛选</a>` : ''}
      </form>
      ${exercisePhotoLookup()}
    </section>
    <section aria-labelledby="exercise-results-title">
      <div class="journal-split"><h2 id="exercise-results-title">动作库</h2><span class="journal-note">${matches.length} 个动作</span></div>
      ${
        matches.map(exerciseCard).join('') ||
        '<p class="journal-note">未找到匹配动作。试试其他名称，或清除筛选。</p>'
      }
    </section>`;
  if (location.hash === '#exercise-search') document.querySelector('#exercise-search').focus();
  bindExercisePhotoLookup(rows);
  mountCourses(document.querySelector('#courses'));
  if (location.hash === '#exercise-photo') document.querySelector('#exercise-photo summary').focus();
}
function profile(user) {
  view.innerHTML = `<div class="journal-title"><h1>个人主页</h1></div>
    <section id="achievement-wall" aria-labelledby="achievements-heading">
      <h2 id="achievements-heading">我的成就</h2>
      <p class="journal-note">正在加载成就…</p>
    </section>
    <section id="account" aria-labelledby="account-title">
      <h2 id="account-title">账号管理</h2>
      <div class="journal-split journal-account"><span>手机号</span><strong id="accountPhone"></strong></div>
      <form id="initialPassword" hidden>
        <label>设置登录密码<input id="newPassword" type="password" autocomplete="new-password" minlength="8" required aria-describedby="password-length"></label>
        <p id="password-length" class="journal-note">至少 8 个字符</p>
        <button>保存密码</button>
      </form>
      <button id="logout" class="secondary-button" type="button">退出登录</button>
      <p id="accountStatus" class="form-status" role="status"></p>
    </section>
    <section aria-labelledby="experience-settings-title">
      <h2 id="experience-settings-title">训练经验</h2>
      <form id="training-experience-settings">
        <label>你的训练经验<select required><option value="" disabled>请选择</option><option value="beginner">我是新手</option><option value="experienced">我有训练经验</option><option value="skipped">稍后设置</option></select></label>
        <button type="submit">保存训练经验</button>
        <p class="form-status" role="status"></p>
      </form>
    </section>`;
  bindAccountPanel(user);
  loadAchievementWall();
}
async function records() {
  const {checked, trained, energy} = await read('history');
  const checkins = new Set(checked);
  const workouts = new Set(trained);
  const energyByDay = new Map(energy.map(entry => [entry.day, entry.kcal]));
  const today = iso(new Date());
  const selected = new Date(day + 'T12:00:00');
  const monthDate = (n, shift = 0) => new Date(selected.getFullYear(), selected.getMonth() + shift, n, 12);
  const mondayOffset = date => (date.getDay() + 6) % 7;
  const daysInMonth = monthDate(0, 1).getDate();
  const week = Array.from({length: 7}, (_, i) =>
    iso(monthDate(selected.getDate() - mondayOffset(selected) + i))
  );
  const month = day.slice(0, 7);
  const activeDays = [...new Set([...checked, ...trained])].filter(d => d.startsWith(month)).length;
  const monthLabel = `${selected.getFullYear()} 年 ${selected.getMonth() + 1} 月`;
  const dayLabel = `${selected.getMonth() + 1} 月 ${selected.getDate()} 日`;
  const path = location.pathname;
  const marker = type => `<span class="records-mark records-mark--${type}" aria-hidden="true"></span>`;
  const dayStatus = d =>
    [checkins.has(d) ? '已签到' : '', workouts.has(d) ? '有训练记录' : ''].filter(Boolean).join(' · ') ||
    '无签到或训练记录';
  let cells = '<span aria-hidden="true"></span>'.repeat(mondayOffset(monthDate(1)));
  for (let n = 1; n <= daysInMonth; n++) {
    const d = iso(monthDate(n));
    cells += `<a class="records-date" href="${url(path, {day: d})}" ${d === day ? 'aria-current="true"' : ''}
        aria-label="${d}，${d === today ? '今天，' : ''}${dayStatus(d)}">
      <span class="records-date-number"${d === today ? ' data-today' : ''}>${n}</span>
      <span class="records-marks">${checkins.has(d) ? marker('checkin') : ''}${workouts.has(d) ? marker('training') : ''}</span>
    </a>`;
  }
  const monthLink = (shift, label) => {
    const first = iso(monthDate(1, shift));
    const target = first.slice(0, 7) === today.slice(0, 7) ? today : first;
    return `<a class="records-month-step" href="${url(path, {day: target})}" aria-label="${label}">
      <span class="records-chevron${shift < 0 ? ' records-chevron--back' : ''}" aria-hidden="true"></span>
    </a>`;
  };
  view.innerHTML = `<div class="records-page">
    <div class="records-heading">
      <h1>训练记录</h1>
      ${day === today ? '' : `<a class="action" href="${url(path, {day: today})}">回到今天</a>`}
    </div>
    <section class="records-calendar" aria-labelledby="records-month">
      <div class="records-month">
        ${monthLink(-1, '上个月')}
        <div><h2 id="records-month">${monthLabel}</h2><p>签到或训练共 ${activeDays} 天</p></div>
        ${monthLink(1, '下个月')}
      </div>
      <div class="records-grid">
        ${[...'一二三四五六日'].map(label => `<span class="records-weekday">${label}</span>`).join('')}
        ${cells}
      </div>
      <div class="records-legend">
        <span>${marker('checkin')} 签到</span>
        <span>${marker('training')} 训练</span>
      </div>
      <div class="records-selected">
        <div><h3>${dayLabel}${day === today ? ' · 今天' : ''}</h3><p>${dayStatus(day)}</p></div>
        <a class="records-log-link" href="${url('/')}">查看当天日志</a>
      </div>
    </section>
    <section class="records-week" aria-labelledby="records-week-title">
      <div class="records-week-heading">
        <h2 id="records-week-title">所选周统计</h2>
        <p>${week[0].slice(5)} 至 ${week[6].slice(5)}</p>
      </div>
      <dl class="records-week-totals">
        <div><dt>签到</dt><dd><strong>${week.filter(d => checkins.has(d)).length}</strong> 天</dd></div>
        <div><dt>训练</dt><dd><strong>${week.filter(d => workouts.has(d)).length}</strong> 天</dd></div>
      </dl>
      <details class="records-energy"${path === '/history' ? ' open' : ''}>
        <summary>本周饮食热量</summary>
        <dl>${week
          .map(d => {
            const kcal = energyByDay.get(d);
            return `<div><dt>${d.slice(5)}</dt><dd>${kcal == null ? '未记录' : +kcal.toFixed(3) + ' kcal'}</dd></div>`;
          })
          .join('')}</dl>
      </details>
    </section>
  </div>`;
}
async function planPage() {
  const {plans, library} = await read('plans');
  showPlanEditor(plans, library);
}

const durationInput = 'type="number" step="any" min="0.1" max="1000000" required';
function isTimed(exercise) {
  return exercise.kind === '有氧' || exercise.kind === '等长';
}
function strengthSetRow(set = {}) {
  return `<div class="sets">${field('次数', 'reps', set.reps, 'type="number" min="1" max="100000" required')}${field('重量 kg（选填）', 'kg', set.kg, numeric)}<button type="button" class="remove secondary-button">移除组</button></div>`;
}
function setupStrengthSets(sets, add) {
  const sync = () =>
    sets.querySelectorAll('.remove').forEach(button => {
      button.disabled = sets.children.length === 1;
    });
  add.onclick = () => {
    sets.insertAdjacentHTML('beforeend', strengthSetRow());
    sync();
    sets.lastElementChild.querySelector('input').focus();
  };
  sets.onclick = event => {
    if (!event.target.matches('.remove') || sets.children.length === 1) return;
    const row = event.target.parentElement;
    const next = row.nextElementSibling || row.previousElementSibling;
    row.remove();
    sync();
    next.querySelector('input').focus();
  };
  sync();
}

async function trainingForm() {
  const [journal, library] = await Promise.all([read('day'), read('library')]);
  const r = edited(journal.workouts);
  const exercise = library.find(e => (r.id ? e.name === r.name : String(e.id) === params.get('exercise')));
  if (!exercise) throw Error('动作不存在');
  const timed = isTimed(exercise);
  view.innerHTML = `<section><small>${esc(day)} / ${esc(exercise.kind)}</small><h1>${esc(exercise.name)}</h1><form method="post" action="/training/save">${hidden(r.id)}<input type="hidden" name="exercise" value="${exercise.id}">
    ${
      timed
        ? field('时长（分钟）', 'minutes', r.minutes, durationInput)
        : `<div id="sets">${(r.sets?.length ? r.sets : [{}]).map(strengthSetRow).join('')}</div><button type="button" id="add">添加一组</button>`
    } <button>保存训练</button></form></section>`;
  if (!timed) setupStrengthSets(document.querySelector('#sets'), document.querySelector('#add'));
}
const screens = {
  '/history': records,
  '/records': records,
  '/library': library,
  '/training': library,
  '/plans': planPage,
  '/food': foodView,
  '/profile': profile
};
const activeNav =
  {'/history': '/records', '/library': '/training', '/plans': '/training', '/home': '/'}[location.pathname] ||
  location.pathname;
document.querySelectorAll('.main-nav a').forEach(link => {
  if (link.getAttribute('href') === activeNav) {
    link.setAttribute('aria-current', activeNav === location.pathname ? 'page' : 'location');
  }
});
const isRecordForm =
  (location.pathname === '/food' && params.has('id')) ||
  (location.pathname === '/training' && Boolean(params.get('id') || params.get('exercise')));
authRequest('me')
  .then(async user => {
    let screen = screens[location.pathname] || home;
    if (location.pathname === '/training' && params.has('plan')) screen = plannedTrainingForm;
    else if (isRecordForm) screen = location.pathname === '/food' ? foodForm : trainingForm;
    const journalLanding = [home, library, foodView, profile].includes(screen);
    view.classList.toggle('journal-page', journalLanding);
    await screen(user);
    if (screen === home || screen === profile) showUnlocks();
    if (screen === home && ['#planned-training', '#home-training-title'].includes(location.hash)) {
      document.getElementById(location.hash.slice(1))?.scrollIntoView();
    }
    if (user?.id != null && typeof setupBeginnerGuide === 'function') {
      const prompt = document.querySelector('#training-experience-prompt');
      if (screen === home) view.querySelector('[aria-labelledby="home-training-title"]').after(prompt);
      setupBeginnerGuide(
        user,
        `${url('/training')}#exercise-search`,
        screen !== plannedTrainingForm && (!journalLanding || screen === home)
      );
    }
  })
  .catch(error => {
    if (error.status === 401) location.replace(loginPage());
    else if (screens[location.pathname] === records) {
      view.innerHTML = `<section class="records-page">
      <h1>暂时无法读取训练记录</h1>
      <p>请重试，或回到今天的记录。</p>
      <div class="records-recovery">
        <a class="records-log-link" href="${esc(url(location.pathname))}">重试</a>
        <a class="action" href="/records">回到今天</a>
      </div>
    </section>`;
    } else view.textContent = error.message;
  });
