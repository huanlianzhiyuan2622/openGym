function metricValue(value) {
  return value.toLocaleString('zh-CN', {maximumFractionDigits: 3});
}

function dailyCard(stats) {
  const streak = stats.checked ? `连续签到 ${stats.checkinStreak} 天` : '未签到';
  const metrics = [
    ['训练场次', stats.workoutSessions, '场'],
    ['动作记录', stats.exerciseCount, '个'],
    ['训练组数', stats.totalSets, '组'],
    ['重复次数', stats.totalReps, '次'],
    ['训练容量', stats.totalVolumeKg, 'kg'],
    ['计时训练', stats.timedMinutes, '分钟'],
    ['饮食摄入', stats.hasFoodRecords ? stats.totalCalories : null, 'kcal']
  ];
  return `<section class="daily-summary" aria-labelledby="statistics-heading">
    <div class="journal-split">
      <h2 id="statistics-heading">每日统计</h2><span>${streak}</span>
    </div>
    <dl>${metrics.map(([name, value, unit]) => `
      <div><dt>${name}</dt><dd>${value === null ? '未记录' :
        `${metricValue(value)} <small>${unit}</small>`}</dd></div>`).join('')}
    </dl>
  </section>`;
}

function badgeIcon(icon) {
  const paths = {
    flag: 'M5 21V4c5-5 9 5 15 0v10c-6 5-10-5-15 0',
    calendar: 'M4 5h16v16H4z M4 10h16M8 3v4m8-4v4M9 15l2 2 4-4',
    star: 'M12 2l3 6.5 7 1-5 5 1 7-6-3.5L6 21.5l1-7-5-5 7-1z',
    medal: 'M5 3h5l5 8M19 3h-5l-5 8M18 16a6 6 0 1 1-12 0 6 6 0 1 1 12 0M12 14v4',
    leaf: 'M5 19C-1 5 14 7 20 3c1 13-4 20-15 16Zm-2 3 12-12',
    barbell: 'M2 10v4m20-4v4M4 7h4v10H4zm12 0h4v10h-4zM8 12h8'
  };
  return `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="${paths[icon]}"/></svg>`;
}

function badgeCard(badge) {
  const {title, description, icon, unlockedOn, progress, target, code} = badge;
  const unit = code.startsWith('WORKOUT') || code === 'FIRST_WORKOUT' ? '场' :
    code === 'VOLUME_10000' ? 'kg' : '天';
  const status = unlockedOn ? `<small>${esc(unlockedOn)} 解锁</small>` :
    `<progress aria-label="${esc(title)}" value="${progress}" max="${target}"></progress>
     <small>${metricValue(progress)} / ${metricValue(target)} ${unit}</small>`;
  return `<li class="${unlockedOn ? 'earned' : ''}">
    ${badgeIcon(icon)}
    <div><h3>${esc(title)}</h3><p>${esc(description)}</p>${status}</div>
  </li>`;
}

async function loadAchievementWall() {
  const wall = document.querySelector('#achievement-wall');
  try {
    const {items, unlocked, total} = await read('achievements');
    const percent = total ? Math.round(unlocked / total * 100) : 0;
    wall.innerHTML = `<div class="journal-split">
      <h2 id="achievements-heading">我的成就</h2>
      <strong>已解锁 ${unlocked} / ${total} · ${percent}%</strong>
    </div>
    <ul class="badges">${items.map(badgeCard).join('')}</ul>
    <p class="journal-note">同一天的自由训练合为一场，计划训练按实际场次计算。成就会在保存后自动更新。</p>`;
  } catch {
    wall.querySelector('p').textContent = '成就暂时无法加载，请稍后刷新。';
  }
}

async function showUnlocks() {
  try {
    const {items} = await read('achievements/unread');
    if (!items.length) return;
    const notice = document.createElement('div');
    notice.className = 'unlock-notice';
    notice.setAttribute('role', 'status');
    notice.innerHTML = `<div><strong>新成就已解锁</strong>
      <p>${items.map(item => esc(item.title)).join('、')}</p></div>
      <button type="button" aria-label="关闭成就提醒">×</button>`;
    notice.querySelector('button').onclick = () => notice.remove();
    view.querySelector('.journal-title').after(notice);
    // 只确认本批展示的条目，加载期间新解锁的成就留到下次提醒。
    await fetch('/api/achievements/read', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify(items.map(item => item.code)),
      keepalive: true
    });
  } catch {
    // 网络失败时保留服务端未读状态，日志和账号功能仍可使用。
  }
}
