function catalogForm(container, foods, entry, returnPath) {
  const requestedMeal = params.get('meal');
  const hour = new Date().getHours();
  const suggestedMeal = hour < 11 ? '早餐' : hour < 17 ? '午餐' : '晚餐';
  const initialMeal = entry.meal || (meals.includes(requestedMeal) ? requestedMeal : suggestedMeal);
  const previous = entry.catalog_id ? {id: entry.catalog_id, name: entry.name, density: entry.density} : null;
  let selected = previous;
  let page = 0;
  let generation = 0;
  let matches = [];
  let saving = false;
  container.innerHTML = `<form id="entry" class="catalog-entry">
    <label>食物名称<input maxlength="100" value="${esc(entry.name)}" autocomplete="off" type="search" id="query" placeholder="米饭、土豆、鸡胸肉…"></label>
    <div class="journal-form-grid">
      <label>餐次<select id="meal">${options(meals, initialMeal)}</select></label>
      <label>分类<select id="category"><option value="">全部</option></select></label>
    </div><p id="totals"></p>
    <div id="suggestions" hidden><div id="results" class="food-results"></div><div class="row"><button id="prev" type="button">上一页</button><span id="pages"></span><button id="next" type="button">下一页</button></div>
    </div><div class="journal-form-grid">
      <label>每 100 克热量（kcal）<input id="density" type="number" min="0" max="1000000" step="any" required value="${esc(entry.density)}"></label>
      <label>可食部分重量（克）<input id="grams" type="number" min="0.001" max="1000000" step="any" required value="${esc(entry.grams)}"></label>
    </div>
    <p id="preview" class="metric"></p><div class="form-actions"><button type="submit" value="day">保存饮食</button><button type="submit" class="secondary-button" value="continue">保存并继续添加</button></div>
    <p role="status" id="message"></p></form><small><a href="/food-photos/credits.txt">照片来源与许可</a> · <a href="https://fdc.nal.usda.gov/">USDA 食物成分数据</a></small>`;
  const el = id => container.querySelector('#' + id);
  function totals() {
    el('totals').textContent =
      '当餐 ' + sum(foods.filter(f => f.meal === el('meal').value)) + ' kcal · 当天 ' + sum(foods) + ' kcal';
  }
  function preview() {
    const grams = el('grams').valueAsNumber;
    const density = el('density').valueAsNumber;
    el('density').readOnly = Boolean(selected);
    el('preview').textContent =
      Number.isFinite(density) && grams > 0 ? +((grams * density) / 100).toFixed(3) + ' kcal' : '— kcal';
    el('entry')
      .querySelectorAll('button[type="submit"]')
      .forEach(b => (b.disabled = saving || !el('query').value.trim()));
  }
  async function search() {
    // 用户继续输入或翻页后，忽略较早请求返回的结果。
    const version = ++generation;
    const args = new URLSearchParams({q: el('query').value.trim(), category: el('category').value, page});
    el('results').textContent = '正在查找食物…';
    el('prev').disabled = true;
    el('next').disabled = true;
    try {
      const response = await fetch('/api/foods?' + args);
      if (response.status === 401) {
        location.assign(loginPage());
        return;
      }
      if (!response.ok) throw Error();
      const data = await response.json();
      if (version !== generation) return;
      matches = data.items;
      if (el('category').options.length === 1)
        el('category').insertAdjacentHTML('beforeend', options(data.categories));
      el('results').innerHTML =
        matches
          .map(
            (
              f,
              i
            ) => `<button type="button" class="food-option" data-index="${i}" aria-pressed="${selected?.id === f.id}">
        <img src="${esc(f.image || '/food-photos/group-' + encodeURIComponent(f.category) + '.png')}" alt="${f.image ? '' : esc(f.category) + '分类图'}" width="68" height="68"><span><strong>${esc(f.name)}</strong><small>${f.density} kcal / 100 克</small></span></button>`
          )
          .join('') || '<p>没有找到该食物，可手动录入。</p>';
      el('prev').disabled = page === 0;
      el('next').disabled = (page + 1) * 12 >= data.total;
      el('pages').textContent = data.total
        ? '第 ' + (page + 1) + ' / ' + Math.ceil(data.total / 12) + ' 页'
        : '0 项';
    } catch {
      if (version === generation) el('results').textContent = '读取失败，请重新搜索。';
    }
  }
  el('results').onclick = e => {
    const card = e.target.closest('[data-index]');
    if (!card || saving) return;
    const food = matches[Number(card.dataset.index)];
    selected = previous?.id === food.id ? previous : food;
    generation++;
    el('query').value = selected.name;
    el('density').value = selected.density;
    el('suggestions').hidden = true;
    preview();
    el('grams').focus();
  };
  function showMatches() {
    page = 0;
    el('suggestions').hidden = false;
    search();
  }
  el('query').oninput = () => {
    selected = null;
    el('density').value = '';
    preview();
    if (el('query').value.trim()) showMatches();
    else {
      generation++;
      el('suggestions').hidden = true;
    }
  };
  el('category').onchange = showMatches;
  el('density').oninput = preview;
  el('prev').onclick = () => {
    page--;
    search();
  };
  el('next').onclick = () => {
    page++;
    search();
  };
  el('meal').onchange = totals;
  el('grams').oninput = preview;
  el('entry').onsubmit = async event => {
    event.preventDefault();
    if (!el('query').value.trim() || saving) return;
    const more = event.submitter?.value === 'continue';
    const meal = el('meal').value;
    const payload = {id: entry.id, day, meal, catalogId: selected?.id, grams: el('grams').value};
    saving = true;
    el('message').textContent = '正在保存…';
    preview();
    try {
      const response = selected
        ? await fetch('/api/food-entries', {
            method: 'POST',
            headers: {'Content-Type': 'application/json'},
            body: JSON.stringify(payload)
          })
        : await fetch('/food/save', {
            method: 'POST',
            body: new URLSearchParams({
              day,
              meal,
              id: entry.id || '',
              name: el('query').value.trim(),
              grams: el('grams').value,
              density: el('density').value,
              portion: entry.portion || ''
            })
          });
      if (response.status === 401) {
        location.assign(loginPage());
        return;
      }
      if (!response.ok) throw Error();
      const next = more ? {meal, record: 1, saved: 1} : {saved: 1};
      const destination = url(returnPath, next) + '#food-record';
      if (returnPath === location.pathname) {
        history.replaceState(null, '', destination);
        location.reload();
      } else {
        location.assign(destination);
      }
    } catch {
      el('message').textContent = '保存失败，请核对记录并重试。';
      saving = false;
      preview();
    }
  };
  if (params.get('saved') === '1' && params.get('record') === '1')
    el('message').textContent = '上一条已保存，可继续添加。';
  totals();
  preview();
}
